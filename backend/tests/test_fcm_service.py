import sys
import logging
from pathlib import Path
from types import ModuleType
from typing import Any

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
