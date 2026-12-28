"""Child-controlled consent endpoints and child audit log view."""

from datetime import datetime

from fastapi import APIRouter, Depends, HTTPException, Query, status
from pydantic import BaseModel
from sqlmodel import Session, select

from app.core.security import get_current_user, require_roles
from app.db.models import (
    AgeGroup,
    AuditLog,
    AuditResult,
    ConsentHistory,
    ConsentPermission,
    ConsentStatus,
    Device,
    PermissionType,
    User,
    UserRole,
    utcnow,
)
from app.db.session import get_session
from app.routers.auth import ensure_default_child_consents

router = APIRouter(prefix="/consent", tags=["consent"])


class ConsentPermissionRead(BaseModel):
    permission_type: PermissionType
    status: ConsentStatus
    updated_at: datetime


class ConsentUpdateRequest(BaseModel):
    status: ConsentStatus


class ConsentHistoryRead(BaseModel):
    id: int
    permission_type: PermissionType
    old_status: ConsentStatus | None
    new_status: ConsentStatus
    changed_at: datetime


class AuditLogRead(BaseModel):
    id: int
    actor_user_id: int
    actor_name: str
    actor_role: UserRole
    child_user_id: int | None
    action: str
    resource: str
    result: AuditResult
    created_at: datetime


class ConsentPolicyRead(BaseModel):
    age_group: str
    mode: str
    description: str


def consent_policy_for_age(age_group: AgeGroup | str | None) -> tuple[str, str]:
    normalized = age_group.value if isinstance(age_group, AgeGroup) else str(age_group or "")
    if normalized == AgeGroup.KIDS_6_10.value:
        return (
            "PARENT_GUIDED",
            "Parent-guided safety defaults with clear explanations for young kids.",
        )
    if normalized == AgeGroup.PRETEEN_11_14.value:
        return (
            "CO_MANAGED",
            "Co-managed balance where parents and preteens review sharing together.",
        )
    return (
        "TRANSPARENT_CONSENT",
        "Full teen transparency with child-controlled sharing toggles.",
    )


@router.get("/policy", response_model=ConsentPolicyRead)
def get_my_consent_policy(
    current_user: User = Depends(require_roles(UserRole.CHILD)),
) -> ConsentPolicyRead:
    age_value = (
        current_user.age_group.value
        if isinstance(current_user.age_group, AgeGroup)
        else str(current_user.age_group or AgeGroup.PRETEEN_11_14.value)
    )
    mode, description = consent_policy_for_age(age_value)
    return ConsentPolicyRead(
        age_group=age_value,
        mode=mode,
        description=description,
    )


@router.get("", response_model=list[ConsentPermissionRead])
def list_consents(
    child_user_id: int | None = Query(default=None),
    current_user: User = Depends(get_current_user),
    session: Session = Depends(get_session),
) -> list[ConsentPermissionRead]:
    if current_user.role == UserRole.CHILD:
        assert current_user.id is not None
        target_child_id = current_user.id
    elif current_user.role == UserRole.PARENT:
        if child_user_id is None:
            raise HTTPException(
                status_code=status.HTTP_400_BAD_REQUEST,
                detail="child_user_id query parameter is required for parents",
            )
        child = session.get(User, child_user_id)
        if (
            child is None
            or child.role != UserRole.CHILD
            or current_user.family_id is None
            or child.family_id != current_user.family_id
        ):
            raise HTTPException(
                status_code=status.HTTP_404_NOT_FOUND,
                detail="Child not found",
            )
        assert child.id is not None
        target_child_id = child.id
    else:
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="Admins cannot view child consent records",
        )

    ensure_default_child_consents(session, target_child_id)
    session.commit()

    perms = session.exec(
        select(ConsentPermission)
        .where(ConsentPermission.child_user_id == target_child_id)
        .order_by(ConsentPermission.permission_type)
    ).all()
    return [
        ConsentPermissionRead(
            permission_type=p.permission_type,
            status=p.status,
            updated_at=p.updated_at,
        )
        for p in perms
    ]


