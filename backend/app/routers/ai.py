"""Privacy-gated habit insights and consented notification-preview screening."""

from datetime import date, datetime

from fastapi import APIRouter, Depends, HTTPException, Query, status
from pydantic import BaseModel, ConfigDict, Field
from sqlmodel import Session, select

from app.core.security import get_current_user, require_roles
from app.db.models import (
    Alert,
    AlertSeverity,
    AuditResult,
    ConsentPermission,
    ConsentStatus,
    FlaggedNotificationAlert,
    HabitInsight,
    NotificationSeverity,
    PermissionType,
    User,
    UserRole,
    utcnow,
)
from app.db.session import get_session
from app.services.ai_engine import (
    analyze_habit_summary,
    habit_summary_date,
    is_ai_engine_enabled,
    screen_and_store_notification,
)
from app.services.consent_gatekeeper import require_consent
from app.services.audit_service import record_audit_event

router = APIRouter(prefix="/ai", tags=["ai"])


class ParentHabitInsightRead(BaseModel):
    model_config = ConfigDict(from_attributes=True)

    summary_date: date
    study_mins: int
    entertainment_mins: int
    other_mins: int
    focus_score: int
    parent_insight: str
    generated_at: datetime


class ChildHabitInsightRead(BaseModel):
    model_config = ConfigDict(from_attributes=True)

    summary_date: date
    study_mins: int
    entertainment_mins: int
    other_mins: int
    focus_score: int
    coaching_tip: str
    generated_at: datetime


class NotificationScreenWrite(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True)

    source_app: str = Field(min_length=1, max_length=200)
    raw_text: str = Field(min_length=1, max_length=4_000)


class NotificationScreenRead(BaseModel):
    status: str
    flagged: bool = False
    alert_id: int | None = None
    severity: NotificationSeverity | None = None
    category: str | None = None
    confidence: float | None = None


class FlaggedNotificationRead(BaseModel):
    model_config = ConfigDict(from_attributes=True)

    id: int
    source_app: str
    scrubbed_excerpt: str
    severity: NotificationSeverity
    category: str
    confidence: float
    parent_ack: bool
    created_at: datetime


def _family_names(session: Session, child: User) -> list[str]:
    if child.family_id is None:
        return [child.name]
    return list(
        session.exec(select(User.name).where(User.family_id == child.family_id)).all()
    )


def _require_ai_enabled(session: Session) -> None:
    if not is_ai_engine_enabled(session):
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="AI disabled",
        )


@router.get("/habits/my", response_model=ChildHabitInsightRead)
def get_my_habit_insight(
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    tz_offset_mins: int = Query(default=0, ge=-720, le=840),
    session: Session = Depends(get_session),
) -> ChildHabitInsightRead:
    _require_ai_enabled(session)
    insight = analyze_habit_summary(
        session,
        current_user,
        summary_date=habit_summary_date(tz_offset_mins),
        family_names=_family_names(session, current_user),
    )
    return ChildHabitInsightRead.model_validate(insight)


@router.get("/habits/{child_user_id}", response_model=ParentHabitInsightRead)
def get_child_habit_insight(
    child: User = Depends(require_consent(PermissionType.usage_summary, "usage")),
    tz_offset_mins: int = Query(default=0, ge=-720, le=840),
    session: Session = Depends(get_session),
) -> ParentHabitInsightRead:
    _require_ai_enabled(session)
    insight = analyze_habit_summary(
        session,
        child,
        summary_date=habit_summary_date(tz_offset_mins),
        family_names=_family_names(session, child),
    )
    return ParentHabitInsightRead.model_validate(insight)


