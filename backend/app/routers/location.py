"""Parent-read location endpoints (ConsentGatekeeper-guarded)."""

import math
from datetime import datetime

from fastapi import APIRouter, Depends, HTTPException, Response, status
from pydantic import BaseModel, ConfigDict, Field, model_validator
from sqlmodel import Session, select

from app.core.security import require_roles
from app.db.models import (
    Alert,
    AlertSeverity,
    AuditResult,
    Device,
    Geofence,
    PermissionType,
    SosEvent,
    User,
    UserRole,
    utcnow,
)
from app.db.session import get_session
from app.services.device_telemetry import get_owned_device, require_child_consent
from app.services.consent_gatekeeper import require_consent
from app.services.audit_service import record_audit_event
from app.services.fcm_service import send_family_notification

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


class GeofenceWrite(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True, strict=True)

    name: str = Field(min_length=1, max_length=120)
    latitude: float = Field(ge=-90, le=90, allow_inf_nan=False)
    longitude: float = Field(ge=-180, le=180, allow_inf_nan=False)
    radius_meters: int = Field(ge=100, le=1000)
    notify_on_entry: bool = True
    notify_on_exit: bool = True


class GeofenceUpdate(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True, strict=True)

    name: str | None = Field(default=None, min_length=1, max_length=120)
    latitude: float | None = Field(default=None, ge=-90, le=90, allow_inf_nan=False)
    longitude: float | None = Field(default=None, ge=-180, le=180, allow_inf_nan=False)
    radius_meters: int | None = Field(default=None, ge=100, le=1000)
    notify_on_entry: bool | None = None
    notify_on_exit: bool | None = None
    is_active: bool | None = None


class GeofenceRead(BaseModel):
    model_config = ConfigDict(from_attributes=True)

    id: int
    family_id: int
    child_user_id: int
    name: str
    latitude: float
    longitude: float
    radius_meters: int
    notify_on_entry: bool
    notify_on_exit: bool
    is_active: bool
    created_at: datetime


class SosEventWrite(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True, strict=True)

    latitude: float | None = Field(default=None, ge=-90, le=90, allow_inf_nan=False)
    longitude: float | None = Field(default=None, ge=-180, le=180, allow_inf_nan=False)
    accuracy_meters: float | None = Field(
        default=None, ge=0, allow_inf_nan=False
    )
    note: str | None = Field(default=None, max_length=500)

    @model_validator(mode="after")
    def coordinates_are_a_pair(self) -> "SosEventWrite":
        if (self.latitude is None) != (self.longitude is None):
            raise ValueError("latitude and longitude must be provided together")
        return self


class SosEventRead(BaseModel):
    model_config = ConfigDict(from_attributes=True)

    id: int
    family_id: int
    child_user_id: int
    latitude: float | None
    longitude: float | None
    accuracy_meters: float | None
    note: str | None
    resolved: bool
    created_at: datetime
    resolved_at: datetime | None


def _require_family_id(user: User) -> int:
    if user.family_id is None:
        raise HTTPException(status_code=404, detail="Family not found")
    return user.family_id


def _family_child(
    session: Session, family_id: int, child_user_id: int
) -> User:
    child = session.get(User, child_user_id)
    if child is None or child.role != UserRole.CHILD or child.family_id != family_id:
        raise HTTPException(status_code=404, detail="Child not found")
    return child


def _distance_meters(
    latitude1: float,
    longitude1: float,
    latitude2: float,
    longitude2: float,
) -> float:
    """Return great-circle distance using the Haversine formula."""
    earth_radius_meters = 6_371_008.8
    lat1, lat2 = math.radians(latitude1), math.radians(latitude2)
    latitude_delta = math.radians(latitude2 - latitude1)
    longitude_delta = math.radians(longitude2 - longitude1)
    haversine = (
        math.sin(latitude_delta / 2) ** 2
        + math.cos(lat1) * math.cos(lat2) * math.sin(longitude_delta / 2) ** 2
    )
    return earth_radius_meters * 2 * math.asin(math.sqrt(min(1.0, haversine)))


