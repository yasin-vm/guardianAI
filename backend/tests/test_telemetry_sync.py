from datetime import datetime, timezone
from typing import Any, TypedDict

import pytest
from fastapi.testclient import TestClient
from sqlmodel import Session, select

from app.db.models import ConsentStatus, Device, PermissionType, UsageLog


class PairedFamily(TypedDict):
    child: dict[str, Any]
    child_headers: dict[str, str]
    parent_headers: dict[str, str]
    device_id: int


def _register_user(
    client: TestClient,
    *,
    name: str,
    email: str,
    role: str,
    family_name: str | None = None,
) -> tuple[dict[str, Any], dict[str, str]]:
    payload = {
        "name": name,
        "email": email,
        "password": "StrongPassword123",
        "role": role,
    }
    if family_name is not None:
        payload["family_name"] = family_name
    response = client.post("/auth/register", json=payload)
    assert response.status_code == 201, response.text
    body = response.json()
    return body["user"], {"Authorization": f"Bearer {body['access_token']}"}


def _paired_family(client: TestClient, suffix: str) -> PairedFamily:
    parent, parent_headers = _register_user(
        client,
        name=f"Parent {suffix}",
        email=f"parent_{suffix}@example.com",
        role="PARENT",
        family_name=f"Family {suffix}",
    )
    child, child_headers = _register_user(
        client,
        name=f"Child {suffix}",
        email=f"child_{suffix}@example.com",
        role="CHILD",
    )
    code = client.post("/family/pairing-code", headers=parent_headers).json()[
        "pairing_code"
    ]
    paired = client.post(
        "/family/pair",
        json={"pairing_code": code, "device_name": f"Device {suffix}"},
        headers=child_headers,
    )
    assert paired.status_code == 201
    return {
        "child": child,
        "child_headers": child_headers,
        "parent_headers": parent_headers,
        "device_id": paired.json()["device_id"],
    }


def _grant_consent(
    client: TestClient,
    family: PairedFamily,
    permission: str,
) -> None:
    response = client.put(
        f"/consent/{permission}",
        json={"status": ConsentStatus.GRANTED.value},
        headers=family["child_headers"],
    )
    assert response.status_code == 200


def _usage_payload(device_id: int) -> dict[str, Any]:
    return {
        "device_id": device_id,
        "entries": [
            {
                "app_name": "Study App",
                "package_name": "com.example.study",
                "category": "education",
                "duration_mins": 25,
                "recorded_at": datetime.now(timezone.utc).isoformat(),
            }
        ],
    }


def _location_payload(device_id: int) -> dict[str, Any]:
    return {
        "device_id": device_id,
        "latitude": 12.9716,
        "longitude": 77.5946,
        "battery_level": 82,
    }


def test_child_usage_sync_accepts_batched_entries_when_consented(
    client: TestClient,
    session: Session,
) -> None:
    family = _paired_family(client, "usage")
    _grant_consent(client, family, PermissionType.usage_summary.value)

    response = client.post(
        "/usage/sync",
        json=_usage_payload(family["device_id"]),
        headers=family["child_headers"],
    )

    assert response.status_code == 201, response.text
    assert response.json() == {"device_id": family["device_id"], "accepted_count": 1}
    entries = session.exec(select(UsageLog)).all()
    assert len(entries) == 1
    assert entries[0].device_id == family["device_id"]
    assert entries[0].duration_mins == 25


def test_parent_cannot_upload_child_telemetry(client: TestClient) -> None:
    family = _paired_family(client, "parent")
    _grant_consent(client, family, PermissionType.usage_summary.value)
    _grant_consent(client, family, PermissionType.live_location.value)

    usage = client.post(
        "/usage/sync",
        json=_usage_payload(family["device_id"]),
        headers=family["parent_headers"],
    )
    location = client.post(
        "/location/update",
        json=_location_payload(family["device_id"]),
        headers=family["parent_headers"],
    )

    assert usage.status_code == 403
    assert location.status_code == 403


def test_telemetry_sync_rejects_another_familys_device(client: TestClient) -> None:
    first = _paired_family(client, "first")
    second = _paired_family(client, "second")
    _grant_consent(client, first, PermissionType.usage_summary.value)
    _grant_consent(client, first, PermissionType.live_location.value)

    usage = client.post(
        "/usage/sync",
        json=_usage_payload(second["device_id"]),
        headers=first["child_headers"],
    )
    location = client.post(
        "/location/update",
        json=_location_payload(second["device_id"]),
        headers=first["child_headers"],
    )

    assert usage.status_code == 404, usage.text
    assert location.status_code == 404


def test_revoked_consent_blocks_usage_and_location_updates(
    client: TestClient,
    session: Session,
) -> None:
    family = _paired_family(client, "revoked")

    usage = client.post(
        "/usage/sync",
        json=_usage_payload(family["device_id"]),
        headers=family["child_headers"],
    )
    location = client.post(
        "/location/update",
        json=_location_payload(family["device_id"]),
        headers=family["child_headers"],
    )

    assert usage.status_code == 403, usage.text
    assert location.status_code == 403
    assert session.exec(select(UsageLog)).all() == []
    device = session.get(Device, family["device_id"])
    assert device is not None
    assert device.latest_lat is None
    assert device.latest_lng is None


def test_child_location_update_requires_consent_and_updates_owned_device(
    client: TestClient,
    session: Session,
) -> None:
    family = _paired_family(client, "location")
    _grant_consent(client, family, PermissionType.live_location.value)

    response = client.post(
        "/location/update",
        json=_location_payload(family["device_id"]),
        headers=family["child_headers"],
    )

    assert response.status_code == 200
    body = response.json()
    assert body["device_id"] == family["device_id"]
    assert body["latest_lat"] == pytest.approx(12.9716)
    assert body["latest_lng"] == pytest.approx(77.5946)
    assert body["battery_level"] == 82
    device = session.get(Device, family["device_id"])
    assert device is not None
    assert device.last_seen_at is not None


def test_telemetry_requests_reject_extra_fields_and_invalid_values(
    client: TestClient,
) -> None:
    family = _paired_family(client, "validation")
    _grant_consent(client, family, PermissionType.usage_summary.value)
    _grant_consent(client, family, PermissionType.live_location.value)
    usage_payload = _usage_payload(family["device_id"])
    usage_payload["entries"][0]["unexpected"] = True
    invalid_location = _location_payload(family["device_id"])
    invalid_location["latitude"] = 91

    usage = client.post(
        "/usage/sync",
        json=usage_payload,
        headers=family["child_headers"],
    )
    location = client.post(
        "/location/update",
        json=invalid_location,
        headers=family["child_headers"],
    )

    assert usage.status_code == 422
    assert location.status_code == 422
