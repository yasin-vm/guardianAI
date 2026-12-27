"""Milestone 9 (Part 1): Focus Mode sessions and Rewards endpoints."""

from datetime import datetime
import json

from fastapi import APIRouter, Depends, HTTPException, status
from pydantic import BaseModel, ConfigDict, Field
from sqlmodel import Session, select

from app.core.security import ensure_utc, require_roles
from app.db.models import (
    AuditResult,
    FocusSession,
    FocusSessionStatus,
    Reward,
    RewardStatus,
    User,
    UserRole,
    utcnow,
)
from app.db.session import get_session
from app.services.audit_service import record_audit_event

router = APIRouter(prefix="/wellbeing", tags=["wellbeing"])


class FocusSessionStartWrite(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)

    duration_mins: int = Field(ge=5, le=180)
    blocked_packages: list[str] = Field(default_factory=list, max_length=50)


class FocusSessionRead(BaseModel):
    id: int
    child_user_id: int
    duration_mins: int
    blocked_packages: list[str]
    status: FocusSessionStatus
    points_earned: int
    started_at: datetime
    ended_at: datetime | None
    completed: bool


class RewardCreateWrite(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True, str_strip_whitespace=True)

    title: str = Field(min_length=1, max_length=120)
    reason: str | None = Field(default=None, max_length=240)
    bonus_mins: int = Field(default=0, ge=0, le=240)
    points_cost: int = Field(default=0, ge=0, le=10000)
    auto_approve: bool = Field(default=True)


class RewardRead(BaseModel):
    id: int
    child_user_id: int
    title: str
    reason: str | None
    bonus_mins: int
    points_cost: int
    status: RewardStatus
    granted_by: int | None
    created_at: datetime
    approved_at: datetime | None


class FocusRewardsSummaryRead(BaseModel):
    child_user_id: int
    total_points: int
    available_points: int
    completed_sessions_count: int
    active_session: FocusSessionRead | None
    sessions: list[FocusSessionRead]
    rewards: list[RewardRead]


def _parse_packages(raw: str) -> list[str]:
    try:
        parsed = json.loads(raw)
        if isinstance(parsed, list):
            return [str(item) for item in parsed]
    except ValueError:
        pass
    return []


def _to_session_read(item: FocusSession) -> FocusSessionRead:
    assert item.id is not None
    return FocusSessionRead(
        id=item.id,
        child_user_id=item.child_user_id,
        duration_mins=item.duration_mins,
        blocked_packages=_parse_packages(item.blocked_packages_json),
        status=item.status,
        points_earned=item.points_earned,
        started_at=ensure_utc(item.started_at),
        ended_at=ensure_utc(item.ended_at) if item.ended_at is not None else None,
        completed=item.completed,
    )


def _to_reward_read(item: Reward) -> RewardRead:
    assert item.id is not None
    return RewardRead(
        id=item.id,
        child_user_id=item.child_user_id,
        title=item.title,
        reason=item.reason,
        bonus_mins=item.bonus_mins,
        points_cost=item.points_cost,
        status=item.status,
        granted_by=item.granted_by,
        created_at=ensure_utc(item.created_at),
        approved_at=ensure_utc(item.approved_at) if item.approved_at is not None else None,
    )


def _build_summary(session: Session, child_user_id: int) -> FocusRewardsSummaryRead:
    all_sessions = session.exec(
        select(FocusSession)
        .where(FocusSession.child_user_id == child_user_id)
        .order_by(FocusSession.started_at.desc(), FocusSession.id.desc())
    ).all()
    rewards = session.exec(
        select(Reward)
        .where(Reward.child_user_id == child_user_id)
        .order_by(Reward.created_at.desc(), Reward.id.desc())
    ).all()

    completed_sessions = [s for s in all_sessions if s.status == FocusSessionStatus.COMPLETED]
    total_points = sum(s.points_earned for s in completed_sessions)
    spent_points = sum(
        r.points_cost for r in rewards if r.status == RewardStatus.APPROVED
    )
    available_points = max(0, total_points - spent_points)
    active = next((s for s in all_sessions if s.status == FocusSessionStatus.ACTIVE), None)

    return FocusRewardsSummaryRead(
        child_user_id=child_user_id,
        total_points=total_points,
        available_points=available_points,
        completed_sessions_count=len(completed_sessions),
        active_session=_to_session_read(active) if active is not None else None,
        sessions=[_to_session_read(s) for s in all_sessions[:20]],
        rewards=[_to_reward_read(r) for r in rewards[:20]],
    )


def _require_family_child(
    session: Session,
    parent: User,
    child_user_id: int,
    action: str,
    resource: str,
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
            resource=resource,
            result=AuditResult.DENIED,
        )
        raise HTTPException(status_code=404, detail="Child not found")
    record_audit_event(
        session,
        family_id=parent.family_id,
        actor_user_id=parent.id,
        child_user_id=child.id,
        action=action,
        resource=resource,
        result=AuditResult.ALLOWED,
    )
    return child


