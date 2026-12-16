"""Parent-read location endpoints (ConsentGatekeeper-guarded)."""

from datetime import datetime

from fastapi import APIRouter, Depends
from pydantic import BaseModel, ConfigDict, Field
from sqlmodel import Session, select

from app.core.security import require_roles
from app.db.models import Device, PermissionType, User, UserRole, utcnow
from app.db.session import get_session
from app.services.device_telemetry import get_owned_device, require_child_consent
from app.services.consent_gatekeeper import require_consent

router = APIRouter(prefix="/location", tags=["location"])


class DeviceLocationRead(BaseModel):
    device_id: int
    device_name: str
    latest_lat: float | None
    latest_lng: float | None
    battery_level: int | None
    last_seen_at: datetime | None


class LiveLocationResponse(BaseModel):
    child_user_id: int
    devices: list[DeviceLocationRead]


class LocationHistoryEntryRead(BaseModel):
    id: int
    device_id: int
    latitude: float
    longitude: float
    recorded_at: datetime


class LocationHistoryResponse(BaseModel):
    child_user_id: int
    entries: list[LocationHistoryEntryRead]


class LocationUpdateRequest(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)

    device_id: int = Field(gt=0)
    latitude: float = Field(ge=-90, le=90)
    longitude: float = Field(ge=-180, le=180)
    battery_level: int = Field(ge=0, le=100)


class LocationUpdateResponse(BaseModel):
    device_id: int
    latest_lat: float
    latest_lng: float
    battery_level: int
    last_seen_at: datetime


@router.post("/update", response_model=LocationUpdateResponse)
def update_child_location(
    payload: LocationUpdateRequest,
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> LocationUpdateResponse:
    device = get_owned_device(session, current_user, payload.device_id)
    require_child_consent(session, current_user, PermissionType.live_location)

    device.latest_lat = payload.latitude
    device.latest_lng = payload.longitude
    device.battery_level = payload.battery_level
    updated_at = utcnow()
    device.last_seen_at = updated_at
    session.add(device)
    session.commit()
    return LocationUpdateResponse(
        device_id=payload.device_id,
        latest_lat=payload.latitude,
        latest_lng=payload.longitude,
        battery_level=payload.battery_level,
        last_seen_at=updated_at,
    )


@router.get("/{child_user_id}/live", response_model=LiveLocationResponse)
def get_live_location(
    child: User = Depends(require_consent(PermissionType.live_location, "live_location")),
    session: Session = Depends(get_session),
) -> LiveLocationResponse:
    assert child.id is not None
    devices = session.exec(
        select(Device)
        .where(Device.child_user_id == child.id)
        .order_by(Device.last_seen_at.desc().nulls_last())
    ).all()
    return LiveLocationResponse(
        child_user_id=child.id,
        devices=[
            DeviceLocationRead(
                device_id=d.id,
                device_name=d.device_name,
                latest_lat=d.latest_lat,
                latest_lng=d.latest_lng,
                battery_level=d.battery_level,
                last_seen_at=d.last_seen_at,
            )
            for d in devices
            if d.id is not None
        ],
    )


@router.get("/{child_user_id}/history", response_model=LocationHistoryResponse)
def get_location_history(
    child: User = Depends(
        require_consent(PermissionType.location_history, "location_history")
    ),
) -> LocationHistoryResponse:
    """Consent-gated location history endpoint (location_history table added in Milestone 8)."""
    assert child.id is not None
    return LocationHistoryResponse(child_user_id=child.id, entries=[])
