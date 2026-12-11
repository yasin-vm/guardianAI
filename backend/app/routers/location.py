"""Parent-read location endpoints (ConsentGatekeeper-guarded)."""

from datetime import datetime

from fastapi import APIRouter, Depends
from pydantic import BaseModel
from sqlmodel import Session, select

from app.db.models import Device, PermissionType, User
from app.db.session import get_session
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


@router.get("/{child_user_id}/live", response_model=LiveLocationResponse)
def get_live_location(
    child: User = Depends(require_consent(PermissionType.live_location, "live_location")),
    session: Session = Depends(get_session),
) -> LiveLocationResponse:
    assert child.id is not None
    devices = session.exec(select(Device).where(Device.child_user_id == child.id)).all()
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
