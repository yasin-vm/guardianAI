"""Device and parent FCM token registration."""

from fastapi import APIRouter, Depends, HTTPException, status
from pydantic import BaseModel, ConfigDict, Field
from sqlmodel import Session

from app.core.security import require_roles
from app.db.models import User, UserRole
from app.db.session import get_session
from app.services.device_telemetry import get_owned_device

router = APIRouter(prefix="/devices", tags=["devices"])


class FCMTokenWrite(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True, str_strip_whitespace=True)

    fcm_token: str = Field(min_length=1, max_length=4096)
    device_id: int | None = Field(default=None, gt=0)


class FCMTokenRead(BaseModel):
    registered: bool


@router.post("/fcm-token", response_model=FCMTokenRead)
def register_fcm_token(
    payload: FCMTokenWrite,
    current_user: User = Depends(require_roles(UserRole.PARENT, UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> FCMTokenRead:
    if current_user.role == UserRole.PARENT:
        if payload.device_id is not None:
            raise HTTPException(
                status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
                detail="Parents register a user token without device_id",
            )
        current_user.fcm_token = payload.fcm_token
        session.add(current_user)
    else:
        if payload.device_id is None:
            raise HTTPException(
                status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
                detail="Children must provide their paired device_id",
            )
        device = get_owned_device(session, current_user, payload.device_id)
        device.fcm_token = payload.fcm_token
        session.add(device)
    session.commit()
    return FCMTokenRead(registered=True)
