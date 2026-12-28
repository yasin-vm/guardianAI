"""Feature A: Age-tiered payment & game-pack limit endpoints."""

import re
from datetime import datetime, timedelta, timezone
from typing import Literal

from fastapi import APIRouter, Depends, HTTPException, status
from pydantic import BaseModel, ConfigDict, Field
from sqlmodel import Session, select

from app.core.security import require_roles
from app.db.models import (
    AgeGroup,
    Alert,
    AlertSeverity,
    AuditResult,
    PaymentEvent,
    PaymentEventStatus,
    PaymentEventType,
    PaymentLimitRule,
    PaymentMode,
    User,
    UserRole,
    utcnow,
)
from app.db.session import get_session
from app.services.audit_service import record_audit_event
from app.services.fcm_service import (
    send_child_notification,
    send_family_notification,
    send_policy_sync,
)

router = APIRouter(prefix="/payments", tags=["payments"])

_SCRUB_DIGITS_RE = re.compile(r"\b\d{4,}\b")


def default_rule_for_age_group(
    age_group: AgeGroup | str | None,
) -> tuple[PaymentMode, int, int]:
    """Return (mode, daily_limit_inr, monthly_limit_inr) defaults for an age tier."""
    normalized = age_group.value if isinstance(age_group, AgeGroup) else str(age_group or "")
    if normalized == AgeGroup.KIDS_6_10.value:
        return (PaymentMode.BLOCKED, 0, 0)
    if normalized == AgeGroup.PRETEEN_11_14.value:
        return (PaymentMode.APPROVAL_REQUIRED, 0, 0)
    if normalized == AgeGroup.TEEN_15_17.value:
        return (PaymentMode.ALLOWANCE_LIMITED, 300, 2000)
    return (PaymentMode.APPROVAL_REQUIRED, 0, 0)


def _scrub_note(note: str | None) -> str | None:
    if note is None:
        return None
    cleaned = " ".join(note.strip().split())
    if not cleaned:
        return None
    cleaned = _SCRUB_DIGITS_RE.sub("[redacted]", cleaned)
    return cleaned[:160]


def _ensure_utc(value: datetime) -> datetime:
    if value.tzinfo is None:
        return value.replace(tzinfo=timezone.utc)
    return value.astimezone(timezone.utc)


def _ensure_rule(session: Session, child: User) -> PaymentLimitRule:
    assert child.id is not None and child.family_id is not None
    existing = session.exec(
        select(PaymentLimitRule).where(PaymentLimitRule.child_user_id == child.id)
    ).first()
    if existing is not None:
        return existing
    mode, daily, monthly = default_rule_for_age_group(child.age_group)
    rule = PaymentLimitRule(
        family_id=child.family_id,
        child_user_id=child.id,
        mode=mode,
        daily_limit_inr=daily,
        monthly_limit_inr=monthly,
        currency="INR",
        block_game_packs=True,
        updated_at=utcnow(),
    )
    session.add(rule)
    session.commit()
    session.refresh(rule)
    return rule


def _require_family_child(
    session: Session,
    parent: User,
    child_user_id: int,
    action: str,
) -> User:
    assert parent.id is not None and parent.family_id is not None
    child = session.get(User, child_user_id)
    if (
        child is None
        or child.role != UserRole.CHILD
        or child.family_id != parent.family_id
    ):
        record_audit_event(
            session,
            family_id=parent.family_id,
            actor_user_id=parent.id,
            child_user_id=None,
            action=action,
            resource="payments",
            result=AuditResult.DENIED,
        )
        raise HTTPException(status_code=404, detail="Child not found")
    return child


def _compute_spend_totals(session: Session, child_user_id: int) -> tuple[int, int]:
    now = utcnow()
    today_start = now.replace(hour=0, minute=0, second=0, microsecond=0)
    month_start = today_start.replace(day=1)
    events = session.exec(
        select(PaymentEvent).where(
            PaymentEvent.child_user_id == child_user_id,
            PaymentEvent.event_type == PaymentEventType.SPEND_LOGGED,
            PaymentEvent.created_at >= month_start,
        )
    ).all()
    spent_today = 0
    spent_month = 0
    for ev in events:
        amount = ev.amount_inr or 0
        spent_month += amount
        if _ensure_utc(ev.created_at) >= today_start:
            spent_today += amount
    return spent_today, spent_month


