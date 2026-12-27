"""Milestone 9 (Part 1): Focus Mode sessions and Rewards endpoints."""

from datetime import date, datetime, time, timedelta, timezone
import json

from fastapi import APIRouter, Depends, HTTPException, Response, status
from pydantic import BaseModel, ConfigDict, Field, field_validator
from sqlalchemy import delete
from sqlmodel import Session, select

from app.core.security import ensure_utc, require_roles
from app.db.models import (
    AuditResult,
    ConsentHistory,
    ConsentPermission,
    Device,
    DeviceDailyStat,
    FamilyAgreementRule,
    FlaggedNotificationAlert,
    FocusSession,
    FocusSessionStatus,
    HabitInsight,
    LocationHistory,
    PermissionType,
    Reward,
    RewardStatus,
    UsageLog,
    User,
    UserRole,
    WeeklyGoal,
    WeeklyGoalType,
    utcnow,
)
from app.db.session import get_session
from app.services.audit_service import record_audit_event
from app.services.consent_gatekeeper import require_consent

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


# --------------------------------------------------------------------------
# Family Digital Contract
# --------------------------------------------------------------------------


class ContractRuleCreateWrite(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True, str_strip_whitespace=True)

    title: str = Field(min_length=1, max_length=120)
    category: str = Field(default="GENERAL", min_length=1, max_length=40)
    description: str | None = Field(default=None, max_length=400)
    child_user_id: int | None = None


class ContractRuleUpdateWrite(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True, str_strip_whitespace=True)

    title: str | None = Field(default=None, min_length=1, max_length=120)
    category: str | None = Field(default=None, min_length=1, max_length=40)
    description: str | None = Field(default=None, max_length=400)
    is_active: bool | None = None


class ContractAcknowledgeWrite(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)

    agreed: bool = True


class ContractRuleRead(BaseModel):
    id: int
    family_id: int
    child_user_id: int | None
    title: str
    category: str
    description: str | None
    is_active: bool
    parent_approved_at: datetime | None
    agreed_by_child: bool
    child_acknowledged_at: datetime | None
    created_at: datetime
    updated_at: datetime


def _to_contract_rule_read(rule: FamilyAgreementRule) -> ContractRuleRead:
    assert rule.id is not None
    return ContractRuleRead(
        id=rule.id,
        family_id=rule.family_id,
        child_user_id=rule.child_user_id,
        title=rule.title,
        category=rule.category,
        description=rule.description,
        is_active=rule.is_active,
        parent_approved_at=ensure_utc(rule.parent_approved_at)
        if rule.parent_approved_at is not None
        else None,
        agreed_by_child=rule.agreed_by_child,
        child_acknowledged_at=ensure_utc(rule.child_acknowledged_at)
        if rule.child_acknowledged_at is not None
        else None,
        created_at=ensure_utc(rule.created_at),
        updated_at=ensure_utc(rule.updated_at),
    )


