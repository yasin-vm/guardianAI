from datetime import datetime, timedelta, timezone
from typing import Any

from fastapi.testclient import TestClient
import pytest
from sqlmodel import Session, select

from app.db.models import (
    AuditLog,
    AuditResult,
    ConsentHistory,
    ConsentStatus,
    Device,
    TimeExtensionRequest,
    User,
)


def _family(client: TestClient, suffix: str) -> dict[str, Any]:
    parent_response = client.post(
        "/auth/register",
        json={
            "name": f"Parent {suffix}",
            "email": f"m5parent_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "PARENT",
            "family_name": f"Family {suffix}",
        },
    )
    assert parent_response.status_code == 201
    parent = parent_response.json()
    parent_headers = {"Authorization": f"Bearer {parent['access_token']}"}

    child_response = client.post(
        "/auth/register",
        json={
            "name": f"Child {suffix}",
            "email": f"m5child_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "CHILD",
        },
    )
    assert child_response.status_code == 201
    child = child_response.json()
    child_headers = {"Authorization": f"Bearer {child['access_token']}"}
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
        "parent": parent,
        "parent_headers": parent_headers,
        "child": child,
        "child_headers": child_headers,
        "device_id": paired.json()["device_id"],
    }


def _grant_usage(client: TestClient, family: dict[str, Any]) -> None:
    response = client.put(
        "/consent/usage_summary",
        json={"status": "GRANTED"},
        headers=family["child_headers"],
    )
    assert response.status_code == 200


def test_active_app_sync_empty_batch_read_and_revocation_clear(
    client: TestClient, session: Session
) -> None:
    family = _family(client, "active")
    child_id = family["child"]["user"]["id"]
    device_id = family["device_id"]
    assert client.get(
        f"/usage/{child_id}", headers=family["parent_headers"]
    ).status_code == 403

    _grant_usage(client, family)
    active_since = datetime.now(timezone.utc).isoformat()
    synced = client.post(
        "/usage/sync",
        json={
            "device_id": device_id,
            "entries": [],
            "active_package": "com.example.study",
            "active_app_name": "Study",
            "active_since": active_since,
        },
        headers=family["child_headers"],
    )
    assert synced.status_code == 201, synced.text
    assert synced.json() == {"device_id": device_id, "accepted_count": 0}
    device = session.get(Device, device_id)
    assert device is not None
    assert device.active_package == "com.example.study"

    usage = client.get(
        f"/usage/{child_id}", headers=family["parent_headers"]
    )
    assert usage.status_code == 200
    active_app = usage.json()["active_app"]
    assert active_app["package_name"] == "com.example.study"
    assert active_app["app_name"] == "Study"
    assert datetime.fromisoformat(
        active_app["started_at"].replace("Z", "+00:00")
    ) == datetime.fromisoformat(active_since)

    revoked = client.put(
        "/consent/usage_summary",
        json={"status": "REVOKED"},
        headers=family["child_headers"],
    )
    assert revoked.status_code == 200
    session.refresh(device)
    assert device.active_package is None
    assert device.active_app_name is None
    assert device.active_since is None
    assert client.get(
        f"/usage/{child_id}", headers=family["parent_headers"]
    ).status_code == 403
    histories = session.exec(
        select(ConsentHistory).where(
            ConsentHistory.child_user_id == child_id,
        )
    ).all()
    assert [(row.old_status, row.new_status) for row in histories] == [
        (ConsentStatus.REVOKED, ConsentStatus.GRANTED),
        (ConsentStatus.GRANTED, ConsentStatus.REVOKED),
    ]


def test_empty_usage_batch_does_not_clear_active_status(
    client: TestClient, session: Session
) -> None:
    family = _family(client, "empty")
    _grant_usage(client, family)
    device_id = family["device_id"]
    headers = family["child_headers"]
    first = client.post(
        "/usage/sync",
        json={
            "device_id": device_id,
            "entries": [],
            "active_package": "com.example.reader",
            "active_app_name": "Reader",
            "active_since": datetime.now(timezone.utc).isoformat(),
        },
        headers=headers,
    )
    assert first.status_code == 201
    unchanged = client.post(
        "/usage/sync",
        json={"device_id": device_id, "entries": []},
        headers=headers,
    )
    assert unchanged.status_code == 201
    assert unchanged.json()["accepted_count"] == 0
    device = session.get(Device, device_id)
    assert device is not None
    assert device.active_package == "com.example.reader"