@router.post(
    "/focus/start",
    response_model=FocusSessionRead,
    status_code=status.HTTP_201_CREATED,
)
def start_focus_session(
    payload: FocusSessionStartWrite,
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> FocusSessionRead:
    if current_user.id is None or current_user.family_id is None:
        raise HTTPException(status_code=400, detail="Child must belong to a family")
    existing_active = session.exec(
        select(FocusSession).where(
            FocusSession.child_user_id == current_user.id,
            FocusSession.status == FocusSessionStatus.ACTIVE,
        )
    ).first()
    if existing_active is not None:
        raise HTTPException(
            status_code=status.HTTP_409_CONFLICT,
            detail="A focus session is already active",
        )
    cleaned_packages = [pkg.strip() for pkg in payload.blocked_packages if pkg.strip()]
    focus_session = FocusSession(
        family_id=current_user.family_id,
        child_user_id=current_user.id,
        duration_mins=payload.duration_mins,
        blocked_packages_json=json.dumps(cleaned_packages),
        status=FocusSessionStatus.ACTIVE,
        points_earned=0,
        started_at=utcnow(),
        completed=False,
    )
    session.add(focus_session)
    session.commit()
    session.refresh(focus_session)
    return _to_session_read(focus_session)


@router.post("/focus/{session_id}/complete", response_model=FocusSessionRead)
def complete_focus_session(
    session_id: int,
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> FocusSessionRead:
    assert current_user.id is not None
    focus_session = session.get(FocusSession, session_id)
    if focus_session is None or focus_session.child_user_id != current_user.id:
        raise HTTPException(status_code=404, detail="Focus session not found")
    if focus_session.status != FocusSessionStatus.ACTIVE:
        raise HTTPException(
            status_code=status.HTTP_409_CONFLICT,
            detail="Only active focus sessions can be completed",
        )
    focus_session.status = FocusSessionStatus.COMPLETED
    focus_session.completed = True
    focus_session.ended_at = utcnow()
    focus_session.points_earned = focus_session.duration_mins
    session.add(focus_session)
    session.commit()
    session.refresh(focus_session)
    return _to_session_read(focus_session)


@router.post("/focus/{session_id}/cancel", response_model=FocusSessionRead)
def cancel_focus_session(
    session_id: int,
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> FocusSessionRead:
    assert current_user.id is not None
    focus_session = session.get(FocusSession, session_id)
    if focus_session is None or focus_session.child_user_id != current_user.id:
        raise HTTPException(status_code=404, detail="Focus session not found")
    if focus_session.status != FocusSessionStatus.ACTIVE:
        raise HTTPException(
            status_code=status.HTTP_409_CONFLICT,
            detail="Only active focus sessions can be cancelled",
        )
    focus_session.status = FocusSessionStatus.CANCELLED
    focus_session.completed = False
    focus_session.ended_at = utcnow()
    focus_session.points_earned = 0
    session.add(focus_session)
    session.commit()
    session.refresh(focus_session)
    return _to_session_read(focus_session)


@router.get("/focus/my", response_model=FocusRewardsSummaryRead)
def get_my_focus_summary(
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> FocusRewardsSummaryRead:
    assert current_user.id is not None
    return _build_summary(session, current_user.id)


@router.get("/children/{child_user_id}", response_model=FocusRewardsSummaryRead)
def get_child_focus_summary(
    child_user_id: int,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> FocusRewardsSummaryRead:
    _require_family_child(
        session,
        current_user,
        child_user_id,
        action="READ",
        resource="focus_and_rewards",
    )
    return _build_summary(session, child_user_id)


@router.post(
    "/children/{child_user_id}/rewards",
    response_model=RewardRead,
    status_code=status.HTTP_201_CREATED,
)
def create_child_reward(
    child_user_id: int,
    payload: RewardCreateWrite,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> RewardRead:
    child = _require_family_child(
        session,
        current_user,
        child_user_id,
        action="CREATE",
        resource="rewards",
    )
    assert current_user.id is not None and current_user.family_id is not None
    assert child.id is not None
    now = utcnow()
    reward = Reward(
        family_id=current_user.family_id,
        child_user_id=child.id,
        title=payload.title,
        reason=payload.reason,
        bonus_mins=payload.bonus_mins,
        points_cost=payload.points_cost,
        status=RewardStatus.APPROVED if payload.auto_approve else RewardStatus.PENDING,
        granted_by=current_user.id if payload.auto_approve else None,
        created_at=now,
        approved_at=now if payload.auto_approve else None,
    )
    session.add(reward)
    session.commit()
    session.refresh(reward)
    return _to_reward_read(reward)


@router.post("/rewards/{reward_id}/approve", response_model=RewardRead)
def approve_reward(
    reward_id: int,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> RewardRead:
    assert current_user.id is not None and current_user.family_id is not None
    reward = session.get(Reward, reward_id)
    if reward is None or reward.family_id != current_user.family_id:
        record_audit_event(
            session,
            family_id=current_user.family_id,
            actor_user_id=current_user.id,
            child_user_id=None,
            action="APPROVE",
            resource="rewards",
            result=AuditResult.DENIED,
        )
        raise HTTPException(status_code=404, detail="Reward not found")
    if reward.status != RewardStatus.APPROVED:
        reward.status = RewardStatus.APPROVED
        reward.granted_by = current_user.id
        reward.approved_at = utcnow()
        session.add(reward)
        session.commit()
        session.refresh(reward)
    record_audit_event(
        session,
        family_id=current_user.family_id,
        actor_user_id=current_user.id,
        child_user_id=reward.child_user_id,
        action="APPROVE",
        resource="rewards",
        result=AuditResult.ALLOWED,
    )
    return _to_reward_read(reward)