@router.post(
    "/geofences/{child_user_id}",
    response_model=GeofenceRead,
    status_code=status.HTTP_201_CREATED,
)
def create_geofence(
    child_user_id: int,
    payload: GeofenceWrite,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> GeofenceRead:
    family_id = _require_family_id(current_user)
    _family_child(session, family_id, child_user_id)
    geofence = Geofence(
        family_id=family_id,
        child_user_id=child_user_id,
        name=payload.name,
        latitude=payload.latitude,
        longitude=payload.longitude,
        radius_meters=payload.radius_meters,
        notify_on_entry=payload.notify_on_entry,
        notify_on_exit=payload.notify_on_exit,
    )
    session.add(geofence)
    session.commit()
    session.refresh(geofence)
    return GeofenceRead.model_validate(geofence)


@router.get("/geofences/{child_user_id}", response_model=list[GeofenceRead])
def list_geofences(
    child_user_id: int,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> list[GeofenceRead]:
    family_id = _require_family_id(current_user)
    _family_child(session, family_id, child_user_id)
    geofences = session.exec(
        select(Geofence)
        .where(
            Geofence.family_id == family_id,
            Geofence.child_user_id == child_user_id,
        )
        .order_by(Geofence.created_at.desc(), Geofence.id.desc())
    ).all()
    return [GeofenceRead.model_validate(item) for item in geofences]


@router.patch("/geofences/{geofence_id}", response_model=GeofenceRead)
def update_geofence(
    geofence_id: int,
    payload: GeofenceUpdate,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> GeofenceRead:
    family_id = _require_family_id(current_user)
    geofence = session.exec(
        select(Geofence).where(
            Geofence.id == geofence_id,
            Geofence.family_id == family_id,
        )
    ).first()
    if geofence is None:
        raise HTTPException(status_code=404, detail="Geofence not found")
    updates = {
        key: value
        for key, value in payload.model_dump(exclude_unset=True).items()
        if value is not None
    }
    if not updates:
        raise HTTPException(status_code=422, detail="At least one field is required")
    for key, value in updates.items():
        setattr(geofence, key, value)
    session.add(geofence)
    session.commit()
    session.refresh(geofence)
    return GeofenceRead.model_validate(geofence)


@router.delete("/geofences/{geofence_id}", status_code=status.HTTP_204_NO_CONTENT)
def delete_geofence(
    geofence_id: int,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> Response:
    family_id = _require_family_id(current_user)
    geofence = session.exec(
        select(Geofence).where(
            Geofence.id == geofence_id,
            Geofence.family_id == family_id,
        )
    ).first()
    if geofence is None:
        raise HTTPException(status_code=404, detail="Geofence not found")
    session.delete(geofence)
    session.commit()
    return Response(status_code=status.HTTP_204_NO_CONTENT)


@router.post("/update", response_model=LocationUpdateResponse)
def update_child_location(
    payload: LocationUpdateRequest,
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> LocationUpdateResponse:
    device = get_owned_device(session, current_user, payload.device_id)
    require_child_consent(session, current_user, PermissionType.live_location)

    previous_latitude = device.latest_lat
    previous_longitude = device.latest_lng
    device.latest_lat = payload.latitude
    device.latest_lng = payload.longitude
    device.battery_level = payload.battery_level
    updated_at = utcnow()
    device.last_seen_at = updated_at
    session.add(device)

    notifications: list[tuple[str, str, str]] = []
    if (
        previous_latitude is not None
        and previous_longitude is not None
        and current_user.id is not None
        and current_user.family_id is not None
    ):
        geofences = session.exec(
            select(Geofence).where(
                Geofence.family_id == current_user.family_id,
                Geofence.is_active.is_(True),
                (Geofence.child_user_id.is_(None))
                | (Geofence.child_user_id == current_user.id),
            )
        ).all()
        for geofence in geofences:
            was_inside = (
                _distance_meters(
                    previous_latitude,
                    previous_longitude,
                    geofence.latitude,
                    geofence.longitude,
                )
                <= geofence.radius_meters
            )
            is_inside = (
                _distance_meters(
                    payload.latitude,
                    payload.longitude,
                    geofence.latitude,
                    geofence.longitude,
                )
                <= geofence.radius_meters
            )
            if was_inside == is_inside:
                continue
            entered = is_inside
            if (entered and geofence.notify_on_entry) or (
                not entered and geofence.notify_on_exit
            ):
                data_type = "GEOFENCE_ENTRY" if entered else "GEOFENCE_EXIT"
                session.add(
                    Alert(
                        family_id=current_user.family_id,
                        child_user_id=current_user.id,
                        alert_type=data_type,
                        severity=AlertSeverity.WARNING,
                        message=(
                            "A child entered a configured geofence."
                            if entered
                            else "A child exited a configured geofence."
                        ),
                        created_at=updated_at,
                    )
                )
                notifications.append(
                    (
                        data_type,
                        "Safe zone entered" if entered else "Safe zone exited",
                        geofence.name,
                    )
                )
    session.commit()
    if current_user.family_id is not None:
        for data_type, title, body in notifications:
            send_family_notification(
                session,
                current_user.family_id,
                title=title,
                body=body,
                data_type=data_type,
            )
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


@router.post(
    "/sos",
    response_model=SosEventRead,
    status_code=status.HTTP_201_CREATED,
)
def create_sos_event(
    payload: SosEventWrite,
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> SosEventRead:
    if current_user.id is None or current_user.family_id is None:
        raise HTTPException(
            status_code=400,
            detail="Child must be paired with a family to send an SOS",
        )
    event = SosEvent(
        family_id=current_user.family_id,
        child_user_id=current_user.id,
        latitude=payload.latitude,
        longitude=payload.longitude,
        accuracy_meters=payload.accuracy_meters,
        note=payload.note,
        created_at=utcnow(),
    )
    session.add(event)
    location_message = (
        f"Location: {payload.latitude:.6f}, {payload.longitude:.6f}."
        if payload.latitude is not None and payload.longitude is not None
        else "Location unavailable."
    )
    session.add(
        Alert(
            family_id=current_user.family_id,
            child_user_id=current_user.id,
            alert_type="SOS",
            severity=AlertSeverity.CRITICAL,
            message=f"A child has sent an emergency SOS. {location_message}",
            created_at=event.created_at,
        )
    )
    record_audit_event(
        session,
        family_id=current_user.family_id,
        actor_user_id=current_user.id,
        child_user_id=current_user.id,
        action="SOS_TRIGGERED",
        resource="emergency_sos",
        result=AuditResult.ALLOWED,
    )
    session.commit()
    session.refresh(event)
    send_family_notification(
        session,
        current_user.family_id,
        title="Emergency SOS",
        body="A child has sent an emergency SOS.",
        data_type="SOS_EMERGENCY",
    )
    return SosEventRead.model_validate(event)


@router.get("/sos/{child_user_id}", response_model=list[SosEventRead])
def list_child_sos_events(
    child_user_id: int,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> list[SosEventRead]:
    family_id = _require_family_id(current_user)
    assert current_user.id is not None
    child = session.get(User, child_user_id)
    if child is None or child.role != UserRole.CHILD or child.family_id != family_id:
        audit_child_id = (
            child.id
            if child is not None
            and child.role == UserRole.CHILD
            and child.family_id == family_id
            else None
        )
        record_audit_event(
            session,
            family_id=family_id,
            actor_user_id=current_user.id,
            child_user_id=audit_child_id,
            action="READ:emergency_sos",
            resource="emergency_sos",
            result=AuditResult.DENIED,
        )
        raise HTTPException(status_code=404, detail="Child not found")
    events = session.exec(
        select(SosEvent)
        .where(
            SosEvent.family_id == family_id,
            SosEvent.child_user_id == child_user_id,
        )
        .order_by(SosEvent.created_at.desc(), SosEvent.id.desc())
    ).all()
    record_audit_event(
        session,
        family_id=family_id,
        actor_user_id=current_user.id,
        child_user_id=child_user_id,
        action="READ:emergency_sos",
        resource="emergency_sos",
        result=AuditResult.ALLOWED,
    )
    return [SosEventRead.model_validate(event) for event in events]


@router.post("/sos/{sos_id}/resolve", response_model=SosEventRead)
def resolve_sos_event(
    sos_id: int,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> SosEventRead:
    family_id = _require_family_id(current_user)
    event = session.get(SosEvent, sos_id)
    assert current_user.id is not None
    if event is None or event.family_id != family_id:
        record_audit_event(
            session,
            family_id=family_id,
            actor_user_id=current_user.id,
            child_user_id=None,
            action="RESOLVE:emergency_sos",
            resource="emergency_sos",
            result=AuditResult.DENIED,
        )
        raise HTTPException(status_code=404, detail="SOS event not found")
    event.resolved = True
    if event.resolved_at is None:
        event.resolved_at = utcnow()
    session.add(event)
    record_audit_event(
        session,
        family_id=family_id,
        actor_user_id=current_user.id,
        child_user_id=event.child_user_id,
        action="RESOLVE:emergency_sos",
        resource="emergency_sos",
        result=AuditResult.ALLOWED,
    )
    session.refresh(event)
    return SosEventRead.model_validate(event)
