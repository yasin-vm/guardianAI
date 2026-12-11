"""Authorization helpers for child-device telemetry uploads."""

from fastapi import HTTPException, status
from sqlmodel import Session, select

from app.db.models import (
    ConsentPermission,
    ConsentStatus,
    Device,
    PermissionType,
    User,
)


def get_owned_device(
    session: Session, child: User, device_id: int
) -> Device:
    if child.id is None or child.family_id is None:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Paired device not found",
        )

    device = session.get(Device, device_id)
    if device is None or device.child_user_id != child.id:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Paired device not found",
        )
    return device


def require_child_consent(
    session: Session,
    child: User,
    permission: PermissionType,
) -> None:
    if child.id is None:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Child not found",
        )

    consent = session.exec(
        select(ConsentPermission.status).where(
            ConsentPermission.child_user_id == child.id,
            ConsentPermission.permission_type == permission,
        )
    ).first()
    if consent != ConsentStatus.GRANTED:
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail=f"Child consent is required ({permission.value})",
        )