def test_schedule_lock_age_and_policy_bundle(client: TestClient) -> None:
    family = _family(client, "policies")
    other_family = _family(client, "policiesother")
    child_id = family["child"]["user"]["id"]
    parent_headers = family["parent_headers"]
    child_headers = family["child_headers"]

    created = client.post(
        f"/policies/schedules/{child_id}",
        json={
            "schedule_type": "BEDTIME",
            "days_of_week": [0, 1, 2, 3, 4],
            "start_time": "21:30:00",
            "end_time": "07:00:00",
            "enabled": True,
            "allowed_packages": ["com.android.dialer"],
        },
        headers=parent_headers,
    )
    assert created.status_code == 201, created.text
    schedule_id = created.json()["id"]
    assert created.json()["allowed_packages"] == ["com.android.dialer"]
    assert created.json()["days_of_week"] == [0, 1, 2, 3, 4]
    assert created.json()["enabled"] is True
    assert client.get(
        f"/policies/schedules/{child_id}", headers=other_family["parent_headers"]
    ).status_code == 404
    assert client.post(
        f"/policies/schedules/{child_id}",
        json={
            "schedule_type": "SCHOOL",
            "days_of_week": [1],
            "start_time": "08:00:00",
            "end_time": "15:00:00",
        },
        headers=other_family["parent_headers"],
    ).status_code == 404
    assert client.get(
        f"/policies/schedules/{child_id}", headers=child_headers
    ).status_code == 403
    member = client.get("/family", headers=parent_headers).json()["members"]
    assert next(item for item in member if item["id"] == child_id)["age_group"] == (
        "PRETEEN_11_14"
    )
    assert client.get(
        f"/policies/schedules/{child_id}", headers=parent_headers
    ).json()[0]["id"] == schedule_id

    invalid = client.post(
        f"/policies/schedules/{child_id}",
        json={
            "schedule_type": "CUSTOM",
            "days_of_week": [0, 0],
            "start_time": "21:30:00",
            "end_time": "21:30:00",
        },
        headers=parent_headers,
    )
    assert invalid.status_code == 422

    locked = client.post(
        f"/policies/instant-lock/{child_id}",
        json={"instant_locked": True},
        headers=parent_headers,
    )
    assert locked.status_code == 200
    assert locked.json()["instant_locked"] is True
    member_after_lock = client.get("/family", headers=parent_headers).json()["members"]
    assert next(item for item in member_after_lock if item["id"] == child_id)["instant_locked"] is True
    assert client.post(
        f"/policies/instant-lock/{child_id}",
        json={"instant_locked": False},
        headers=other_family["parent_headers"],
    ).status_code == 404
    assert client.post(
        f"/policies/instant-lock/{child_id}",
        json={"instant_locked": False},
        headers=child_headers,
    ).status_code == 403
    aged = client.patch(
        f"/family/child/{child_id}/age-group",
        json={"age_group": "TEEN_15_17"},
        headers=parent_headers,
    )
    assert aged.status_code == 200
    assert aged.json()["age_group"] == "TEEN_15_17"
    assert client.patch(
        f"/family/child/{child_id}/age-group",
        json={"age_group": "KIDS_6_10"},
        headers=other_family["parent_headers"],
    ).status_code == 404
    assert client.patch(
        f"/family/child/{child_id}/age-group",
        json={"age_group": "KIDS_6_10"},
        headers=child_headers,
    ).status_code == 403

    bundle = client.get("/policies/my", headers=child_headers)
    assert bundle.status_code == 200
    assert bundle.json()["instant_locked"] is True
    assert bundle.json()["age_group"] == "TEEN_15_17"
    assert bundle.json()["schedules"][0]["schedule_type"] == "BEDTIME"
    assert bundle.json()["schedules"][0]["days_of_week"] == [0, 1, 2, 3, 4]
    assert bundle.json()["schedules"][0]["enabled"] is True
    assert "rules" in bundle.json() and "smart_exceptions" in bundle.json()

    assert client.put(
        f"/policies/schedules/{child_id}/{schedule_id}",
        json={
            "schedule_type": "SCHOOL",
            "days_of_week": [1, 2],
            "start_time": "08:00:00",
            "end_time": "15:00:00",
            "enabled": False,
            "allowed_packages": [],
        },
        headers=parent_headers,
    ).json()["schedule_type"] == "SCHOOL"
    toggled = client.post(
        f"/policies/schedules/{child_id}/{schedule_id}/toggle",
        json={"enabled": True},
        headers=parent_headers,
    )
    assert toggled.status_code == 200
    assert toggled.json()["enabled"] is True
    assert toggled.json()["schedule_type"] == "SCHOOL"
    assert client.delete(
        f"/policies/schedules/{child_id}/{schedule_id}", headers=parent_headers
    ).status_code == 204
    assert client.get(
        f"/policies/schedules/{child_id}", headers=parent_headers
    ).json() == []


