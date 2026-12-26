"""Child extra-time requests and parent decisions."""

from datetime import datetime, timedelta
from enum import Enum

from fastapi import APIRouter, Depends, HTTPException, status
from pydantic import BaseModel, ConfigDict, Field, field_validator, model_validator
from sqlmodel import Session, select

from app.core.security import ensure_utc, require_roles
from app.db.models import (
    AuditResult,
    TimeExtensionRequest,
    TimeExtensionStatus,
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

router = APIRouter(prefix="/requests", tags=["requests"])


class ExtraTimeRequestWrite(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True, str_strip_whitespace=True)

    app_name: str = Field(min_length=1, max_length=200)
    package_name: str = Field(min_length=1, max_length=255)
    requested_mins: int = Field(ge=15, le=30)
    reason: str | None = Field(default=None, max_length=200)

    @field_validator("requested_mins")
    @classmethod
    def validate_requested_mins(cls, value: int) -> int:
        if value not in (15, 30):
            raise ValueError("requested_mins must be 15 or 30")
        return value


class RequestResolution(str, Enum):
    APPROVED = "APPROVED"
    DENIED = "DENIED"


class RequestResolveWrite(BaseModel):
    model_config = ConfigDict(extra="forbid")

    granted_mins: int | None = Field(default=None, ge=1, le=1440)
    status: RequestResolution | None = None

    @field_validator("status")
    @classmethod
    def validate_resolution_status(
        cls, value: RequestResolution | None
    ) -> RequestResolution | None:
        if value is not None and value != RequestResolution.DENIED:
            raise ValueError("status may only be DENIED; approvals use granted_mins")
        return value

    @model_validator(mode="after")
    def validate_resolution_choice(self) -> "RequestResolveWrite":
        if (self.granted_mins is None) == (self.status is None):
            raise ValueError("provide either granted_mins or status=DENIED")
        return self


class TimeExtensionRequestRead(BaseModel):
    id: int
    child_user_id: int
    app_name: str
    package_name: str
    requested_mins: int
    granted_mins: int | None
    reason: str | None
    status: TimeExtensionStatus
    decided_by: int | None
    created_at: datetime
    expires_at: datetime | None


def _read(request: TimeExtensionRequest) -> TimeExtensionRequestRead:
    assert request.id is not None
    return TimeExtensionRequestRead(
        id=request.id,
        child_user_id=request.child_user_id,
        app_name=request.app_name,
        package_name=request.package_name,
        requested_mins=request.requested_mins,
        granted_mins=request.granted_mins,
        reason=request.reason,
        status=request.status,
        decided_by=request.decided_by,
        created_at=ensure_utc(request.created_at),
        expires_at=ensure_utc(request.expires_at)
        if request.expires_at is not None
        else None,
    )


@router.post(
    "/extra-time",
    response_model=TimeExtensionRequestRead,
    status_code=status.HTTP_201_CREATED,
)
def request_extra_time(
    payload: ExtraTimeRequestWrite,
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> TimeExtensionRequestRead:
    if current_user.id is None or current_user.family_id is None:
        raise HTTPException(status_code=400, detail="Child must belong to a family")
    request = TimeExtensionRequest(
        child_user_id=current_user.id,
        app_name=payload.app_name,
        package_name=payload.package_name,
        requested_mins=payload.requested_mins,
        reason=payload.reason,
        created_at=utcnow(),
    )
    session.add(request)
    session.commit()
    session.refresh(request)
    send_family_notification(
        session,
        current_user.family_id,
        title="Extra-time request",
        body=f"A child requested {payload.requested_mins} more minutes.",
        data_type="TIME_EXTENSION_REQUEST",
    )
    return _read(request)


@router.get("/my", response_model=list[TimeExtensionRequestRead])
def list_my_requests(
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> list[TimeExtensionRequestRead]:
    assert current_user.id is not None
    requests = session.exec(
        select(TimeExtensionRequest)
        .where(TimeExtensionRequest.child_user_id == current_user.id)
        .order_by(TimeExtensionRequest.created_at.desc(), TimeExtensionRequest.id.desc())
    ).all()
    return [_read(request) for request in requests]


@router.get("/{child_user_id}", response_model=list[TimeExtensionRequestRead])
def list_child_requests(
    child_user_id: int,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> list[TimeExtensionRequestRead]:
    assert current_user.id is not None and current_user.family_id is not None
    child = session.get(User, child_user_id)
    if (
        child is None
        or child.role != UserRole.CHILD
        or child.family_id != current_user.family_id
    ):
        record_audit_event(
            session,
            family_id=current_user.family_id,
            actor_user_id=current_user.id,
            child_user_id=None,
            action="READ",
            resource="time_extension_requests",
            result=AuditResult.DENIED,
        )
        raise HTTPException(status_code=404, detail="Child not found")
    record_audit_event(
        session,
        family_id=current_user.family_id,
        actor_user_id=current_user.id,
        child_user_id=child.id,
        action="READ",
        resource="time_extension_requests",
        result=AuditResult.ALLOWED,
    )
    requests = session.exec(
        select(TimeExtensionRequest)
        .where(TimeExtensionRequest.child_user_id == child_user_id)
        .order_by(TimeExtensionRequest.created_at.desc(), TimeExtensionRequest.id.desc())
    ).all()
    return [_read(request) for request in requests]


@router.post("/{request_id}/resolve", response_model=TimeExtensionRequestRead)
def resolve_request(
    request_id: int,
    payload: RequestResolveWrite,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> TimeExtensionRequestRead:
    assert current_user.id is not None and current_user.family_id is not None
    request = session.get(TimeExtensionRequest, request_id)
    child = session.get(User, request.child_user_id) if request is not None else None
    if (
        request is None
        or child is None
        or child.role != UserRole.CHILD
        or child.family_id != current_user.family_id
    ):
        record_audit_event(
            session,
            family_id=current_user.family_id,
            actor_user_id=current_user.id,
            child_user_id=None,
            action="RESOLVE",
            resource="time_extension_requests",
            result=AuditResult.DENIED,
        )
        raise HTTPException(status_code=404, detail="Request not found")
    record_audit_event(
        session,
        family_id=current_user.family_id,
        actor_user_id=current_user.id,
        child_user_id=child.id,
        action="RESOLVE",
        resource="time_extension_requests",
        result=AuditResult.ALLOWED,
    )
    if request.status != TimeExtensionStatus.PENDING:
        raise HTTPException(status_code=409, detail="Request has already been resolved")

    now = utcnow()
    approved = payload.granted_mins is not None
    request.status = (
        TimeExtensionStatus.APPROVED
        if approved
        else TimeExtensionStatus.DENIED
    )
    request.granted_mins = payload.granted_mins
    request.decided_by = current_user.id
    request.expires_at = (
        now + timedelta(minutes=payload.granted_mins)
        if payload.granted_mins is not None
        else None
    )
    session.add(request)
    session.commit()
    session.refresh(request)
    if approved:
        send_policy_sync(session, child.id)
    send_child_notification(
        session,
        child.id,
        title="Extra-time request update",
        body=(
            f"Your request was approved for {payload.granted_mins} minutes."
            if approved
            else "Your extra-time request was declined."
        ),
        data_type="TIME_EXTENSION_APPROVED"
        if approved
        else "TIME_EXTENSION_DENIED",
    )
    return _read(request)
