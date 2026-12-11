"""Zero-bypass ConsentGatekeeper FastAPI dependency.

Every Parent endpoint that returns child data (usage, flagged content,
live location, location history) MUST depend on `require_consent(...)`.
If consent is not explicitly GRANTED, it logs DENIED and raises HTTP 403.
"""

from collections.abc import Callable

from fastapi import Depends, HTTPException, status
from sqlmodel import Session, select

from app.core.security import get_current_user
from app.db.models import (
    AuditResult,
    ConsentPermission,
    ConsentStatus,
    PermissionType,
    User,
    UserRole,
)
from app.db.session import get_session
from app.services.audit_service import record_audit_event


def require_consent(permission: PermissionType, resource: str) -> Callable[..., User]:
    """Return a FastAPI dependency that enforces Parent role, same family, and GRANTED consent."""

    def _gatekeeper(
        child_user_id: int,
        current_user: User = Depends(get_current_user),
        session: Session = Depends(get_session),
    ) -> User:
        assert current_user.id is not None
        action = f"READ:{permission.value}"

        if current_user.role != UserRole.PARENT:
            if current_user.family_id is not None:
                record_audit_event(
                    session,
                    family_id=current_user.family_id,
                    actor_user_id=current_user.id,
                    child_user_id=None,
                    action=action,
                    resource=resource,
                    result=AuditResult.DENIED,
                )
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail="Parent role required to access child data",
            )

        if current_user.family_id is None:
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail="Parent must belong to a family",
            )

        child = session.get(User, child_user_id)
        if (
            child is None
            or child.id is None
            or child.role != UserRole.CHILD
            or child.family_id != current_user.family_id
        ):
            record_audit_event(
                session,
                family_id=current_user.family_id,
                actor_user_id=current_user.id,
                child_user_id=None,
                action=action,
                resource=resource,
                result=AuditResult.DENIED,
            )
            raise HTTPException(
                status_code=status.HTTP_404_NOT_FOUND,
                detail="Child not found",
            )

        perm = session.exec(
            select(ConsentPermission).where(
                ConsentPermission.child_user_id == child.id,
                ConsentPermission.permission_type == permission,
            )
        ).first()

        if perm is None or perm.status != ConsentStatus.GRANTED:
            record_audit_event(
                session,
                family_id=current_user.family_id,
                actor_user_id=current_user.id,
                child_user_id=child.id,
                action=action,
                resource=resource,
                result=AuditResult.DENIED,
            )
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail=f"Access paused by child consent ({permission.value})",
            )

        record_audit_event(
            session,
            family_id=current_user.family_id,
            actor_user_id=current_user.id,
            child_user_id=child.id,
            action=action,
            resource=resource,
            result=AuditResult.ALLOWED,
        )
        return child

    _gatekeeper._is_consent_gatekeeper = True  # type: ignore[attr-defined]
    _gatekeeper._consent_permission = permission  # type: ignore[attr-defined]
    return _gatekeeper
