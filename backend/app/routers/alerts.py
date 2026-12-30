"""Safety Net watchdog alerts, independent of data-sharing consent."""

from datetime import datetime
from enum import Enum

from fastapi import APIRouter, Depends, HTTPException, Query, status
from pydantic import BaseModel, ConfigDict, Field
from sqlalchemy import update
from sqlmodel import Session, select

from app.core.security import require_roles
from app.db.models import (
    Alert,
    AlertSeverity,
    FlaggedNotificationAlert,
    User,
    UserRole,
    utcnow,
)
from app.db.session import get_session
from app.services.fcm_service import send_family_notification

router = APIRouter(prefix="/alerts", tags=["alerts"])


class WatchdogEvent(str, Enum):
    USAGE_ACCESS_DISABLED = "USAGE_ACCESS_DISABLED"
    USAGE_ACCESS_RESTORED = "USAGE_ACCESS_RESTORED"
    ACCESSIBILITY_DISABLED = "ACCESSIBILITY_DISABLED"
    ACCESSIBILITY_RESTORED = "ACCESSIBILITY_RESTORED"
    CLOCK_TAMPERED = "CLOCK_TAMPERED"
    HEARTBEAT_MISSED = "HEARTBEAT_MISSED"


class WatchdogRequest(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True)

    event_type: WatchdogEvent
    details: str = Field(default="", max_length=500)


class AlertRead(BaseModel):
    id: int
    child_user_id: int | None
    alert_type: str
    severity: AlertSeverity
    message: str
    is_read: bool
    created_at: datetime


class MarkAllReadResponse(BaseModel):
    alerts_updated: int
    flagged_notifications_updated: int


def _to_read(alert: Alert) -> AlertRead:
    assert alert.id is not None
    return AlertRead(
        id=alert.id,
        child_user_id=alert.child_user_id,
        alert_type=alert.alert_type,
        severity=alert.severity,
        message=alert.message,
        is_read=alert.is_read,
        created_at=alert.created_at,
    )


@router.post("/watchdog", response_model=AlertRead, status_code=status.HTTP_201_CREATED)
def create_watchdog_alert(
    payload: WatchdogRequest,
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> AlertRead:
    if current_user.id is None or current_user.family_id is None:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="Child must be paired with a family to report watchdog alerts",
        )
    alert = Alert(
        family_id=current_user.family_id,
        child_user_id=current_user.id,
        alert_type=payload.event_type.value,
        severity=(
            AlertSeverity.INFO
            if payload.event_type
            in {
                WatchdogEvent.USAGE_ACCESS_RESTORED,
                WatchdogEvent.ACCESSIBILITY_RESTORED,
            }
            else AlertSeverity.WARNING
        ),
        message=(
            f"{payload.event_type.value.replace('_', ' ').title()}"
            + (f": {payload.details}" if payload.details else "")
        ),
        created_at=utcnow(),
    )
    session.add(alert)
    session.commit()
    session.refresh(alert)
    if payload.event_type in {
        WatchdogEvent.USAGE_ACCESS_DISABLED,
        WatchdogEvent.ACCESSIBILITY_DISABLED,
    }:
        send_family_notification(
            session,
            current_user.family_id,
            title="Safety Permission Off",
            body=alert.message,
            data_type="PERMISSION_TAMPER",
        )
    return _to_read(alert)


@router.get("", response_model=list[AlertRead])
def list_family_alerts(
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    limit: int = Query(default=50, ge=1, le=200),
    session: Session = Depends(get_session),
) -> list[AlertRead]:
    if current_user.family_id is None:
        raise HTTPException(status_code=404, detail="Family not found")
    alerts = session.exec(
        select(Alert)
        .where(Alert.family_id == current_user.family_id)
        .order_by(Alert.created_at.desc(), Alert.id.desc())  # type: ignore[union-attr]
        .limit(limit)
    ).all()
    return [_to_read(alert) for alert in alerts]


@router.post("/mark-all-read", response_model=MarkAllReadResponse)
def mark_all_family_alerts_read(
    current_user: User = Depends(
        require_roles(UserRole.PARENT, UserRole.ADMIN)
    ),
    session: Session = Depends(get_session),
) -> MarkAllReadResponse:
    if current_user.family_id is None:
        raise HTTPException(status_code=404, detail="Family not found")

    alerts_result = session.exec(
        update(Alert)
        .where(
            Alert.family_id == current_user.family_id,
            Alert.is_read.is_(False),
            Alert.alert_type != "SOS",
        )
        .values(is_read=True)
    )
    child_ids = select(User.id).where(
        User.family_id == current_user.family_id,
        User.role == UserRole.CHILD,
    )
    flagged_result = session.exec(
        update(FlaggedNotificationAlert)
        .where(
            FlaggedNotificationAlert.child_user_id.in_(child_ids),
            FlaggedNotificationAlert.parent_ack.is_(False),
        )
        .values(parent_ack=True)
    )
    session.commit()

    return MarkAllReadResponse(
        alerts_updated=alerts_result.rowcount or 0,
        flagged_notifications_updated=flagged_result.rowcount or 0,
    )


@router.post("/{alert_id}/read", response_model=AlertRead)
def mark_alert_read(
    alert_id: int,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> AlertRead:
    alert = session.exec(
        select(Alert).where(
            Alert.id == alert_id,
            Alert.family_id == current_user.family_id,
        )
    ).first()
    if alert is None:
        raise HTTPException(status_code=404, detail="Alert not found")
    alert.is_read = True
    session.add(alert)
    session.commit()
    session.refresh(alert)
    return _to_read(alert)
