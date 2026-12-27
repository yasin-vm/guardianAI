"""Milestone 9 (Part 1): Focus Mode sessions and Rewards endpoints."""

from datetime import date, datetime, time, timedelta, timezone
import json

from fastapi import APIRouter, Depends, HTTPException, Response, status
from pydantic import BaseModel, ConfigDict, Field
from sqlmodel import Session, select

from app.core.security import ensure_utc, require_roles
from app.db.models import (
    AuditResult,
    FamilyAgreementRule,
    FocusSession,
    FocusSessionStatus,
    Reward,
    RewardStatus,
    User,
    UserRole,
    WeeklyGoal,
    WeeklyGoalType,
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
