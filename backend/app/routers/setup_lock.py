"""Feature 1: Guided Setup Lock flag and OS permission tamper alert endpoints."""

from datetime import timedelta

from fastapi import APIRouter, Depends, HTTPException, status
from pydantic import BaseModel, ConfigDict, Field
from sqlmodel import Session, select

from app.core.security import require_roles
from app.db.models import (
    Alert,
    AlertSeverity,
    AuditResult,
    User,
    UserRole,
    utcnow,
)
from app.db.session import get_session
from app.services.audit_service import record_audit_event
from app.services.fcm_service import send_family_notification, send_policy_sync

router = APIRouter(prefix="/setup-lock", tags=["setup-lock"])


class SetupLockRead(BaseModel):
    child_user_id: int
    setup_lock_enabled: bool


class SetupLockWrite(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)

    setup_lock_enabled: bool


class TamperAlertWrite(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)

    missing_permissions: list[str] = Field(min_length=1, max_length=20)


class TamperAlertRead(BaseModel):
    created: bool
    deduplicated: bool
    alert_id: int | None = None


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
            resource="setup_lock",
            result=AuditResult.DENIED,
        )
        raise HTTPException(status_code=404, detail="Child not found")
    return child


@router.get("/my", response_model=SetupLockRead)
def get_my_setup_lock(
    current_user: User = Depends(require_roles(UserRole.CHILD)),
) -> SetupLockRead:
    assert current_user.id is not None
    return SetupLockRead(
        child_user_id=current_user.id,
        setup_lock_enabled=bool(current_user.setup_lock_enabled),
    )


@router.get("/{child_user_id}", response_model=SetupLockRead)
def get_child_setup_lock(
    child_user_id: int,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> SetupLockRead:
    child = _require_family_child(session, current_user, child_user_id, action="READ")
    assert child.id is not None
    return SetupLockRead(
        child_user_id=child.id,
        setup_lock_enabled=bool(child.setup_lock_enabled),
    )


@router.put("/{child_user_id}", response_model=SetupLockRead)
def update_child_setup_lock(
    child_user_id: int,
    payload: SetupLockWrite,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> SetupLockRead:
    action = (
        "SETUP_LOCK_ENABLED"
        if payload.setup_lock_enabled
        else "SETUP_LOCK_DISABLED"
    )
    child = _require_family_child(session, current_user, child_user_id, action=action)
    assert current_user.id is not None and current_user.family_id is not None
    assert child.id is not None

    child.setup_lock_enabled = payload.setup_lock_enabled
    session.add(child)
    session.commit()
    session.refresh(child)

    record_audit_event(
        session,
        family_id=current_user.family_id,
        actor_user_id=current_user.id,
        child_user_id=child.id,
        action=action,
        resource="setup_lock",
        result=AuditResult.ALLOWED,
    )
    send_policy_sync(session, child.id)
    return SetupLockRead(
        child_user_id=child.id,
        setup_lock_enabled=bool(child.setup_lock_enabled),
    )


@router.post(
    "/tamper-alert",
    response_model=TamperAlertRead,
    status_code=status.HTTP_201_CREATED,
)
def report_permission_tamper_alert(
    payload: TamperAlertWrite,
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> TamperAlertRead:
    if current_user.id is None or current_user.family_id is None:
        raise HTTPException(status_code=400, detail="Child must belong to a family")

    cleaned = [p.strip() for p in payload.missing_permissions if p.strip()]
    if not cleaned:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_CONTENT,
            detail="missing_permissions must contain at least one non-empty entry",
        )

    cutoff = utcnow() - timedelta(minutes=10)
    recent = session.exec(
        select(Alert)
        .where(
            Alert.child_user_id == current_user.id,
            Alert.alert_type == "PERMISSION_TAMPER",
            Alert.created_at >= cutoff,
        )
        .order_by(Alert.created_at.desc())
    ).first()
    if recent is not None:
        return TamperAlertRead(
            created=False,
            deduplicated=True,
            alert_id=recent.id,
        )

    alert = Alert(
        family_id=current_user.family_id,
        child_user_id=current_user.id,
        alert_type="PERMISSION_TAMPER",
        severity=AlertSeverity.CRITICAL,
        message=f"Safety permissions turned off: {', '.join(cleaned)}",
        is_read=False,
        created_at=utcnow(),
    )
    session.add(alert)
    session.commit()
    session.refresh(alert)

    send_family_notification(
        session,
        current_user.family_id,
        title="Safety Permission Off",
        body=f"Missing permissions: {', '.join(cleaned)}",
        data_type="PERMISSION_TAMPER",
    )
    return TamperAlertRead(
        created=True,
        deduplicated=False,
        alert_id=alert.id,
    )
