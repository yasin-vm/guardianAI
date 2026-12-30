import sys
import logging
from pathlib import Path
from types import ModuleType
from typing import Any
from unittest.mock import Mock

import pytest
from _pytest.logging import LogCaptureFixture

from app.core.config import settings
from app.services import fcm_service


def test_missing_firebase_credentials_are_a_logged_noop(
    monkeypatch: pytest.MonkeyPatch, caplog: LogCaptureFixture
) -> None:
    caplog.set_level(logging.INFO)
    monkeypatch.setattr(settings, "firebase_credentials_path", "")
    monkeypatch.setattr(settings, "firebase_project_id", "")
    monkeypatch.delenv("GOOGLE_APPLICATION_CREDENTIALS", raising=False)
    monkeypatch.setattr(fcm_service, "_firebase_app", None)

    fcm_service.send_fcm("test-token", data={"type": "SYNC_POLICIES"})

    assert "Firebase messaging disabled: credentials are not configured" in caplog.text


def test_family_notification_forwards_alert_metadata_and_collapse_tag(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    sent: list[dict[str, Any]] = []

    class Parent:
        fcm_token = "parent-token"

    def capture(token: str | None, **kwargs: Any) -> None:
        sent.append({"token": token, **kwargs})

    session = Mock()
    session.exec.return_value.all.return_value = [Parent()]
    monkeypatch.setattr(fcm_service, "send_fcm", capture)
    fcm_service.send_family_notification(
        session,
        1,
        title="Safety Alert",
        body="A flagged message needs review.",
        data_type="FLAGGED_NOTIFICATION",
        extra_data={"child_id": "2", "alert_id": "3"},
        notification_tag="guardian-flagged-3",
    )

    assert sent == [
        {
            "token": "parent-token",
            "data": {"type": "FLAGGED_NOTIFICATION"},
            "extra_data": {"child_id": "2", "alert_id": "3"},
            "title": "Safety Alert",
            "body": "A flagged message needs review.",
            "notification_tag": "guardian-flagged-3",
        }
    ]


@pytest.mark.parametrize(
    "data_type",
    [
        "PAYMENT_APPROVED",
        "PAYMENT_DENIED",
        "TIME_EXTENSION_APPROVED",
        "TIME_EXTENSION_DENIED",
    ],
)
def test_child_decision_notifications_include_render_fields_as_data_only(
    monkeypatch: pytest.MonkeyPatch,
    data_type: str,
) -> None:
    sent: list[dict[str, Any]] = []

    class Device:
        fcm_token = "child-token"

    def capture(token: str | None, **kwargs: Any) -> None:
        sent.append({"token": token, **kwargs})

    session = Mock()
    session.exec.return_value.all.return_value = [Device()]
    monkeypatch.setattr(fcm_service, "send_fcm", capture)
    fcm_service.send_child_notification(
        session,
        2,
        title="Decision",
        body="Parent decision",
        data_type=data_type,
    )

    assert sent[0]["data"] == {"type": data_type}
    assert sent[0]["title"] == "Decision"
    assert sent[0]["body"] == "Parent decision"


def test_send_fcm_builds_data_only_high_priority_message(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    captured: dict[str, Any] = {}

    class FakeAndroidConfig:
        def __init__(self, **kwargs: Any) -> None:
            self.kwargs = kwargs

    class FakeMessage:
        def __init__(self, **kwargs: Any) -> None:
            self.kwargs = kwargs

    messaging = ModuleType("firebase_admin.messaging")
    messaging.AndroidConfig = FakeAndroidConfig  # type: ignore[attr-defined]
    messaging.Message = FakeMessage  # type: ignore[attr-defined]

    def send(message: FakeMessage, *, app: object) -> str:
        captured["message"] = message
        captured["app"] = app
        return "message-id"

    messaging.send = send  # type: ignore[attr-defined]
    firebase_admin = ModuleType("firebase_admin")
    firebase_admin.__path__ = []  # type: ignore[attr-defined]
    firebase_admin.messaging = messaging  # type: ignore[attr-defined]
    monkeypatch.setitem(sys.modules, "firebase_admin", firebase_admin)
    monkeypatch.setitem(sys.modules, "firebase_admin.messaging", messaging)
    monkeypatch.setattr(fcm_service, "_get_firebase_app", lambda: "firebase-app")

    fcm_service.send_fcm(
        "child-token",
        data={"type": "SOS_EMERGENCY"},
        extra_data={"child_id": "4"},
        title="Emergency SOS",
        body="A child needs help.",
        notification_tag="guardian-sos-9",
    )

    message = captured["message"].kwargs
    assert message["token"] == "child-token"
    assert message["data"] == {
        "type": "SOS_EMERGENCY",
        "child_id": "4",
        "title": "Emergency SOS",
        "body": "A child needs help.",
        "notification_tag": "guardian-sos-9",
    }
    assert message["android"].kwargs == {"priority": "high"}
    assert "notification" not in message


def test_google_credentials_path_takes_precedence_and_uses_certificate_project(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    initialized: dict[str, Any] = {}
    certificate_paths: list[str] = []

    class FakeCertificate:
        def __init__(self, path: str) -> None:
            certificate_paths.append(path)
            self.project_id = "certificate-project"

    firebase_admin = ModuleType("firebase_admin")
    firebase_admin.__path__ = []  # type: ignore[attr-defined]
    credentials = ModuleType("firebase_admin.credentials")
    credentials.Certificate = FakeCertificate  # type: ignore[attr-defined]

    def get_app() -> None:
        raise ValueError("app is not initialized")

    def initialize_app(credential: Any, options: dict[str, str]) -> str:
        initialized["credential"] = credential
        initialized["options"] = options
        return "initialized-firebase-app"

    firebase_admin.credentials = credentials  # type: ignore[attr-defined]
    firebase_admin.get_app = get_app  # type: ignore[attr-defined]
    firebase_admin.initialize_app = initialize_app  # type: ignore[attr-defined]
    monkeypatch.setitem(sys.modules, "firebase_admin", firebase_admin)
    monkeypatch.setitem(sys.modules, "firebase_admin.credentials", credentials)
    monkeypatch.setattr(Path, "is_file", lambda _path: True)
    monkeypatch.setattr(settings, "firebase_credentials_path", "settings-cert.json")
    monkeypatch.setattr(settings, "firebase_project_id", "")
    monkeypatch.setenv("GOOGLE_APPLICATION_CREDENTIALS", "environment-cert.json")
    monkeypatch.setattr(fcm_service, "_firebase_app", None)

    assert fcm_service._get_firebase_app() == "initialized-firebase-app"
    assert certificate_paths == ["environment-cert.json"]
    assert initialized["options"] == {"projectId": "certificate-project"}