@router.get("/children/{child_user_id}", response_model=list[ConsentPermissionRead])
def list_child_consents_for_parent(
    child_user_id: int,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> list[ConsentPermissionRead]:
    child = session.get(User, child_user_id)
    if (
        child is None
        or child.role != UserRole.CHILD
        or current_user.family_id is None
        or child.family_id != current_user.family_id
    ):
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Child not found",
        )
    assert child.id is not None
    ensure_default_child_consents(session, child.id)
    session.commit()

    perms = session.exec(
        select(ConsentPermission)
        .where(ConsentPermission.child_user_id == child.id)
        .order_by(ConsentPermission.permission_type)
    ).all()
    return [
        ConsentPermissionRead(
            permission_type=p.permission_type,
            status=p.status,
            updated_at=p.updated_at,
        )
        for p in perms
    ]


@router.put("/{permission_type}", response_model=ConsentPermissionRead)
def update_consent(
    permission_type: PermissionType,
    payload: ConsentUpdateRequest,
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> ConsentPermissionRead:
    assert current_user.id is not None
    perm = session.exec(
        select(ConsentPermission).where(
            ConsentPermission.child_user_id == current_user.id,
            ConsentPermission.permission_type == permission_type,
        )
    ).first()

    if perm is None:
        old_status: ConsentStatus = ConsentStatus.REVOKED
        perm = ConsentPermission(
            child_user_id=current_user.id,
            permission_type=permission_type,
            status=payload.status,
            updated_at=utcnow(),
        )
        session.add(perm)
    else:
        old_status = perm.status
        perm.status = payload.status
        perm.updated_at = utcnow()
        session.add(perm)

    if old_status != payload.status:
        session.add(
            ConsentHistory(
                child_user_id=current_user.id,
                permission_type=permission_type,
                old_status=old_status,
                new_status=payload.status,
                changed_at=utcnow(),
            )
        )

    if (
        permission_type == PermissionType.usage_summary
        and payload.status == ConsentStatus.REVOKED
    ):
        devices = session.exec(
            select(Device).where(Device.child_user_id == current_user.id)
        ).all()
        for device in devices:
            device.active_package = None
            device.active_app_name = None
            device.active_since = None
            session.add(device)

    session.commit()
    session.refresh(perm)
    return ConsentPermissionRead(
        permission_type=perm.permission_type,
        status=perm.status,
        updated_at=perm.updated_at,
    )


@router.get("/history", response_model=list[ConsentHistoryRead])
def get_consent_history(
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> list[ConsentHistoryRead]:
    assert current_user.id is not None
    rows = session.exec(
        select(ConsentHistory)
        .where(ConsentHistory.child_user_id == current_user.id)
        .order_by(ConsentHistory.changed_at.desc(), ConsentHistory.id.desc())  # type: ignore[union-attr]
    ).all()
    return [
        ConsentHistoryRead(
            id=r.id,
            permission_type=r.permission_type,
            old_status=r.old_status,
            new_status=r.new_status,
            changed_at=r.changed_at,
        )
        for r in rows
        if r.id is not None
    ]


@router.get("/audit-log", response_model=list[AuditLogRead])
def get_child_audit_log(
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> list[AuditLogRead]:
    """Allow a child to see every Parent access attempt (ALLOWED or DENIED)."""
    assert current_user.id is not None
    entries = session.exec(
        select(AuditLog)
        .where(AuditLog.child_user_id == current_user.id)
        .order_by(AuditLog.created_at.desc(), AuditLog.id.desc())  # type: ignore[union-attr]
    ).all()

    actor_ids = {e.actor_user_id for e in entries}
    actors: dict[int, User] = {}
    if actor_ids:
        actor_rows = session.exec(
            select(User).where(User.id.in_(actor_ids))  # type: ignore[attr-defined]
        ).all()
        actors = {u.id: u for u in actor_rows if u.id is not None}

    result: list[AuditLogRead] = []
    for entry in entries:
        if entry.id is None:
            continue
        actor = actors.get(entry.actor_user_id)
        result.append(
            AuditLogRead(
                id=entry.id,
                actor_user_id=entry.actor_user_id,
                actor_name=actor.name if actor else "Unknown",
                actor_role=actor.role if actor else UserRole.PARENT,
                child_user_id=entry.child_user_id,
                action=entry.action,
                resource=entry.resource,
                result=entry.result,
                created_at=entry.created_at,
            )
        )
    return result