@router.get("/contract", response_model=list[ContractRuleRead])
def list_family_contract_rules(
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> list[ContractRuleRead]:
    assert current_user.family_id is not None
    rules = session.exec(
        select(FamilyAgreementRule)
        .where(FamilyAgreementRule.family_id == current_user.family_id)
        .order_by(
            FamilyAgreementRule.created_at.desc(), FamilyAgreementRule.id.desc()
        )
    ).all()
    return [_to_contract_rule_read(rule) for rule in rules]


@router.post(
    "/contract",
    response_model=ContractRuleRead,
    status_code=status.HTTP_201_CREATED,
)
def create_family_contract_rule(
    payload: ContractRuleCreateWrite,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> ContractRuleRead:
    assert current_user.id is not None and current_user.family_id is not None
    if payload.child_user_id is not None:
        _require_family_child(
            session,
            current_user,
            payload.child_user_id,
            action="CREATE",
            resource="family_agreement_rules",
        )
    now = utcnow()
    rule = FamilyAgreementRule(
        family_id=current_user.family_id,
        child_user_id=payload.child_user_id,
        title=payload.title,
        category=payload.category.upper(),
        description=payload.description,
        is_active=True,
        created_by=current_user.id,
        parent_approved_at=now,
        agreed_by_child=False,
        child_acknowledged_at=None,
        created_at=now,
        updated_at=now,
    )
    session.add(rule)
    session.commit()
    session.refresh(rule)
    return _to_contract_rule_read(rule)


@router.patch("/contract/{rule_id}", response_model=ContractRuleRead)
def update_family_contract_rule(
    rule_id: int,
    payload: ContractRuleUpdateWrite,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> ContractRuleRead:
    assert current_user.family_id is not None
    rule = session.get(FamilyAgreementRule, rule_id)
    if rule is None or rule.family_id != current_user.family_id:
        raise HTTPException(status_code=404, detail="Contract rule not found")
    if payload.title is not None:
        rule.title = payload.title
    if payload.category is not None:
        rule.category = payload.category.upper()
    if payload.description is not None:
        rule.description = payload.description
    if payload.is_active is not None:
        rule.is_active = payload.is_active
    rule.updated_at = utcnow()
    session.add(rule)
    session.commit()
    session.refresh(rule)
    return _to_contract_rule_read(rule)


@router.delete(
    "/contract/{rule_id}",
    status_code=status.HTTP_204_NO_CONTENT,
    response_class=Response,
)
def delete_family_contract_rule(
    rule_id: int,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> Response:
    assert current_user.family_id is not None
    rule = session.get(FamilyAgreementRule, rule_id)
    if rule is None or rule.family_id != current_user.family_id:
        raise HTTPException(status_code=404, detail="Contract rule not found")
    session.delete(rule)
    session.commit()
    return Response(status_code=status.HTTP_204_NO_CONTENT)


@router.get("/contract/my", response_model=list[ContractRuleRead])
def list_my_contract_rules(
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> list[ContractRuleRead]:
    assert current_user.id is not None
    if current_user.family_id is None:
        return []
    rules = session.exec(
        select(FamilyAgreementRule)
        .where(
            FamilyAgreementRule.family_id == current_user.family_id,
            FamilyAgreementRule.is_active.is_(True),
            (FamilyAgreementRule.child_user_id.is_(None))
            | (FamilyAgreementRule.child_user_id == current_user.id),
        )
        .order_by(
            FamilyAgreementRule.created_at.desc(), FamilyAgreementRule.id.desc()
        )
    ).all()
    return [_to_contract_rule_read(rule) for rule in rules]


@router.post("/contract/{rule_id}/acknowledge", response_model=ContractRuleRead)
def acknowledge_contract_rule(
    rule_id: int,
    payload: ContractAcknowledgeWrite,
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> ContractRuleRead:
    assert current_user.id is not None
    rule = session.get(FamilyAgreementRule, rule_id)
    if (
        rule is None
        or current_user.family_id is None
        or rule.family_id != current_user.family_id
        or not rule.is_active
        or (rule.child_user_id is not None and rule.child_user_id != current_user.id)
    ):
        raise HTTPException(status_code=404, detail="Contract rule not found")
    now = utcnow()
    rule.agreed_by_child = payload.agreed
    rule.child_acknowledged_at = now if payload.agreed else None
    rule.updated_at = now
    session.add(rule)
    session.commit()
    session.refresh(rule)
    return _to_contract_rule_read(rule)


# --------------------------------------------------------------------------
# Weekly Goals
# --------------------------------------------------------------------------


class WeeklyGoalCreateWrite(BaseModel):
    model_config = ConfigDict(extra="forbid")

    goal_type: WeeklyGoalType = WeeklyGoalType.FOCUS_MINUTES
    target_value: int = Field(ge=1, le=5000)


class WeeklyGoalUpdateWrite(BaseModel):
    model_config = ConfigDict(extra="forbid")

    goal_type: WeeklyGoalType | None = None
    target_value: int | None = Field(default=None, ge=1, le=5000)


class WeeklyGoalRead(BaseModel):
    id: int
    child_user_id: int
    week_start: date
    goal_type: WeeklyGoalType
    target_value: int
    current_value: int
    progress_percent: int
    completed: bool
    created_at: datetime
    updated_at: datetime


def _current_week_bounds_utc() -> tuple[date, datetime, datetime]:
    today = utcnow().date()
    week_start = today - timedelta(days=today.weekday())
    start_dt = datetime.combine(week_start, time.min, tzinfo=timezone.utc)
    end_dt = start_dt + timedelta(days=7)
    return week_start, start_dt, end_dt


def _to_weekly_goal_read(
    goal: WeeklyGoal,
    focus_minutes_this_week: int,
    completed_sessions_this_week: int,
) -> WeeklyGoalRead:
    assert goal.id is not None
    current_value = (
        focus_minutes_this_week
        if goal.goal_type == WeeklyGoalType.FOCUS_MINUTES
        else completed_sessions_this_week
    )
    pct = min(100, int((current_value * 100) / max(1, goal.target_value)))
    return WeeklyGoalRead(
        id=goal.id,
        child_user_id=goal.child_user_id,
        week_start=goal.week_start,
        goal_type=goal.goal_type,
        target_value=goal.target_value,
        current_value=current_value,
        progress_percent=pct,
        completed=current_value >= goal.target_value,
        created_at=ensure_utc(goal.created_at),
        updated_at=ensure_utc(goal.updated_at),
    )


def _list_child_weekly_goals(session: Session, child_user_id: int) -> list[WeeklyGoalRead]:
    week_start, start_dt, end_dt = _current_week_bounds_utc()
    goals = session.exec(
        select(WeeklyGoal)
        .where(
            WeeklyGoal.child_user_id == child_user_id,
            WeeklyGoal.week_start == week_start,
        )
        .order_by(WeeklyGoal.goal_type, WeeklyGoal.id)
    ).all()
    if not goals:
        return []
    completed_sessions = session.exec(
        select(FocusSession).where(
            FocusSession.child_user_id == child_user_id,
            FocusSession.status == FocusSessionStatus.COMPLETED,
            FocusSession.started_at >= start_dt,
            FocusSession.started_at < end_dt,
        )
    ).all()
    focus_minutes = sum(s.duration_mins for s in completed_sessions)
    completed_count = len(completed_sessions)
    return [
        _to_weekly_goal_read(goal, focus_minutes, completed_count) for goal in goals
    ]


@router.get("/goals/my", response_model=list[WeeklyGoalRead])
def list_my_weekly_goals(
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> list[WeeklyGoalRead]:
    assert current_user.id is not None
    return _list_child_weekly_goals(session, current_user.id)


@router.get(
    "/children/{child_user_id}/goals", response_model=list[WeeklyGoalRead]
)
def list_child_weekly_goals_for_parent(
    child_user_id: int,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> list[WeeklyGoalRead]:
    _require_family_child(
        session,
        current_user,
        child_user_id,
        action="READ",
        resource="weekly_goals",
    )
    return _list_child_weekly_goals(session, child_user_id)


@router.post(
    "/children/{child_user_id}/goals",
    response_model=WeeklyGoalRead,
    status_code=status.HTTP_201_CREATED,
)
def create_or_update_child_weekly_goal(
    child_user_id: int,
    payload: WeeklyGoalCreateWrite,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> WeeklyGoalRead:
    child = _require_family_child(
        session,
        current_user,
        child_user_id,
        action="CREATE",
        resource="weekly_goals",
    )
    assert current_user.id is not None and current_user.family_id is not None
    assert child.id is not None
    week_start, start_dt, end_dt = _current_week_bounds_utc()
    existing = session.exec(
        select(WeeklyGoal).where(
            WeeklyGoal.child_user_id == child.id,
            WeeklyGoal.week_start == week_start,
            WeeklyGoal.goal_type == payload.goal_type,
        )
    ).first()
    now = utcnow()
    if existing is not None:
        existing.target_value = payload.target_value
        existing.updated_at = now
        goal = existing
    else:
        goal = WeeklyGoal(
            family_id=current_user.family_id,
            child_user_id=child.id,
            week_start=week_start,
            goal_type=payload.goal_type,
            target_value=payload.target_value,
            created_by=current_user.id,
            created_at=now,
            updated_at=now,
        )
    session.add(goal)
    session.commit()
    session.refresh(goal)
    completed_sessions = session.exec(
        select(FocusSession).where(
            FocusSession.child_user_id == child.id,
            FocusSession.status == FocusSessionStatus.COMPLETED,
            FocusSession.started_at >= start_dt,
            FocusSession.started_at < end_dt,
        )
    ).all()
    return _to_weekly_goal_read(
        goal,
        sum(s.duration_mins for s in completed_sessions),
        len(completed_sessions),
    )


@router.patch("/goals/{goal_id}", response_model=WeeklyGoalRead)
def update_weekly_goal(
    goal_id: int,
    payload: WeeklyGoalUpdateWrite,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> WeeklyGoalRead:
    assert current_user.family_id is not None
    goal = session.get(WeeklyGoal, goal_id)
    if goal is None or goal.family_id != current_user.family_id:
        raise HTTPException(status_code=404, detail="Weekly goal not found")
    if payload.goal_type is not None:
        goal.goal_type = payload.goal_type
    if payload.target_value is not None:
        goal.target_value = payload.target_value
    goal.updated_at = utcnow()
    session.add(goal)
    session.commit()
    session.refresh(goal)
    _, start_dt, end_dt = _current_week_bounds_utc()
    completed_sessions = session.exec(
        select(FocusSession).where(
            FocusSession.child_user_id == goal.child_user_id,
            FocusSession.status == FocusSessionStatus.COMPLETED,
            FocusSession.started_at >= start_dt,
            FocusSession.started_at < end_dt,
        )
    ).all()
    return _to_weekly_goal_read(
        goal,
        sum(s.duration_mins for s in completed_sessions),
        len(completed_sessions),
    )


@router.delete(
    "/goals/{goal_id}",
    status_code=status.HTTP_204_NO_CONTENT,
    response_class=Response,
)
def delete_weekly_goal(
    goal_id: int,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> Response:
    assert current_user.family_id is not None
    goal = session.get(WeeklyGoal, goal_id)
    if goal is None or goal.family_id != current_user.family_id:
        raise HTTPException(status_code=404, detail="Weekly goal not found")
    session.delete(goal)
    session.commit()
    return Response(status_code=status.HTTP_204_NO_CONTENT)


# --------------------------------------------------------------------------
# Milestone 9 (Part 3): Child Data Export, Delete & Graduated Autonomy
# --------------------------------------------------------------------------


class ExportProfileRead(BaseModel):
    id: int
    name: str
    email: str
    age_group: str


class ExportConsentRead(BaseModel):
    permission_type: str
    status: str
    updated_at: datetime


class ExportConsentHistoryRead(BaseModel):
    permission_type: str
    old_status: str | None
    new_status: str
    changed_at: datetime


class ExportUsageLogRead(BaseModel):
    device_id: int
    usage_date: date
    app_name: str
    package_name: str
    category: str
    duration_mins: int
    launch_count: int | None
    recorded_at: datetime


class ExportDailyStatRead(BaseModel):
    device_id: int
    stat_date: date
    unlock_count: int | None
    updated_at: datetime


class ExportLocationPointRead(BaseModel):
    device_id: int
    latitude: float
    longitude: float
    is_mock: bool
    recorded_at: datetime


class ChildDataExportRead(BaseModel):
    exported_at: datetime
    profile: ExportProfileRead
    consents: list[ExportConsentRead]
    consent_history: list[ExportConsentHistoryRead]
    usage_logs: list[ExportUsageLogRead]
    device_daily_stats: list[ExportDailyStatRead]
    focus_sessions: list[FocusSessionRead]
    weekly_goals: list[WeeklyGoalRead]
    location_history: list[ExportLocationPointRead]


class DeleteDataWrite(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)

    confirm: bool

    @field_validator("confirm")
    @classmethod
    def require_true(cls, value: bool) -> bool:
        if not value:
            raise ValueError("confirm must be true to delete your history")
        return value


class DeleteDataResponse(BaseModel):
    deleted_usage_logs: int
    deleted_daily_stats: int
    deleted_location_history: int
    deleted_flagged_notifications: int
    cleared_devices: int


class AutonomyFactorRead(BaseModel):
    label: str
    points: int
    max_points: int


class AutonomyScoreRead(BaseModel):
    child_user_id: int
    score: int
    tier: str
    factors: list[AutonomyFactorRead]
    suggested_perk: str


def _compute_autonomy_score(session: Session, child: User) -> AutonomyScoreRead:
    assert child.id is not None
    child_id = child.id
    cutoff_dt = utcnow() - timedelta(days=14)
    cutoff_date = cutoff_dt.date()

    # 1. Focus completion & streak (up to 35 pts)
    recent_sessions = session.exec(
        select(FocusSession).where(
            FocusSession.child_user_id == child_id,
            FocusSession.started_at >= cutoff_dt,
        )
    ).all()
    completed_sessions = [
        s for s in recent_sessions if s.status == FocusSessionStatus.COMPLETED
    ]
    decided_sessions = [
        s
        for s in recent_sessions
        if s.status in (FocusSessionStatus.COMPLETED, FocusSessionStatus.CANCELLED)
    ]
    completion_pts = (
        round((len(completed_sessions) / len(decided_sessions)) * 20)
        if decided_sessions
        else 0
    )
    completed_days = {ensure_utc(s.started_at).date() for s in completed_sessions}
    streak = 0
    cursor = utcnow().date()
    if cursor not in completed_days and (cursor - timedelta(days=1)) in completed_days:
        cursor = cursor - timedelta(days=1)
    while cursor in completed_days:
        streak += 1
        cursor -= timedelta(days=1)
    streak_pts = min(15, streak * 3)
    focus_pts = min(35, completion_pts + streak_pts)

    # 2. Weekly goals progress (up to 25 pts)
    goals = _list_child_weekly_goals(session, child_id)
    if goals:
        avg_pct = sum(min(100, g.progress_percent) for g in goals) / len(goals)
        goals_pts = min(25, round((avg_pct / 100.0) * 25))
    else:
        goals_pts = 0

    # 3. Family Digital Contract acknowledgement (up to 20 pts)
    contract_rules: list[FamilyAgreementRule] = []
    if child.family_id is not None:
        contract_rules = list(
            session.exec(
                select(FamilyAgreementRule).where(
                    FamilyAgreementRule.family_id == child.family_id,
                    FamilyAgreementRule.is_active.is_(True),
                    (FamilyAgreementRule.child_user_id.is_(None))
                    | (FamilyAgreementRule.child_user_id == child_id),
                )
            ).all()
        )
    if contract_rules:
        agreed_count = sum(1 for r in contract_rules if r.agreed_by_child)
        contract_pts = min(20, round((agreed_count / len(contract_rules)) * 20))
    else:
        contract_pts = 0

    # 4. Balanced screen habits when available (up to 20 pts)
    recent_habits = session.exec(
        select(HabitInsight)
        .where(
            HabitInsight.child_user_id == child_id,
            HabitInsight.summary_date >= cutoff_date,
        )
        .order_by(HabitInsight.summary_date.desc())
    ).all()
    if recent_habits:
        avg_focus_score = sum(h.focus_score for h in recent_habits) / len(recent_habits)
        habits_pts = min(20, round((avg_focus_score / 100.0) * 20))
    else:
        habits_pts = 0

    total = max(0, min(100, focus_pts + goals_pts + contract_pts + habits_pts))
    if total >= 80:
        tier = "TRUSTED"
        perk = "Consider +30 min weekend flexibility or self-managed study breaks."
    elif total >= 50:
        tier = "STEADY"
        perk = "Consider +15 min on a favorite app after homework."
    else:
        tier = "BUILDING"
        perk = "Complete 2 focus sessions and agree to family rules to unlock perks."

    return AutonomyScoreRead(
        child_user_id=child_id,
        score=total,
        tier=tier,
        factors=[
            AutonomyFactorRead(label="Focus & Streak", points=focus_pts, max_points=35),
            AutonomyFactorRead(label="Weekly Goals", points=goals_pts, max_points=25),
            AutonomyFactorRead(
                label="Family Contract", points=contract_pts, max_points=20
            ),
            AutonomyFactorRead(label="Balanced Habits", points=habits_pts, max_points=20),
        ],
        suggested_perk=perk,
    )


@router.get("/my/export", response_model=ChildDataExportRead)
def export_my_data(
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> ChildDataExportRead:
    assert current_user.id is not None
    child_id = current_user.id

    device_ids = list(
        session.exec(select(Device.id).where(Device.child_user_id == child_id)).all()
    )
    consents = session.exec(
        select(ConsentPermission).where(ConsentPermission.child_user_id == child_id)
    ).all()
    consent_history = session.exec(
        select(ConsentHistory)
        .where(ConsentHistory.child_user_id == child_id)
        .order_by(ConsentHistory.changed_at.desc())
    ).all()
    usage_logs = (
        session.exec(select(UsageLog).where(UsageLog.device_id.in_(device_ids))).all()
        if device_ids
        else []
    )
    daily_stats = (
        session.exec(
            select(DeviceDailyStat).where(DeviceDailyStat.device_id.in_(device_ids))
        ).all()
        if device_ids
        else []
    )
    location_rows = (
        session.exec(
            select(LocationHistory)
            .where(LocationHistory.device_id.in_(device_ids))
            .order_by(LocationHistory.recorded_at.desc())
        ).all()
        if device_ids
        else []
    )
    focus_sessions = session.exec(
        select(FocusSession)
        .where(FocusSession.child_user_id == child_id)
        .order_by(FocusSession.started_at.desc())
    ).all()
    weekly_goals = _list_child_weekly_goals(session, child_id)

    if current_user.family_id is not None:
        record_audit_event(
            session,
            family_id=current_user.family_id,
            actor_user_id=child_id,
            child_user_id=child_id,
            action="DATA_EXPORTED",
            resource="child_data_export",
            result=AuditResult.ALLOWED,
        )

    return ChildDataExportRead(
        exported_at=utcnow(),
        profile=ExportProfileRead(
            id=child_id,
            name=current_user.name,
            email=current_user.email,
            age_group=current_user.age_group.value,
        ),
        consents=[
            ExportConsentRead(
                permission_type=c.permission_type.value,
                status=c.status.value,
                updated_at=ensure_utc(c.updated_at),
            )
            for c in consents
        ],
        consent_history=[
            ExportConsentHistoryRead(
                permission_type=h.permission_type.value,
                old_status=h.old_status.value if h.old_status is not None else None,
                new_status=h.new_status.value,
                changed_at=ensure_utc(h.changed_at),
            )
            for h in consent_history
        ],
        usage_logs=[
            ExportUsageLogRead(
                device_id=u.device_id,
                usage_date=u.usage_date,
                app_name=u.app_name,
                package_name=u.package_name,
                category=u.category,
                duration_mins=u.duration_mins,
                launch_count=u.launch_count,
                recorded_at=ensure_utc(u.recorded_at),
            )
            for u in usage_logs
        ],
        device_daily_stats=[
            ExportDailyStatRead(
                device_id=d.device_id,
                stat_date=d.stat_date,
                unlock_count=d.unlock_count,
                updated_at=ensure_utc(d.updated_at),
            )
            for d in daily_stats
        ],
        focus_sessions=[_to_session_read(s) for s in focus_sessions],
        weekly_goals=weekly_goals,
        location_history=[
            ExportLocationPointRead(
                device_id=loc.device_id,
                latitude=loc.latitude,
                longitude=loc.longitude,
                is_mock=loc.is_mock,
                recorded_at=ensure_utc(loc.recorded_at),
            )
            for loc in location_rows
        ],
    )


@router.post("/my/data/delete", response_model=DeleteDataResponse)
def delete_my_history(
    payload: DeleteDataWrite,
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> DeleteDataResponse:
    assert current_user.id is not None
    child_id = current_user.id

    devices = session.exec(
        select(Device).where(Device.child_user_id == child_id)
    ).all()
    device_ids = [d.id for d in devices if d.id is not None]

    deleted_usage = 0
    deleted_stats = 0
    deleted_locations = 0
    if device_ids:
        res_usage = session.exec(
            delete(UsageLog).where(UsageLog.device_id.in_(device_ids))
        )
        res_stats = session.exec(
            delete(DeviceDailyStat).where(DeviceDailyStat.device_id.in_(device_ids))
        )
        res_locs = session.exec(
            delete(LocationHistory).where(LocationHistory.device_id.in_(device_ids))
        )
        deleted_usage = res_usage.rowcount or 0
        deleted_stats = res_stats.rowcount or 0
        deleted_locations = res_locs.rowcount or 0

    res_flagged = session.exec(
        delete(FlaggedNotificationAlert).where(
            FlaggedNotificationAlert.child_user_id == child_id
        )
    )
    deleted_flagged = res_flagged.rowcount or 0

    for device in devices:
        device.active_package = None
        device.active_app_name = None
        device.active_since = None
        session.add(device)

    session.commit()

    if current_user.family_id is not None:
        record_audit_event(
            session,
            family_id=current_user.family_id,
            actor_user_id=child_id,
            child_user_id=child_id,
            action="DATA_DELETED",
            resource="child_data_history",
            result=AuditResult.ALLOWED,
        )

    return DeleteDataResponse(
        deleted_usage_logs=deleted_usage,
        deleted_daily_stats=deleted_stats,
        deleted_location_history=deleted_locations,
        deleted_flagged_notifications=deleted_flagged,
        cleared_devices=len(devices),
    )


@router.get("/autonomy/my", response_model=AutonomyScoreRead)
def get_my_autonomy_score(
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> AutonomyScoreRead:
    return _compute_autonomy_score(session, current_user)


@router.get("/children/{child_user_id}/autonomy", response_model=AutonomyScoreRead)
def get_child_autonomy_score(
    child: User = Depends(
        require_consent(PermissionType.usage_summary, "autonomy_score")
    ),
    session: Session = Depends(get_session),
) -> AutonomyScoreRead:
    return _compute_autonomy_score(session, child)
