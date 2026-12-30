"""Best-effort Firebase Cloud Messaging HTTP v1 delivery."""

import logging
import os
from pathlib import Path
from typing import Any

from sqlmodel import Session, select

from app.core.config import settings
from app.db.models import Device, User, UserRole

logger = logging.getLogger(__name__)
_firebase_app: Any | None = None


def _get_firebase_app() -> Any | None:
    global _firebase_app
    credentials_path = (
        os.environ.get("GOOGLE_APPLICATION_CREDENTIALS", "").strip()
        or settings.firebase_credentials_path.strip()
    )
    project_id = settings.firebase_project_id.strip()
    if not credentials_path or not Path(credentials_path).is_file():
        logger.info("Firebase messaging disabled: credentials are not configured")
        return None
    if _firebase_app is not None:
        return _firebase_app
    try:
        import firebase_admin
        from firebase_admin import credentials

        firebase_credentials = credentials.Certificate(credentials_path)
        resolved_project_id = project_id or firebase_credentials.project_id
        if not resolved_project_id:
            logger.info("Firebase messaging disabled: project ID is not configured")
            return None
        try:
            _firebase_app = firebase_admin.get_app()
        except ValueError:
            _firebase_app = firebase_admin.initialize_app(
                firebase_credentials,
                {"projectId": resolved_project_id},
            )
        return _firebase_app
    except Exception:
        logger.warning("Firebase messaging initialization failed")
        return None


def send_fcm(
    token: str | None,
    *,
    data: dict[str, str],
    extra_data: dict[str, str] | None = None,
    title: str | None = None,
    body: str | None = None,
    notification_tag: str | None = None,
) -> None:
    """Send a data-only Android high-priority message; missing config is a safe no-op."""
    if not token:
        return
    app = _get_firebase_app()
    if app is None:
        return
    try:
        from firebase_admin import messaging

        message_data = {**data, **(extra_data or {})}
        if title is not None:
            message_data["title"] = title
        if body is not None:
            message_data["body"] = body
        if notification_tag is not None:
            message_data["notification_tag"] = notification_tag
        message = messaging.Message(
            token=token,
            data=message_data,
            android=messaging.AndroidConfig(
                priority="high",
            ),
        )
        messaging.send(message, app=app)
    except Exception:
        logger.warning("Firebase message delivery failed")


def send_policy_sync(session: Session, child_user_id: int) -> None:
    devices = session.exec(
        select(Device).where(Device.child_user_id == child_user_id)
    ).all()
    for device in devices:
        send_fcm(device.fcm_token, data={"type": "SYNC_POLICIES"})


def send_family_notification(
    session: Session,
    family_id: int,
    *,
    title: str,
    body: str,
    data_type: str,
    extra_data: dict[str, str] | None = None,
    notification_tag: str | None = None,
) -> None:
    parents = session.exec(
        select(User).where(
            User.family_id == family_id,
            User.role == UserRole.PARENT,
        )
    ).all()
    for parent in parents:
        send_fcm(
            parent.fcm_token,
            data={"type": data_type},
            extra_data=extra_data,
            title=title,
            body=body,
            notification_tag=notification_tag,
        )


def send_child_notification(
    session: Session,
    child_user_id: int,
    *,
    title: str,
    body: str,
    data_type: str,
) -> None:
    devices = session.exec(
        select(Device).where(Device.child_user_id == child_user_id)
    ).all()
    for device in devices:
        send_fcm(
            device.fcm_token,
            data={"type": data_type},
            title=title,
            body=body,
        )
