"""Parent-managed recurring bedtime and school schedules."""

from datetime import time

from fastapi import APIRouter, Depends, HTTPException, status
from pydantic import BaseModel, ConfigDict, Field, field_validator, model_validator
from sqlmodel import Session, select

from app.core.security import require_roles
from app.db.models import ScheduleRule, ScheduleType, User, UserRole
from app.db.session import get_session
from app.routers.policies import _family_child
from app.services.fcm_service import send_policy_sync

router = APIRouter(prefix="/policies/schedules", tags=["schedules"])


class ScheduleWrite(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True)

    schedule_type: ScheduleType
    days_of_week: list[int] = Field(min_length=1, max_length=7)
    start_time: time
    end_time: time
    enabled: bool = True
    allowed_packages: list[str] = Field(default_factory=list, max_length=200)

    @field_validator("days_of_week")
    @classmethod
    def validate_days_of_week(cls, value: list[int]) -> list[int]:
        if any(day < 0 or day > 6 for day in value) or len(set(value)) != len(value):
            raise ValueError("days_of_week must be unique weekday numbers from 0 to 6")
        return sorted(value)

    @field_validator("allowed_packages")
    @classmethod
    def validate_packages(cls, value: list[str]) -> list[str]:
        if any(not package or len(package) > 255 for package in value):
            raise ValueError("allowed package names must be 1 to 255 characters")
        if len(set(value)) != len(value):
            raise ValueError("allowed packages must be unique")
        return value

    @model_validator(mode="after")
    def validate_window(self) -> "ScheduleWrite":
        if self.start_time == self.end_time:
            raise ValueError("schedule start and end times must differ")
        return self


class ScheduleRead(BaseModel):
    id: int
    child_user_id: int
    schedule_type: ScheduleType
    days_of_week: list[int]
    start_time: time
    end_time: time
    enabled: bool
    allowed_packages: list[str]


class ScheduleEnabledUpdate(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)

    enabled: bool


def _read(rule: ScheduleRule) -> ScheduleRead:
    assert rule.id is not None
    return ScheduleRead(
        id=rule.id,
        child_user_id=rule.child_user_id,
        schedule_type=rule.schedule_type,
        days_of_week=rule.days_of_week,
        start_time=rule.start_time,
        end_time=rule.end_time,
        enabled=rule.enabled,
        allowed_packages=rule.allowed_packages,
    )


def _get_schedule(
    session: Session, child_user_id: int, schedule_id: int
) -> ScheduleRule:
    rule = session.exec(
        select(ScheduleRule).where(
            ScheduleRule.id == schedule_id,
            ScheduleRule.child_user_id == child_user_id,
        )
    ).first()
    if rule is None:
        raise HTTPException(status_code=404, detail="Schedule not found")
    return rule


@router.get("/{child_user_id}", response_model=list[ScheduleRead])
def list_schedules(
    child_user_id: int,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> list[ScheduleRead]:
    child = _family_child(session, current_user, child_user_id)
    rules = session.exec(
        select(ScheduleRule)
        .where(
            ScheduleRule.family_id == current_user.family_id,
            ScheduleRule.child_user_id == child.id,
        )
        .order_by(ScheduleRule.id)
    ).all()
    return [_read(rule) for rule in rules]


@router.post(
    "/{child_user_id}",
    response_model=ScheduleRead,
    status_code=status.HTTP_201_CREATED,
)
def create_schedule(
    child_user_id: int,
    payload: ScheduleWrite,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> ScheduleRead:
    child = _family_child(session, current_user, child_user_id)
    assert child.id is not None and current_user.family_id is not None
    rule = ScheduleRule(
        family_id=current_user.family_id,
        child_user_id=child.id,
        **payload.model_dump(),
    )
    session.add(rule)
    session.commit()
    session.refresh(rule)
    send_policy_sync(session, child.id)
    return _read(rule)


@router.put("/{child_user_id}/{schedule_id}", response_model=ScheduleRead)
def update_schedule(
    child_user_id: int,
    schedule_id: int,
    payload: ScheduleWrite,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> ScheduleRead:
    child = _family_child(session, current_user, child_user_id)
    rule = _get_schedule(session, child.id, schedule_id)
    for key, value in payload.model_dump().items():
        setattr(rule, key, value)
    session.add(rule)
    session.commit()
    session.refresh(rule)
    send_policy_sync(session, child.id)
    return _read(rule)


@router.delete(
    "/{child_user_id}/{schedule_id}",
    status_code=status.HTTP_204_NO_CONTENT,
)
def delete_schedule(
    child_user_id: int,
    schedule_id: int,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> None:
    child = _family_child(session, current_user, child_user_id)
    rule = _get_schedule(session, child.id, schedule_id)
    session.delete(rule)
    session.commit()
    send_policy_sync(session, child.id)


@router.post(
    "/{child_user_id}/{schedule_id}/toggle",
    response_model=ScheduleRead,
)
def toggle_schedule(
    child_user_id: int,
    schedule_id: int,
    payload: ScheduleEnabledUpdate,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> ScheduleRead:
    child = _family_child(session, current_user, child_user_id)
    rule = _get_schedule(session, child.id, schedule_id)
    rule.enabled = payload.enabled
    session.add(rule)
    session.commit()
    session.refresh(rule)
    send_policy_sync(session, child.id)
    return _read(rule)
