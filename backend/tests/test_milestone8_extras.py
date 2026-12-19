from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any

import pytest
from alembic import command
from alembic.config import Config
from fastapi.testclient import TestClient
from sqlalchemy import create_engine, inspect
from sqlmodel import Session, select

from app.core.security import verify_password
from app.db.models import (
    Alert,
    ConsentStatus,
    Device,
    LocationHistory,
    SosEvent,
    User,
)


ALEMBIC_INI = Path(__file__).resolve().parents[1] / "alembic.ini"


def _config(db_url: str) -> Config:
    config = Config(str(ALEMBIC_INI))
    config.set_main_option("sqlalchemy.url", db_url)
    return config


def _family(client: TestClient, suffix: str) -> dict[str, Any]:
    parent = client.post(
        "/auth/register",
        json={
            "name": f"Parent {suffix}",
            "email": f"m8extra_parent_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "PARENT",
            "family_name": f"Extras {suffix}",
        },
    )
    child = client.post(
        "/auth/register",
        json={
            "name": f"Child {suffix}",
            "email": f"m8extra_child_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "CHILD",
        },
    )
    assert parent.status_code == 201
    assert child.status_code == 201
    parent_body = parent.json()
    child_body = child.json()
    parent_headers = {"Authorization": f"Bearer {parent_body['access_token']}"}
    child_headers = {"Authorization": f"Bearer {child_body['access_token']}"}
    code = client.post(
        "/family/pairing-code", headers=parent_headers
    ).json()["pairing_code"]
    paired = client.post(
        "/family/pair",
        json={"pairing_code": code, "device_name": "Extra device"},
        headers=child_headers,
    )
    assert paired.status_code == 201
    return {
        "parent_id": parent_body["user"]["id"],
        "child_id": child_body["user"]["id"],
        "device_id": paired.json()["device_id"],
        "parent_headers": parent_headers,
        "child_headers": child_headers,
    }


def _grant(client: TestClient, family: dict[str, Any], permission: str) -> None:
    response = client.put(
        f"/consent/{permission}",
        json={"status": "GRANTED"},
        headers=family["child_headers"],
    )
    assert response.status_code == 200


def test_migration_0010_upgrades_with_new_columns(tmp_path) -> None:
    db_url = f"sqlite:///{tmp_path / 'm8extras.db'}"
    command.upgrade(_config(db_url), "head")
    inspector = inspect(create_engine(db_url))

    geofence_columns = {c["name"]: c for c in inspector.get_columns("geofences")}
    history_columns = {c["name"]: c for c in inspector.get_columns("location_history")}
    assert geofence_columns["zone_type"]["nullable"] is False
    assert history_columns["is_mock"]["nullable"] is False


def test_location_history_consent_purge_and_24h_return(
    client: TestClient,
    session: Session,
) -> None:
    family = _family(client, "history")
    denied = client.get(
        f"/location/{family['child_id']}/history",
        headers=family["parent_headers"],
    )
    assert denied.status_code == 403

    _grant(client, family, "live_location")
    _grant(client, family, "location_history")
    expired = LocationHistory(
        device_id=family["device_id"],
        latitude=1.0,
        longitude=2.0,
        recorded_at=datetime.now(timezone.utc) - timedelta(hours=25),
        is_mock=False,
    )
    session.add(expired)
    session.commit()
    session.refresh(expired)

    response = client.post(
        "/location/update",
        json={
            "device_id": family["device_id"],
            "latitude": 10.0,
            "longitude": 20.0,
            "battery_level": 80,
            "is_mock": False,
        },
        headers=family["child_headers"],
    )
    assert response.status_code == 200
    session.expire_all()
    expired_rows = session.exec(
        select(LocationHistory).where(
            LocationHistory.latitude == 1.0,
            LocationHistory.longitude == 2.0,
        )
    ).all()
    assert expired_rows == []

    history = client.get(
        f"/location/{family['child_id']}/history",
        headers=family["parent_headers"],
    )
    assert history.status_code == 200
    entries = history.json()["entries"]
    assert len(entries) == 1
    assert entries[0]["is_mock"] is False

    revoke = client.put(
        "/consent/location_history",
        json={"status": "REVOKED"},
        headers=family["child_headers"],
    )
    assert revoke.status_code == 200
    assert client.get(
        f"/location/{family['child_id']}/history",
        headers=family["parent_headers"],
    ).status_code == 403