@router.post("/notifications/screen", response_model=NotificationScreenRead)
def screen_child_notification(
    payload: NotificationScreenWrite,
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> NotificationScreenRead:
    assert current_user.id is not None
    consent = session.exec(
        select(ConsentPermission.status).where(
            ConsentPermission.child_user_id == current_user.id,
            ConsentPermission.permission_type == PermissionType.notification_content,
        )
    ).first()
    if consent != ConsentStatus.GRANTED:
        # Do not scrub, classify, log, or persist notification text without consent.
        return NotificationScreenRead(status="ignored")

    _require_ai_enabled(session)
    if current_user.family_id is None:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="Child must belong to a family to send safety alerts",
        )
    flagged_alert = screen_and_store_notification(
        session,
        current_user,
        payload.source_app,
        payload.raw_text,
        _family_names(session, current_user),
    )
    if flagged_alert is None:
        return NotificationScreenRead(status="screened", flagged=False)
    parent_alert = Alert(
        family_id=current_user.family_id,
        child_user_id=current_user.id,
        alert_type="FLAGGED_NOTIFICATION",
        severity={
            NotificationSeverity.LOW: AlertSeverity.INFO,
            NotificationSeverity.MEDIUM: AlertSeverity.WARNING,
            NotificationSeverity.HIGH: AlertSeverity.CRITICAL,
        }[flagged_alert.severity],
        message="A safety notification needs review in GuardianAI.",
        created_at=utcnow(),
    )
    session.add(parent_alert)
    session.commit()
    session.refresh(parent_alert)
    return NotificationScreenRead(
        status="screened",
        flagged=True,
        alert_id=flagged_alert.id,
        severity=flagged_alert.severity,
        category=flagged_alert.category,
        confidence=flagged_alert.confidence,
    )


@router.get(
    "/flagged/{child_user_id}",
    response_model=list[FlaggedNotificationRead],
)
def get_child_flagged_notifications(
    child: User = Depends(
        require_consent(PermissionType.notification_content, "flagged_content")
    ),
    session: Session = Depends(get_session),
) -> list[FlaggedNotificationRead]:
    _require_ai_enabled(session)
    assert child.id is not None
    alerts = session.exec(
        select(FlaggedNotificationAlert)
        .where(FlaggedNotificationAlert.child_user_id == child.id)
        .order_by(
            FlaggedNotificationAlert.created_at.desc(),
            FlaggedNotificationAlert.id.desc(),
        )
    ).all()
    return [FlaggedNotificationRead.model_validate(alert) for alert in alerts]


@router.post(
    "/flagged/{alert_id}/ack",
    response_model=FlaggedNotificationRead,
)
def acknowledge_flagged_notification(
    alert_id: int,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> FlaggedNotificationRead:
    if current_user.family_id is None or current_user.id is None:
        raise HTTPException(status_code=404, detail="Family not found")

    flagged_alert = session.get(FlaggedNotificationAlert, alert_id)
    child = (
        session.get(User, flagged_alert.child_user_id)
        if flagged_alert is not None
        else None
    )
    if (
        flagged_alert is None
        or child is None
        or child.role != UserRole.CHILD
        or child.family_id != current_user.family_id
    ):
        record_audit_event(
            session,
            family_id=current_user.family_id,
            actor_user_id=current_user.id,
            child_user_id=None,
            action="ACK:notification_content",
            resource="flagged_content",
            result=AuditResult.DENIED,
        )
        raise HTTPException(status_code=404, detail="Flagged notification not found")

    consent = session.exec(
        select(ConsentPermission.status).where(
            ConsentPermission.child_user_id == child.id,
            ConsentPermission.permission_type == PermissionType.notification_content,
        )
    ).first()
    if consent != ConsentStatus.GRANTED:
        record_audit_event(
            session,
            family_id=current_user.family_id,
            actor_user_id=current_user.id,
            child_user_id=child.id,
            action="ACK:notification_content",
            resource="flagged_content",
            result=AuditResult.DENIED,
        )
        raise HTTPException(
            status_code=403,
            detail="Access paused by child consent (notification_content)",
        )

    flagged_alert.parent_ack = True
    session.add(flagged_alert)
    record_audit_event(
        session,
        family_id=current_user.family_id,
        actor_user_id=current_user.id,
        child_user_id=child.id,
        action="ACK:notification_content",
        resource="flagged_content",
        result=AuditResult.ALLOWED,
    )
    session.refresh(flagged_alert)
    return FlaggedNotificationRead.model_validate(flagged_alert)
