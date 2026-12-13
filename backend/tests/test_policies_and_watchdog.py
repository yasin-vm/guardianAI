import pytest


def _create_family(client, suffix: str) -> dict[str, dict[str, object]]:
    parent_response = client.post(
        "/auth/register",
        json={
            "name": f"Parent {suffix}",
            "email": f"parent_{suffix}@example.com",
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
            "email": f"child_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "CHILD",
        },
    )
    assert child_response.status_code == 201
    child = child_response.json()
    child_headers = {"Authorization": f"Bearer {child['access_token']}"}
    pairing_code = client.post(
        "/family/pairing-code",
        headers=parent_headers,
    ).json()["pairing_code"]
    paired = client.post(
        "/family/pair",
        json={"pairing_code": pairing_code, "device_name": f"Device {suffix}"},
        headers=child_headers,
    )
    assert paired.status_code == 201
    return {
        "parent": parent,
        "parent_headers": parent_headers,
        "child": child,
        "child_headers": child_headers,
        "device": paired.json(),
    }


def _policy_payload(
    package_name: str = "com.example.video",
    *,
    app_name: str = "Video",
    time_limit_mins: int | None = 45,
    is_blocked: bool = False,
) -> dict[str, object]:
    return {
        "package_name": package_name,
        "app_name": app_name,
        "time_limit_mins": time_limit_mins,
        "is_blocked": is_blocked,
    }


def test_parent_policy_crud_and_strict_schema(client):
    family = _create_family(client, "policycrud")
    child_id = family["child"]["user"]["id"]
    path = f"/policies/{child_id}"

    assert client.get(path, headers=family["parent_headers"]).json() == []
    created = client.put(
        path,
        json=_policy_payload(),
        headers=family["parent_headers"],
    )
    assert created.status_code == 200
    assert created.json()["package_name"] == "com.example.video"
    assert created.json()["time_limit_mins"] == 45

    updated = client.put(
        path,
        json=_policy_payload(
            app_name="Updated video",
            time_limit_mins=None,
            is_blocked=True,
        ),
        headers=family["parent_headers"],
    )
    assert updated.status_code == 200
    assert updated.json()["id"] == created.json()["id"]
    assert updated.json()["is_blocked"] is True
    listed = client.get(path, headers=family["parent_headers"])
    assert listed.status_code == 200
    assert len(listed.json()) == 1

    invalid = client.put(
        path,
        json={**_policy_payload(), "unexpected": True},
        headers=family["parent_headers"],
    )
    assert invalid.status_code == 422
    deleted = client.delete(
        f"{path}/com.example.video",
        headers=family["parent_headers"],
    )
    assert deleted.status_code == 204
    assert client.get(path, headers=family["parent_headers"]).json() == []
    assert client.delete(
        f"{path}/com.example.video",
        headers=family["parent_headers"],
    ).status_code == 404


def test_parent_cannot_manage_policies_outside_family_and_child_cannot_modify(client):
    family_a = _create_family(client, "policyfa")
    family_b = _create_family(client, "policyfb")
    child_b_id = family_b["child"]["user"]["id"]
    other_child_path = f"/policies/{child_b_id}"

    assert client.get(
        other_child_path,
        headers=family_a["parent_headers"],
    ).status_code == 404
    assert client.put(
        other_child_path,
        json=_policy_payload(),
        headers=family_a["parent_headers"],
    ).status_code == 404
    assert client.delete(
        f"{other_child_path}/com.example.video",
        headers=family_a["parent_headers"],
    ).status_code == 404

    child_path = f"/policies/{family_a['child']['user']['id']}"
    assert client.put(
        child_path,
        json=_policy_payload(),
        headers=family_a["child_headers"],
    ).status_code == 403
    assert client.delete(
        f"{child_path}/com.example.video",
        headers=family_a["child_headers"],
    ).status_code == 403


def test_child_policy_sync_and_watchdog_work_when_consent_is_revoked(client):
    family = _create_family(client, "revoked")
    child_id = family["child"]["user"]["id"]
    policy_path = f"/policies/{child_id}"
    assert client.put(
        policy_path,
        json=_policy_payload(is_blocked=True),
        headers=family["parent_headers"],
    ).status_code == 200
    assert client.get(
        "/consent",
        headers=family["child_headers"],
    ).json()[0]["status"] == "REVOKED"

    child_policies = client.get("/policies/my", headers=family["child_headers"])
    assert child_policies.status_code == 200
    assert child_policies.json()[0]["is_blocked"] is True

    watchdog = client.post(
        "/alerts/watchdog",
        json={
            "event_type": "USAGE_ACCESS_DISABLED",
            "details": "Usage access was revoked in system settings",
        },
        headers=family["child_headers"],
    )
    assert watchdog.status_code == 201
    assert watchdog.json()["alert_type"] == "USAGE_ACCESS_DISABLED"
    assert watchdog.json()["is_read"] is False


def test_parent_lists_and_acknowledges_family_alerts(client):
    family_a = _create_family(client, "alerta")
    family_b = _create_family(client, "alertb")
    created = client.post(
        "/alerts/watchdog",
        json={"event_type": "CLOCK_TAMPERED", "details": "Clock changed"},
        headers=family_a["child_headers"],
    )
    assert created.status_code == 201
    alert_id = created.json()["id"]

    alerts = client.get("/alerts", headers=family_a["parent_headers"])
    assert alerts.status_code == 200
    assert len(alerts.json()) == 1
    assert alerts.json()[0]["id"] == alert_id
    assert alerts.json()[0]["is_read"] is False

    acknowledged = client.post(
        f"/alerts/{alert_id}/read",
        headers=family_a["parent_headers"],
    )
    assert acknowledged.status_code == 200
    assert acknowledged.json()["is_read"] is True
    assert client.get("/alerts", headers=family_b["parent_headers"]).json() == []
    assert client.post(
        f"/alerts/{alert_id}/read",
        headers=family_b["parent_headers"],
    ).status_code == 404


@pytest.mark.parametrize(
    "event_type",
    ["USAGE_ACCESS_DISABLED", "ACCESSIBILITY_DISABLED", "CLOCK_TAMPERED", "HEARTBEAT_MISSED"],
)
def test_all_supported_watchdog_events_are_accepted(client, event_type):
    family = _create_family(client, f"event{event_type.lower()}")
    response = client.post(
        "/alerts/watchdog",
        json={"event_type": event_type, "details": "device status"},
        headers=family["child_headers"],
    )
    assert response.status_code == 201
    assert response.json()["alert_type"] == event_type