class PaymentRuleRead(BaseModel):
    child_user_id: int
    mode: PaymentMode
    daily_limit_inr: int
    monthly_limit_inr: int
    currency: str
    block_game_packs: bool
    updated_at: datetime


class PaymentEventRead(BaseModel):
    id: int
    child_user_id: int
    source_app: str
    event_type: PaymentEventType
    amount_inr: int | None = None
    note: str | None = None
    status: PaymentEventStatus
    created_at: datetime


class PaymentSummaryRead(BaseModel):
    rule: PaymentRuleRead
    spent_today_inr: int
    spent_month_inr: int
    remaining_today_inr: int
    remaining_month_inr: int
    limit_reached: bool
    events: list[PaymentEventRead]


class PaymentRuleWrite(BaseModel):
    model_config = ConfigDict(extra="forbid")

    mode: PaymentMode
    daily_limit_inr: int = Field(ge=0, le=100000)
    monthly_limit_inr: int = Field(ge=0, le=500000)
    block_game_packs: bool = True


class PaymentAttemptWrite(BaseModel):
    model_config = ConfigDict(extra="forbid")

    source_app: str = Field(min_length=1, max_length=80)
    amount_inr: int | None = Field(default=None, ge=1, le=100000)
    note: str | None = Field(default=None, max_length=160)


class PaymentAttemptRead(BaseModel):
    created: bool
    deduplicated: bool
    event: PaymentEventRead | None = None


class PaymentSpendWrite(BaseModel):
    model_config = ConfigDict(extra="forbid")

    child_user_id: int | None = None
    amount_inr: int = Field(ge=1, le=100000)
    source_app: str = Field(default="manual", min_length=1, max_length=80)
    note: str | None = Field(default=None, max_length=160)


class PaymentSpendRead(BaseModel):
    event: PaymentEventRead
    spent_today_inr: int
    spent_month_inr: int
    limit_reached: bool
    limit_alert_created: bool


class PaymentDecisionWrite(BaseModel):
    model_config = ConfigDict(extra="forbid")

    decision: Literal["APPROVED", "DENIED"]


def _event_to_read(ev: PaymentEvent) -> PaymentEventRead:
    assert ev.id is not None
    return PaymentEventRead(
        id=ev.id,
        child_user_id=ev.child_user_id,
        source_app=ev.source_app,
        event_type=ev.event_type,
        amount_inr=ev.amount_inr,
        note=ev.note,
        status=ev.status,
        created_at=_ensure_utc(ev.created_at),
    )


def _build_summary(session: Session, child: User) -> PaymentSummaryRead:
    assert child.id is not None
    rule = _ensure_rule(session, child)
    spent_today, spent_month = _compute_spend_totals(session, child.id)
    remaining_today = (
        max(0, rule.daily_limit_inr - spent_today)
        if rule.daily_limit_inr > 0
        else 0
    )
    remaining_month = (
        max(0, rule.monthly_limit_inr - spent_month)
        if rule.monthly_limit_inr > 0
        else 0
    )
    limit_reached = rule.mode == PaymentMode.ALLOWANCE_LIMITED and (
        (rule.daily_limit_inr > 0 and spent_today >= rule.daily_limit_inr)
        or (rule.monthly_limit_inr > 0 and spent_month >= rule.monthly_limit_inr)
    )
    recent_events = session.exec(
        select(PaymentEvent)
        .where(PaymentEvent.child_user_id == child.id)
        .order_by(PaymentEvent.created_at.desc(), PaymentEvent.id.desc())
        .limit(10)
    ).all()
    return PaymentSummaryRead(
        rule=PaymentRuleRead(
            child_user_id=rule.child_user_id,
            mode=rule.mode,
            daily_limit_inr=rule.daily_limit_inr,
            monthly_limit_inr=rule.monthly_limit_inr,
            currency=rule.currency,
            block_game_packs=bool(rule.block_game_packs),
            updated_at=_ensure_utc(rule.updated_at),
        ),
        spent_today_inr=spent_today,
        spent_month_inr=spent_month,
        remaining_today_inr=remaining_today,
        remaining_month_inr=remaining_month,
        limit_reached=limit_reached,
        events=[_event_to_read(ev) for ev in recent_events],
    )


