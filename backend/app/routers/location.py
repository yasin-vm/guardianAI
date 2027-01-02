"""Parent-read location endpoints (ConsentGatekeeper-guarded)."""

import json
import math
from datetime import datetime, timedelta
from typing import Literal

from fastapi import APIRouter, Body, Depends, HTTPException, Response, status
from pydantic import BaseModel, ConfigDict, Field, field_validator, model_validator
from sqlmodel import Session, select

from app.core.security import (
    ensure_utc,
    get_current_user,
    hash_password,
    require_roles,
    verify_password,
)
from app.db.models import (
    Alert,
    AlertSeverity,
    AuditResult,
    Device,
    Geofence,
    ConsentPermission,
    ConsentStatus,
    LocationHistory,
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
from app.services.fcm_service import send_child_notification, send_family_notification
from app.services.polygon_geofence import (
    is_point_in_geofence,
    parse_polygon_points,
    polygon_centroid,
    validate_polygon_points,
)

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
    is_mock: bool = False


class LocationHistoryResponse(BaseModel):
    child_user_id: int
    entries: list[LocationHistoryEntryRead]


class LocationUpdateRequest(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)

    device_id: int = Field(gt=0)
    latitude: float = Field(ge=-90, le=90)
    longitude: float = Field(ge=-180, le=180)
    battery_level: int = Field(ge=0, le=100)
    is_mock: bool = False


class LocationUpdateResponse(BaseModel):
    device_id: int
    latest_lat: float
    latest_lng: float
    battery_level: int
    last_seen_at: datetime
    mock_gps_detected: bool = False


class ParentLocationSharingWrite(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)

    enabled: bool


class ParentLocationSharingResponse(BaseModel):
    enabled: bool


class ParentLocationRead(BaseModel):
    lat: float
    lng: float
    updated_at: datetime
    display_name: str


class ParentLocationReport(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)

    lat: float = Field(ge=-90, le=90, allow_inf_nan=False)
    lng: float = Field(ge=-180, le=180, allow_inf_nan=False)


class GeofenceWrite(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True, strict=True)

    name: str = Field(min_length=1, max_length=120)
    latitude: float = Field(ge=-90, le=90, allow_inf_nan=False)
    longitude: float = Field(ge=-180, le=180, allow_inf_nan=False)
    radius_meters: int = Field(ge=100, le=1000)
    notify_on_entry: bool = True
    notify_on_exit: bool = True
    zone_type: Literal["SAFE", "RESTRICTED"] = "SAFE"
    polygon_points: list[list[float]] | None = None

    @field_validator("polygon_points")
    @classmethod
    def check_polygon_points(
        cls, value: list[list[float]] | None
    ) -> list[list[float]] | None:
        return validate_polygon_points(value)


class GeofenceUpdate(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True, strict=True)

    name: str | None = Field(default=None, min_length=1, max_length=120)
    latitude: float | None = Field(default=None, ge=-90, le=90, allow_inf_nan=False)
    longitude: float | None = Field(default=None, ge=-180, le=180, allow_inf_nan=False)
    radius_meters: int | None = Field(default=None, ge=100, le=1000)
    notify_on_entry: bool | None = None
    notify_on_exit: bool | None = None
    is_active: bool | None = None
    zone_type: Literal["SAFE", "RESTRICTED"] | None = None
    polygon_points: list[list[float]] | None = None

    @field_validator("polygon_points")
    @classmethod
    def check_polygon_points(
        cls, value: list[list[float]] | None
    ) -> list[list[float]] | None:
        return validate_polygon_points(value)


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
    zone_type: Literal["SAFE", "RESTRICTED"] = "SAFE"
    polygon_points: list[list[float]] | None = None
    created_at: datetime


class ChildMapResponse(LiveLocationResponse):
    geofences: list[GeofenceRead]
    parent_location: ParentLocationRead | None = None


def _geofence_to_read(geofence: Geofence) -> GeofenceRead:
    return GeofenceRead(
        id=geofence.id,  # type: ignore[arg-type]
        family_id=geofence.family_id,
        child_user_id=geofence.child_user_id,
        name=geofence.name,
        latitude=geofence.latitude,
        longitude=geofence.longitude,
        radius_meters=geofence.radius_meters,
        notify_on_entry=geofence.notify_on_entry,
        notify_on_exit=geofence.notify_on_exit,
        is_active=geofence.is_active,
        zone_type=geofence.zone_type,  # type: ignore[arg-type]
        polygon_points=parse_polygon_points(geofence.polygon_points_json),
        created_at=geofence.created_at,
    )


class SosPinStatusRead(BaseModel):
    has_pin: bool
    locked_until: datetime | None = None
    failed_attempts: int = 0


class SosPinWrite(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True, strict=True)

    pin: str = Field(pattern=r"^\d{4,6}$")
    current_pin: str | None = Field(default=None, pattern=r"^\d{4,6}$")


class SosResolveWrite(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True, strict=True)

    pin: str | None = Field(default=None, max_length=6)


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
    lat = payload.latitude
    lon = payload.longitude
    radius = max(100, min(1000, payload.radius_meters))
    polygon_json: str | None = None
    if payload.polygon_points is not None:
        lat, lon = polygon_centroid(payload.polygon_points)
        polygon_json = json.dumps(payload.polygon_points)
    geofence = Geofence(
        family_id=family_id,
        child_user_id=child_user_id,
        name=payload.name,
        latitude=lat,
        longitude=lon,
        radius_meters=radius,
        notify_on_entry=payload.notify_on_entry,
        notify_on_exit=payload.notify_on_exit,
        zone_type=payload.zone_type,
        polygon_points_json=polygon_json,
    )
    session.add(geofence)
    session.commit()
    session.refresh(geofence)
    return _geofence_to_read(geofence)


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
    return [_geofence_to_read(item) for item in geofences]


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
    raw_updates = payload.model_dump(exclude_unset=True)
    updates = {
        key: value
        for key, value in raw_updates.items()
        if value is not None
    }
    if not updates and "polygon_points" not in raw_updates:
        raise HTTPException(status_code=422, detail="At least one field is required")
    if "polygon_points" in raw_updates:
        polygon_points = raw_updates["polygon_points"]
        if polygon_points is None:
            geofence.polygon_points_json = None
        else:
            centroid_lat, centroid_lon = polygon_centroid(polygon_points)
            geofence.latitude = centroid_lat
            geofence.longitude = centroid_lon
            geofence.polygon_points_json = json.dumps(polygon_points)
        updates.pop("polygon_points", None)
    for key, value in updates.items():
        setattr(geofence, key, value)
    session.add(geofence)
    session.commit()
    session.refresh(geofence)
    return _geofence_to_read(geofence)


@router.get("/{child_user_id}/map", response_model=ChildMapResponse)
def get_child_own_map(
    child_user_id: int,
    current_user: User = Depends(get_current_user),
    session: Session = Depends(get_session),
) -> ChildMapResponse:
    if current_user.role != UserRole.CHILD or current_user.id != child_user_id:
        raise HTTPException(status_code=403, detail="Only your own map is available")
    assert current_user.id is not None
    devices = session.exec(
        select(Device)
        .where(Device.child_user_id == current_user.id)
        .order_by(Device.last_seen_at.desc().nulls_last())
    ).all()
    geofences = session.exec(
        select(Geofence)
        .where(
            Geofence.child_user_id == current_user.id,
            Geofence.is_active.is_(True),
        )
        .order_by(Geofence.created_at.desc(), Geofence.id.desc())
    ).all()
    parent_location = None
    if current_user.family_id is not None:
        parent = session.exec(
            select(User)
            .where(
                User.family_id == current_user.family_id,
                User.role == UserRole.PARENT,
                User.parent_share_location.is_(True),
                User.parent_last_lat.is_not(None),
                User.parent_last_lng.is_not(None),
                User.parent_location_updated_at.is_not(None),
            )
            .order_by(User.parent_location_updated_at.desc())
        ).first()
        if parent is not None:
            parent_location = ParentLocationRead(
                lat=parent.parent_last_lat,  # type: ignore[arg-type]
                lng=parent.parent_last_lng,  # type: ignore[arg-type]
                updated_at=parent.parent_location_updated_at,  # type: ignore[arg-type]
                display_name=parent.name,
            )
    return ChildMapResponse(
        child_user_id=current_user.id,
        devices=[
            DeviceLocationRead(
                device_id=device.id,
                device_name=device.device_name,
                latest_lat=device.latest_lat,
                latest_lng=device.latest_lng,
                battery_level=device.battery_level,
                last_seen_at=device.last_seen_at,
            )
            for device in devices
            if device.id is not None
        ],
        geofences=[_geofence_to_read(zone) for zone in geofences],
        parent_location=parent_location,
    )


@router.get(
    "/parent/sharing",
    response_model=ParentLocationSharingResponse,
)
def get_parent_location_sharing(
    current_user: User = Depends(require_roles(UserRole.PARENT)),
) -> ParentLocationSharingResponse:
    return ParentLocationSharingResponse(enabled=current_user.parent_share_location)


@router.put(
    "/parent/sharing",
    response_model=ParentLocationSharingResponse,
)
def set_parent_location_sharing(
    payload: ParentLocationSharingWrite,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> ParentLocationSharingResponse:
    current_user.parent_share_location = payload.enabled
    if not payload.enabled:
        current_user.parent_last_lat = None
        current_user.parent_last_lng = None
        current_user.parent_location_updated_at = None
    session.add(current_user)
    session.commit()
    session.refresh(current_user)
    return ParentLocationSharingResponse(enabled=current_user.parent_share_location)


@router.post(
    "/parent/report",
    response_model=ParentLocationRead,
)
def report_parent_location(
    payload: ParentLocationReport,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> ParentLocationRead:
    if not current_user.parent_share_location:
        raise HTTPException(
            status_code=403,
            detail="Enable parent location sharing before reporting location",
        )
    current_user.parent_last_lat = payload.lat
    current_user.parent_last_lng = payload.lng
    current_user.parent_location_updated_at = utcnow()
    session.add(current_user)
    session.commit()
    session.refresh(current_user)
    return ParentLocationRead(
        lat=payload.lat,
        lng=payload.lng,
        updated_at=current_user.parent_location_updated_at,  # type: ignore[arg-type]
        display_name=current_user.name,
    )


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

    history_consent = session.exec(
        select(ConsentPermission.status).where(
            ConsentPermission.child_user_id == current_user.id,
            ConsentPermission.permission_type == PermissionType.location_history,
        )
    ).first()
    if history_consent == ConsentStatus.GRANTED:
        cutoff = updated_at - timedelta(hours=24)
        child_device_ids = [
            d.id
            for d in session.exec(
                select(Device).where(Device.child_user_id == current_user.id)
            ).all()
            if d.id is not None
        ]
        expired_history = session.exec(
            select(LocationHistory)
            .where(
                LocationHistory.device_id.in_(child_device_ids),
                LocationHistory.recorded_at < cutoff,
            )
        ).all()
        for expired in expired_history:
            session.delete(expired)

        latest_history = session.exec(
            select(LocationHistory)
            .where(LocationHistory.device_id == payload.device_id)
            .order_by(LocationHistory.recorded_at.desc(), LocationHistory.id.desc())
            .limit(1)
        ).first()
        duplicate = False
        if latest_history is not None:
            latest_time = ensure_utc(latest_history.recorded_at)
            duplicate = (
                updated_at - latest_time <= timedelta(seconds=60)
                and latest_history.latitude == payload.latitude
                and latest_history.longitude == payload.longitude
            )
        if not duplicate:
            session.add(
                LocationHistory(
                    device_id=payload.device_id,
                    latitude=payload.latitude,
                    longitude=payload.longitude,
                    recorded_at=updated_at,
                    is_mock=payload.is_mock,
                )
            )

    notifications: list[tuple[str, str, str]] = []
    child_notifications: list[tuple[str, str, str]] = []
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
            was_inside = is_point_in_geofence(
                previous_latitude,
                previous_longitude,
                geofence,
                _distance_meters,
            )
            is_inside = is_point_in_geofence(
                payload.latitude,
                payload.longitude,
                geofence,
                _distance_meters,
            )
            if was_inside == is_inside:
                continue
            entered = is_inside
            if (entered and geofence.notify_on_entry) or (
                not entered and geofence.notify_on_exit
            ):
                if entered and geofence.zone_type == "RESTRICTED":
                    data_type = "RESTRICTED_ZONE_ENTRY"
                    severity = AlertSeverity.CRITICAL
                    alert_message = (
                        f"A child entered a restricted area ({geofence.name})."
                    )
                    push_title = "Restricted zone alert"
                    push_body = f"Entered restricted area ({geofence.name})."
                    child_notifications.append(
                        (
                            push_title,
                            f"You entered a restricted area ({geofence.name}) — "
                            "please leave and head to a safe zone.",
                            data_type,
                        )
                    )
                elif not entered and geofence.zone_type == "SAFE":
                    data_type = "GEOFENCE_EXIT"
                    severity = AlertSeverity.CRITICAL
                    alert_message = f"Left {geofence.name} (Stay-in zone)."
                    push_title = "Stay-in zone alert"
                    push_body = alert_message
                    child_notifications.append(
                        (
                            push_title,
                            f"You left {geofence.name} — please return to a safe zone.",
                            data_type,
                        )
                    )
                else:
                    data_type = "GEOFENCE_ENTRY" if entered else "GEOFENCE_EXIT"
                    severity = AlertSeverity.WARNING
                    alert_message = (
                        "A child entered a configured geofence."
                        if entered
                        else "A child exited a configured geofence."
                    )
                    push_title = "Safe zone entered" if entered else "Safe zone exited"
                    push_body = geofence.name
                session.add(
                    Alert(
                        family_id=current_user.family_id,
                        child_user_id=current_user.id,
                        alert_type=data_type,
                        severity=severity,
                        message=alert_message,
                        created_at=updated_at,
                    )
                )
                notifications.append(
                    (
                        data_type,
                        push_title,
                        push_body,
                    )
                )

    mock_gps_detected = payload.is_mock
    if mock_gps_detected:
        mock_cutoff = updated_at - timedelta(minutes=15)
        recent_mock = session.exec(
            select(Alert)
            .where(
                Alert.family_id == current_user.family_id,
                Alert.child_user_id == current_user.id,
                Alert.alert_type == "MOCK_GPS_DETECTED",
                Alert.created_at >= mock_cutoff,
            )
            .order_by(Alert.created_at.desc(), Alert.id.desc())
            .limit(1)
        ).first()
        if recent_mock is None:
            session.add(
                Alert(
                    family_id=current_user.family_id,
                    child_user_id=current_user.id,
                    alert_type="MOCK_GPS_DETECTED",
                    severity=AlertSeverity.CRITICAL,
                    message="Mock location data was detected for this device.",
                    created_at=updated_at,
                )
            )
            notifications.append(
                (
                    "MOCK_GPS_DETECTED",
                    "Mock GPS detected",
                    "The device reported a location that may not be genuine.",
                )
            )
            record_audit_event(
                session,
                family_id=current_user.family_id,
                actor_user_id=current_user.id,
                child_user_id=current_user.id,
                action="SECURITY:mock_gps_detected",
                resource="location_update",
                result=AuditResult.DENIED,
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
        if current_user.id is not None:
            for title, body, data_type in child_notifications:
                send_child_notification(
                    session,
                    current_user.id,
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
        mock_gps_detected=mock_gps_detected,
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
    session: Session = Depends(get_session),
) -> LocationHistoryResponse:
    """Consent-gated 24-hour location history endpoint."""
    assert child.id is not None
    devices = session.exec(
        select(Device).where(Device.child_user_id == child.id)
    ).all()
    cutoff = utcnow() - timedelta(hours=24)
    expired = session.exec(
        select(LocationHistory).where(
            LocationHistory.recorded_at < cutoff,
            LocationHistory.device_id.in_([d.id for d in devices if d.id is not None]),
        )
    ).all() if devices else []
    for row in expired:
        session.delete(row)
    if expired:
        session.commit()

    device_ids = [d.id for d in devices if d.id is not None]
    if not device_ids:
        return LocationHistoryResponse(child_user_id=child.id, entries=[])
    entries = session.exec(
        select(LocationHistory)
        .where(
            LocationHistory.device_id.in_(device_ids),
            LocationHistory.recorded_at >= cutoff,
        )
        .order_by(LocationHistory.recorded_at.desc(), LocationHistory.id.desc())
        .limit(500)
    ).all()
    return LocationHistoryResponse(
        child_user_id=child.id,
        entries=[
            LocationHistoryEntryRead(
                id=row.id,
                device_id=row.device_id,
                latitude=row.latitude,
                longitude=row.longitude,
                recorded_at=ensure_utc(row.recorded_at),
                is_mock=row.is_mock,
            )
            for row in entries
            if row.id is not None
        ],
    )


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
    existing = session.exec(
        select(SosEvent)
        .where(
            SosEvent.family_id == current_user.family_id,
            SosEvent.child_user_id == current_user.id,
            SosEvent.resolved == False,
        )
        .order_by(SosEvent.created_at.desc(), SosEvent.id.desc())
    ).first()
    if existing is not None:
        if payload.latitude is not None and payload.longitude is not None:
            existing.latitude = payload.latitude
            existing.longitude = payload.longitude
            existing.accuracy_meters = payload.accuracy_meters
        if payload.note:
            existing.note = payload.note
        session.add(existing)
        record_audit_event(
            session,
            family_id=current_user.family_id,
            actor_user_id=current_user.id,
            child_user_id=current_user.id,
            action="SOS_PING_UPDATED",
            resource="emergency_sos",
            result=AuditResult.ALLOWED,
        )
        session.commit()
        session.refresh(existing)
        send_family_notification(
            session,
            current_user.family_id,
            title="Emergency SOS Update",
            body="Your child sent another SOS ping.",
            data_type="SOS_EMERGENCY",
        )
        return SosEventRead.model_validate(existing)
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


def _family_parents(session: Session, family_id: int) -> list[User]:
    return list(
        session.exec(
            select(User)
            .where(User.family_id == family_id, User.role == UserRole.PARENT)
            .order_by(User.id)
        ).all()
    )


def _family_sos_pin_user(session: Session, family_id: int) -> User | None:
    for parent in _family_parents(session, family_id):
        if parent.emergency_pin_hash is not None:
            return parent
    return None


def _sync_family_pin_lockout(
    session: Session,
    family_id: int,
    *,
    failed_attempts: int,
    locked_until: datetime | None,
) -> None:
    for parent in _family_parents(session, family_id):
        parent.pin_failed_attempts = failed_attempts
        parent.pin_locked_until = locked_until
        session.add(parent)


@router.get("/sos/pin/status", response_model=SosPinStatusRead)
def get_sos_pin_status(
    current_user: User = Depends(require_roles(UserRole.PARENT, UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> SosPinStatusRead:
    family_id = _require_family_id(current_user)
    pin_owner = _family_sos_pin_user(session, family_id)
    if pin_owner is None:
        return SosPinStatusRead(has_pin=False)
    return SosPinStatusRead(
        has_pin=True,
        locked_until=(
            ensure_utc(pin_owner.pin_locked_until)
            if pin_owner.pin_locked_until is not None
            else None
        ),
        failed_attempts=max(0, pin_owner.pin_failed_attempts),
    )


@router.put("/sos/pin", response_model=SosPinStatusRead)
def set_sos_pin(
    payload: SosPinWrite,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> SosPinStatusRead:
    family_id = _require_family_id(current_user)
    pin_owner = _family_sos_pin_user(session, family_id)
    now = utcnow()
    if pin_owner is not None:
        locked_until = (
            ensure_utc(pin_owner.pin_locked_until)
            if pin_owner.pin_locked_until is not None
            else None
        )
        if locked_until is not None and locked_until > now:
            raise HTTPException(
                status_code=status.HTTP_429_TOO_MANY_REQUESTS,
                detail={"locked_until": locked_until.isoformat()},
            )
        if payload.current_pin is not None:
            if not verify_password(
                payload.current_pin,
                pin_owner.emergency_pin_hash or "",
            ):
                failed_attempts = pin_owner.pin_failed_attempts + 1
                if failed_attempts >= 5:
                    locked_until = now + timedelta(minutes=15)
                    failed_attempts = 5
                    _sync_family_pin_lockout(
                        session,
                        family_id,
                        failed_attempts=failed_attempts,
                        locked_until=locked_until,
                    )
                    session.commit()
                    raise HTTPException(
                        status_code=status.HTTP_429_TOO_MANY_REQUESTS,
                        detail={"locked_until": locked_until.isoformat()},
                    )
                _sync_family_pin_lockout(
                    session,
                    family_id,
                    failed_attempts=failed_attempts,
                    locked_until=None,
                )
                session.commit()
                raise HTTPException(
                    status_code=status.HTTP_403_FORBIDDEN,
                    detail="Current PIN is invalid",
                )

    for parent in _family_parents(session, family_id):
        parent.emergency_pin_hash = hash_password(payload.pin)
        parent.pin_failed_attempts = 0
        parent.pin_locked_until = None
        session.add(parent)
    session.commit()
    return SosPinStatusRead(
        has_pin=True,
        locked_until=None,
        failed_attempts=0,
    )


@router.post("/sos/{sos_id}/resolve", response_model=SosEventRead)
def resolve_sos_event(
    sos_id: int,
    payload: SosResolveWrite | None = Body(default=None),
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
    pin_owner = _family_sos_pin_user(session, family_id)
    if pin_owner is not None:
        now = utcnow()
        locked_until = (
            ensure_utc(pin_owner.pin_locked_until)
            if pin_owner.pin_locked_until is not None
            else None
        )
        if locked_until is not None and locked_until > now:
            raise HTTPException(
                status_code=status.HTTP_429_TOO_MANY_REQUESTS,
                detail={"locked_until": locked_until.isoformat()},
            )
        supplied_pin = payload.pin if payload is not None else None
        pin_valid = (
            supplied_pin is not None
            and bool(
                verify_password(
                    supplied_pin,
                    pin_owner.emergency_pin_hash or "",
                )
            )
        )
        if not pin_valid:
            failed_attempts = pin_owner.pin_failed_attempts + 1
            if failed_attempts >= 5:
                locked_until = now + timedelta(minutes=15)
                _sync_family_pin_lockout(
                    session,
                    family_id,
                    failed_attempts=5,
                    locked_until=locked_until,
                )
                session.commit()
                raise HTTPException(
                    status_code=status.HTTP_429_TOO_MANY_REQUESTS,
                    detail={"locked_until": locked_until.isoformat()},
                )
            _sync_family_pin_lockout(
                session,
                family_id,
                failed_attempts=failed_attempts,
                locked_until=None,
            )
            session.commit()
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail="SOS PIN is invalid",
            )
        _sync_family_pin_lockout(
            session,
            family_id,
            failed_attempts=0,
            locked_until=None,
        )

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
    unread_sos_alerts = session.exec(
        select(Alert).where(
            Alert.child_user_id == event.child_user_id,
            Alert.alert_type == "SOS",
            Alert.is_read.is_(False),
        )
    ).all()
    for alert in unread_sos_alerts:
        alert.is_read = True
        session.add(alert)
    if unread_sos_alerts:
        session.commit()
    session.refresh(event)
    return SosEventRead.model_validate(event)