def test_restricted_zone_and_mock_gps_alerts(
    client: TestClient,
    session: Session,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    family = _family(client, "securityzones")
    notifications: list[tuple[str, str]] = []

    def capture(
        _session: Session,
        _family_id: int,
        *,
        title: str,
        body: str,
        data_type: str,
    ) -> None:
        notifications.append((data_type, title))

    monkeypatch.setattr("app.routers.location.send_family_notification", capture)
    created = client.post(
        f"/location/geofences/{family['child_id']}",
        json={
            "name": "Off limits",
            "latitude": 0,
            "longitude": 0,
            "radius_meters": 100,
            "notify_on_entry": True,
            "notify_on_exit": True,
            "zone_type": "RESTRICTED",
        },
        headers=family["parent_headers"],
    )
    assert created.status_code == 201
    assert created.json()["zone_type"] == "RESTRICTED"
    _grant(client, family, "live_location")

    outside = client.post(
        "/location/update",
        json={
            "device_id": family["device_id"],
            "latitude": 0,
            "longitude": 0.003,
            "battery_level": 75,
            "is_mock": True,
        },
        headers=family["child_headers"],
    )
    assert outside.status_code == 200
    assert outside.json()["mock_gps_detected"] is True

    inside = client.post(
        "/location/update",
        json={
            "device_id": family["device_id"],
            "latitude": 0,
            "longitude": 0,
            "battery_level": 75,
            "is_mock": True,
        },
        headers=family["child_headers"],
    )
    assert inside.status_code == 200
    repeat = client.post(
        "/location/update",
        json={
            "device_id": family["device_id"],
            "latitude": 0,
            "longitude": 0,
            "battery_level": 75,
            "is_mock": True,
        },
        headers=family["child_headers"],
    )
    assert repeat.status_code == 200

    alerts = session.exec(
        select(Alert).where(Alert.child_user_id == family["child_id"])
    ).all()
    assert any(alert.alert_type == "RESTRICTED_ZONE_ENTRY" for alert in alerts)
    mock_alerts = [alert for alert in alerts if alert.alert_type == "MOCK_GPS_DETECTED"]
    assert len(mock_alerts) == 1
    assert ("RESTRICTED_ZONE_ENTRY", "Restricted zone alert") in notifications
    assert notifications.count(("MOCK_GPS_DETECTED", "Mock GPS detected")) == 1


def test_sos_pin_setup_verify_lockout_and_unlocked_sos(
    client: TestClient,
    session: Session,
) -> None:
    family = _family(client, "pin")

    status = client.get(
        "/location/sos/pin/status",
        headers=family["child_headers"],
    )
    assert status.status_code == 200
    assert status.json()["has_pin"] is False

    set_pin = client.put(
        "/location/sos/pin",
        json={"pin": "482913"},
        headers=family["parent_headers"],
    )
    assert set_pin.status_code == 200
    assert set_pin.json()["has_pin"] is True

    parent = session.get(User, family["parent_id"])
    assert parent is not None
    assert parent.emergency_pin_hash
    assert "482913" not in parent.emergency_pin_hash
    assert verify_password("482913", parent.emergency_pin_hash)

    created = client.post(
        "/location/sos",
        json={"note": "Emergency note"},
        headers=family["child_headers"],
    )
    assert created.status_code == 201
    sos_id = created.json()["id"]

    valid_created = client.post(
        "/location/sos",
        json={"note": "Resolve with PIN"},
        headers=family["child_headers"],
    )
    assert valid_created.status_code == 201
    valid_resolved = client.post(
        f"/location/sos/{valid_created.json()['id']}/resolve",
        json={"pin": "482913"},
        headers=family["parent_headers"],
    )
    assert valid_resolved.status_code == 200
    assert valid_resolved.json()["resolved"] is True

    wrong = client.post(
        f"/location/sos/{sos_id}/resolve",
        json={"pin": "1111"},
        headers=family["parent_headers"],
    )
    assert wrong.status_code == 403

    for _attempt in range(4):
        response = client.post(
            f"/location/sos/{sos_id}/resolve",
            json={"pin": "1111"},
            headers=family["parent_headers"],
        )
        assert response.status_code in {403, 429}

    locked = client.post(
        f"/location/sos/{sos_id}/resolve",
        json={"pin": "482913"},
        headers=family["parent_headers"],
    )
    assert locked.status_code == 429

    assert client.post(
        f"/location/sos/{sos_id}/resolve",
        json={"pin": "482913"},
        headers=family["child_headers"],
    ).status_code == 403


def test_sos_pin_wrong_attempt_unlock_and_cross_family_isolation(
    client: TestClient,
) -> None:
    family = _family(client, "pinisolation")
    other = _family(client, "pinother")
    assert client.put(
        "/location/sos/pin",
        json={"pin": "12"},
        headers=family["parent_headers"],
    ).status_code == 422
    assert client.put(
        "/location/sos/pin",
        json={"pin": "1234"},
        headers=family["parent_headers"],
    ).status_code == 200
    assert client.put(
        "/location/sos/pin",
        json={"pin": "5678"},
        headers=other["parent_headers"],
    ).status_code == 200

    created = client.post(
        "/location/sos",
        json={},
        headers=family["child_headers"],
    )
    assert created.status_code == 201
    sos_id = created.json()["id"]
    for _attempt in range(4):
        wrong = client.post(
            f"/location/sos/{sos_id}/resolve",
            json={"pin": "9999"},
            headers=family["parent_headers"],
        )
        assert wrong.status_code == 403
    fifth = client.post(
        f"/location/sos/{sos_id}/resolve",
        json={"pin": "9999"},
        headers=family["parent_headers"],
    )
    assert fifth.status_code == 429

    status = client.get(
        "/location/sos/pin/status",
        headers=family["child_headers"],
    )
    assert status.status_code == 200
    assert status.json()["locked_until"] is not None
    assert client.post(
        f"/location/sos/{sos_id}/resolve",
        headers=other["parent_headers"],
    ).status_code == 404