@router.get("/my", response_model=PaymentSummaryRead)
def get_my_payment_limits(
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> PaymentSummaryRead:
    if current_user.id is None or current_user.family_id is None:
        raise HTTPException(status_code=400, detail="Child must belong to a family")
    return _build_summary(session, current_user)


@router.get("/children/{child_user_id}", response_model=PaymentSummaryRead)
def get_child_payment_limits(
    child_user_id: int,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> PaymentSummaryRead:
    child = _require_family_child(session, current_user, child_user_id, action="READ")
    return _build_summary(session, child)


@router.put("/children/{child_user_id}", response_model=PaymentSummaryRead)
def update_child_payment_limits(
    child_user_id: int,
    payload: PaymentRuleWrite,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> PaymentSummaryRead:
    child = _require_family_child(
        session, current_user, child_user_id, action="PAYMENT_RULE_UPDATED"
    )
    if (
        payload.daily_limit_inr > 0
        and payload.monthly_limit_inr > 0
        and payload.daily_limit_inr > payload.monthly_limit_inr
    ):
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_CONTENT,
            detail="daily_limit_inr cannot exceed monthly_limit_inr",
        )
    assert current_user.id is not None and current_user.family_id is not None
    assert child.id is not None
    rule = _ensure_rule(session, child)
    rule.mode = payload.mode
    rule.daily_limit_inr = payload.daily_limit_inr
    rule.monthly_limit_inr = payload.monthly_limit_inr
    rule.block_game_packs = payload.block_game_packs
    rule.updated_at = utcnow()
    session.add(rule)
    session.commit()
    session.refresh(rule)

    record_audit_event(
        session,
        family_id=current_user.family_id,
        actor_user_id=current_user.id,
        child_user_id=child.id,
        action="PAYMENT_RULE_UPDATED",
        resource="payments",
        result=AuditResult.ALLOWED,
    )
    send_policy_sync(session, child.id)
    return _build_summary(session, child)


@router.post(
    "/attempt",
    response_model=PaymentAttemptRead,
    status_code=status.HTTP_201_CREATED,
)
def report_purchase_attempt(
    payload: PaymentAttemptWrite,
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> PaymentAttemptRead:
    if current_user.id is None or current_user.family_id is None:
        raise HTTPException(status_code=400, detail="Child must belong to a family")
    source_app = payload.source_app.strip()
    if not source_app:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_CONTENT,
            detail="source_app must not be blank",
        )
    cutoff = utcnow() - timedelta(seconds=60)
    recent = session.exec(
        select(PaymentEvent)
        .where(
            PaymentEvent.child_user_id == current_user.id,
            PaymentEvent.source_app == source_app,
            PaymentEvent.event_type == PaymentEventType.PURCHASE_ATTEMPT,
            PaymentEvent.created_at >= cutoff,
        )
        .order_by(PaymentEvent.created_at.desc())
    ).first()
    if recent is not None:
        return PaymentAttemptRead(
            created=False,
            deduplicated=True,
            event=_event_to_read(recent),
        )

    event = PaymentEvent(
        family_id=current_user.family_id,
        child_user_id=current_user.id,
        source_app=source_app,
        event_type=PaymentEventType.PURCHASE_ATTEMPT,
        amount_inr=payload.amount_inr,
        note=_scrub_note(payload.note),
        status=PaymentEventStatus.ALERTED,
        created_at=utcnow(),
    )
    session.add(event)
    session.commit()
    session.refresh(event)

    amount_label = f" (INR {payload.amount_inr})" if payload.amount_inr else ""
    alert = Alert(
        family_id=current_user.family_id,
        child_user_id=current_user.id,
        alert_type="PURCHASE_ATTEMPT",
        severity=AlertSeverity.WARNING,
        message=f"Purchase attempt detected in {source_app}{amount_label}.",
        is_read=False,
        created_at=utcnow(),
    )
    session.add(alert)
    session.commit()

    send_family_notification(
        session,
        current_user.family_id,
        title="Purchase Attempt",
        body=f"Purchase screen opened in {source_app}{amount_label}.",
        data_type="PURCHASE_ATTEMPT",
    )
    return PaymentAttemptRead(
        created=True,
        deduplicated=False,
        event=_event_to_read(event),
    )


@router.post(
    "/spend",
    response_model=PaymentSpendRead,
    status_code=status.HTTP_201_CREATED,
)
def log_payment_spend(
    payload: PaymentSpendWrite,
    current_user: User = Depends(require_roles(UserRole.CHILD, UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> PaymentSpendRead:
    if current_user.id is None or current_user.family_id is None:
        raise HTTPException(status_code=400, detail="User must belong to a family")
    if current_user.role == UserRole.CHILD:
        child = current_user
    else:
        if payload.child_user_id is None:
            raise HTTPException(
                status_code=status.HTTP_422_UNPROCESSABLE_CONTENT,
                detail="child_user_id is required when a parent logs spend",
            )
        child = _require_family_child(
            session, current_user, payload.child_user_id, action="PAYMENT_SPEND_LOGGED"
        )
    assert child.id is not None and child.family_id is not None
    rule = _ensure_rule(session, child)
    source_app = payload.source_app.strip() or "manual"
    event = PaymentEvent(
        family_id=child.family_id,
        child_user_id=child.id,
        source_app=source_app,
        event_type=PaymentEventType.SPEND_LOGGED,
        amount_inr=payload.amount_inr,
        note=_scrub_note(payload.note),
        status=PaymentEventStatus.LOGGED,
        created_at=utcnow(),
    )
    session.add(event)
    session.commit()
    session.refresh(event)

    spent_today, spent_month = _compute_spend_totals(session, child.id)
    daily_hit = rule.daily_limit_inr > 0 and spent_today >= rule.daily_limit_inr
    monthly_hit = rule.monthly_limit_inr > 0 and spent_month >= rule.monthly_limit_inr
    limit_reached = rule.mode == PaymentMode.ALLOWANCE_LIMITED and (daily_hit or monthly_hit)
    limit_alert_created = False

    if limit_reached:
        scope = "daily" if daily_hit else "monthly"
        limit_event = PaymentEvent(
            family_id=child.family_id,
            child_user_id=child.id,
            source_app=source_app,
            event_type=PaymentEventType.LIMIT_REACHED,
            amount_inr=payload.amount_inr,
            note=f"{scope.capitalize()} allowance limit reached.",
            status=PaymentEventStatus.ALERTED,
            created_at=utcnow(),
        )
        session.add(limit_event)
        alert = Alert(
            family_id=child.family_id,
            child_user_id=child.id,
            alert_type="PAYMENT_LIMIT_REACHED",
            severity=AlertSeverity.WARNING,
            message=(
                f"{scope.capitalize()} payment allowance reached "
                f"(today INR {spent_today}, month INR {spent_month})."
            ),
            is_read=False,
            created_at=utcnow(),
        )
        session.add(alert)
        session.commit()
        limit_alert_created = True
        send_family_notification(
            session,
            child.family_id,
            title="Allowance Limit Reached",
            body=(
                f"{scope.capitalize()} limit reached: "
                f"INR {spent_today} today / INR {spent_month} this month."
            ),
            data_type="PAYMENT_LIMIT_REACHED",
        )
        send_policy_sync(session, child.id)

    return PaymentSpendRead(
        event=_event_to_read(event),
        spent_today_inr=spent_today,
        spent_month_inr=spent_month,
        limit_reached=limit_reached,
        limit_alert_created=limit_alert_created,
    )


@router.post("/events/{event_id}/decision", response_model=PaymentEventRead)
def decide_payment_event(
    event_id: int,
    payload: PaymentDecisionWrite,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> PaymentEventRead:
    assert current_user.id is not None and current_user.family_id is not None
    event = session.get(PaymentEvent, event_id)
    if event is None or event.family_id != current_user.family_id:
        record_audit_event(
            session,
            family_id=current_user.family_id,
            actor_user_id=current_user.id,
            child_user_id=None,
            action="PAYMENT_EVENT_DECISION",
            resource="payments",
            result=AuditResult.DENIED,
        )
        raise HTTPException(status_code=404, detail="Payment event not found")

    event.status = (
        PaymentEventStatus.APPROVED
        if payload.decision == "APPROVED"
        else PaymentEventStatus.DENIED
    )
    session.add(event)
    session.commit()
    session.refresh(event)

    record_audit_event(
        session,
        family_id=current_user.family_id,
        actor_user_id=current_user.id,
        child_user_id=event.child_user_id,
        action=f"PAYMENT_{payload.decision}",
        resource="payments",
        result=AuditResult.ALLOWED,
    )
    send_child_notification(
        session,
        event.child_user_id,
        title=f"Purchase {payload.decision.title()}",
        body=f"Your parent {payload.decision.lower()} the request for {event.source_app}.",
        data_type=f"PAYMENT_{payload.decision}",
    )
    return _event_to_read(event)