def test_extra_time_request_approval_expiry_and_family_scoping(
    client: TestClient, session: Session
) -> None:
    family = _family(client, "requests")
    other_family = _family(client, "requestother")
    child_id = family["child"]["user"]["id"]
    request = client.post(
        "/requests/extra-time",
        json={
            "app_name": "Example Game",
            "package_name": "com.example.game",
            "requested_mins": 15,
            "reason": "Finish this level",
        },
        headers=family["child_headers"],
    )
    assert request.status_code == 201, request.text
    assert request.json()["status"] == "PENDING"
    assert request.json()["app_name"] == "Example Game"
    assert request.json()["requested_mins"] == 15
    persisted_request = session.get(TimeExtensionRequest, request.json()["id"])
    assert persisted_request is not None
    assert persisted_request.app_name == "Example Game"
    assert persisted_request.requested_mins == 15
    assert client.post(
        "/requests/extra-time",
        json={
            "app_name": "Example Game",
            "package_name": "com.example.game",
            "requested_mins": 20,
        },
        headers=family["child_headers"],
    ).status_code == 422
    assert client.get(
        f"/requests/{child_id}", headers=family["child_headers"]
    ).status_code == 403
    request_id = request.json()["id"]
    listed = client.get(
        f"/requests/{child_id}", headers=family["parent_headers"]
    )
    assert listed.status_code == 200
    assert listed.json()[0]["reason"] == "Finish this level"

    denied_list = client.get(
        f"/requests/{child_id}", headers=other_family["parent_headers"]
    )
    assert denied_list.status_code == 404
    assert client.post(
        f"/requests/{request_id}/resolve",
        json={"status": "DENIED"},
        headers=other_family["parent_headers"],
    ).status_code == 404
    assert client.post(
        f"/requests/{request_id}/resolve",
        json={"granted_mins": 0},
        headers=family["parent_headers"],
    ).status_code == 422
    assert client.post(
        f"/requests/{request_id}/resolve",
        json={"granted_mins": 1441},
        headers=family["parent_headers"],
    ).status_code == 422
    resolved = client.post(
        f"/requests/{request_id}/resolve",
        json={"granted_mins": 45},
        headers=family["parent_headers"],
    )
    assert resolved.status_code == 200
    expires_at = datetime.fromisoformat(
        resolved.json()["expires_at"].replace("Z", "+00:00")
    )
    assert datetime.now(timezone.utc) < expires_at <= datetime.now(
        timezone.utc
    ) + timedelta(minutes=46)
    assert resolved.json()["granted_mins"] == 45
    bundle = client.get("/policies/my", headers=family["child_headers"])
    assert bundle.json()["smart_exceptions"][0] == {
        "id": request_id,
        "package_name": "com.example.game",
        "granted_mins": 45,
        "expires_at": resolved.json()["expires_at"],
    }
    assert client.post(
        f"/requests/{request_id}/resolve",
        json={"status": "DENIED"},
        headers=family["parent_headers"],
    ).status_code == 409
    assert client.get(
        f"/requests/{child_id}", headers=other_family["parent_headers"]
    ).status_code == 404
    session.expire_all()
    assert session.exec(
        select(TimeExtensionRequest).where(
            TimeExtensionRequest.child_user_id == child_id,
        )
    ).first().expires_at is not None
    audit = session.exec(
        select(AuditLog).where(AuditLog.resource == "time_extension_requests")
    ).all()
    assert AuditResult.ALLOWED in {row.result for row in audit}
    assert AuditResult.DENIED in {row.result for row in audit}


def test_fcm_token_registration_is_role_and_device_scoped(
    client: TestClient, session: Session
) -> None:
    family = _family(client, "fcm")
    parent_set = client.post(
        "/devices/fcm-token",
        json={"fcm_token": "parent-test-token"},
        headers=family["parent_headers"],
    )
    assert parent_set.status_code == 200
    child_set = client.post(
        "/devices/fcm-token",
        json={
            "device_id": family["device_id"],
            "fcm_token": "child-test-token",
        },
        headers=family["child_headers"],
    )
    assert child_set.status_code == 200
    assert client.post(
        "/devices/fcm-token",
        json={"fcm_token": "missing-device-token"},
        headers=family["child_headers"],
    ).status_code == 422
    device = session.get(Device, family["device_id"])
    parent = session.get(User, family["parent"]["user"]["id"])
    assert device is not None and device.fcm_token == "child-test-token"
    assert parent is not None and parent.fcm_token == "parent-test-token"


def test_policy_mutations_send_sync_and_request_notifications(
    client: TestClient, monkeypatch: pytest.MonkeyPatch
) -> None:
    from app.services import fcm_service

    sent: list[dict[str, Any]] = []

    def capture_fcm(token: str | None, **message: Any) -> None:
        sent.append({"token": token, **message})

    monkeypatch.setattr(fcm_service, "send_fcm", capture_fcm)
    family = _family(client, "pushdispatch")
    child_id = family["child"]["user"]["id"]
    parent_headers = family["parent_headers"]
    child_headers = family["child_headers"]
    device_id = family["device_id"]
    assert client.post(
        "/devices/fcm-token",
        json={"fcm_token": "parent-token"},
        headers=parent_headers,
    ).status_code == 200
    assert client.post(
        "/devices/fcm-token",
        json={"device_id": device_id, "fcm_token": "child-token"},
        headers=child_headers,
    ).status_code == 200

    def assert_sync_dispatch(expected_count: int) -> None:
        sync_messages = [
            message for message in sent
            if message["data"] == {"type": "SYNC_POLICIES"}
        ]
        assert len(sync_messages) == expected_count
        assert sync_messages[-1]["token"] == "child-token"

    policy_path = f"/policies/{child_id}"
    policy_payload = {
        "app_name": "Game",
        "package_name": "com.example.game",
        "time_limit_mins": 30,
        "is_blocked": True,
    }
    created_policy = client.put(
        policy_path, json=policy_payload, headers=parent_headers
    )
    assert created_policy.status_code == 200
    assert_sync_dispatch(1)
    assert client.delete(
        f"{policy_path}/com.example.game", headers=parent_headers
    ).status_code == 204
    assert_sync_dispatch(2)

    schedule = client.post(
        f"/policies/schedules/{child_id}",
        json={
            "schedule_type": "BEDTIME",
            "days_of_week": [0, 1, 2, 3, 4],
            "start_time": "21:00:00",
            "end_time": "07:00:00",
            "enabled": True,
            "allowed_packages": [],
        },
        headers=parent_headers,
    )
    assert schedule.status_code == 201
    schedule_id = schedule.json()["id"]
    assert_sync_dispatch(3)
    toggled = client.post(
        f"/policies/schedules/{child_id}/{schedule_id}/toggle",
        json={"enabled": False},
        headers=parent_headers,
    )
    assert toggled.status_code == 200
    assert_sync_dispatch(4)
    assert client.delete(
        f"/policies/schedules/{child_id}/{schedule_id}",
        headers=parent_headers,
    ).status_code == 204
    assert_sync_dispatch(5)

    locked = client.post(
        f"/policies/instant-lock/{child_id}",
        json={"instant_locked": True},
        headers=parent_headers,
    )
    assert locked.status_code == 200
    assert_sync_dispatch(6)

    requested = client.post(
        "/requests/extra-time",
        json={
            "app_name": "Game",
            "package_name": "com.example.game",
            "requested_mins": 15,
        },
        headers=child_headers,
    )
    assert requested.status_code == 201
    assert sent[-1]["token"] == "parent-token"
    assert sent[-1]["data"] == {"type": "TIME_EXTENSION_REQUEST"}
    request_id = requested.json()["id"]
    approved = client.post(
        f"/requests/{request_id}/resolve",
        json={"granted_mins": 15},
        headers=parent_headers,
    )
    assert approved.status_code == 200
    assert_sync_dispatch(7)
    assert sent[-1]["token"] == "child-token"
    assert sent[-1]["data"] == {"type": "TIME_EXTENSION_APPROVED"}
