from typing import Any

from fastapi.testclient import TestClient


def _create_family(client: TestClient, suffix: str) -> dict[str, Any]:
    parent_res = client.post(
        "/auth/register",
        json={
            "name": f"Lock Parent {suffix}",
            "email": f"lock_parent_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "PARENT",
            "family_name": f"Lock Family {suffix}",
        },
    )
    child_res = client.post(
        "/auth/register",
        json={
            "name": f"Lock Child {suffix}",
            "email": f"lock_child_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "CHILD",
        },
    )
    assert parent_res.status_code == 201
    assert child_res.status_code == 201
    parent_headers = {"Authorization": f"Bearer {parent_res.json()['access_token']}"}
    child_headers = {"Authorization": f"Bearer {child_res.json()['access_token']}"}
    pairing_code = client.post(
        "/family/pairing-code", headers=parent_headers
    ).json()["pairing_code"]
    paired = client.post(
        "/family/pair",
        json={"pairing_code": pairing_code, "device_name": "Lock test phone"},
        headers=child_headers,
    )
    assert paired.status_code == 201
    return {
        "parent_headers": parent_headers,
        "child_headers": child_headers,
        "child_id": child_res.json()["user"]["id"],
    }


def test_setup_lock_toggle_guards_and_audit(client: TestClient):
    fam_a = _create_family(client, "a")
    fam_b = _create_family(client, "b")
    child_a = fam_a["child_id"]

    # Default is False for both child and parent
    my_default = client.get("/setup-lock/my", headers=fam_a["child_headers"])
    assert my_default.status_code == 200
    assert my_default.json()["setup_lock_enabled"] is False

    parent_default = client.get(
        f"/setup-lock/{child_a}", headers=fam_a["parent_headers"]
    )
    assert parent_default.status_code == 200
    assert parent_default.json()["setup_lock_enabled"] is False

    # Enable setup lock
    enabled = client.put(
        f"/setup-lock/{child_a}",
        json={"setup_lock_enabled": True},
        headers=fam_a["parent_headers"],
    )
    assert enabled.status_code == 200
    assert enabled.json()["setup_lock_enabled"] is True
    assert client.get("/setup-lock/my", headers=fam_a["child_headers"]).json()[
        "setup_lock_enabled"
    ] is True

    # Disable setup lock
    disabled = client.put(
        f"/setup-lock/{child_a}",
        json={"setup_lock_enabled": False},
        headers=fam_a["parent_headers"],
    )
    assert disabled.status_code == 200
    assert disabled.json()["setup_lock_enabled"] is False

    # Audit events written
    actions = {
        entry["action"]
        for entry in client.get(
            "/consent/audit-log", headers=fam_a["child_headers"]
        ).json()
    }
    assert "SETUP_LOCK_ENABLED" in actions
    assert "SETUP_LOCK_DISABLED" in actions

    # Cross-family parent gets 404
    assert (
        client.get(
            f"/setup-lock/{child_a}", headers=fam_b["parent_headers"]
        ).status_code
        == 404
    )
    assert (
        client.put(
            f"/setup-lock/{child_a}",
            json={"setup_lock_enabled": True},
            headers=fam_b["parent_headers"],
        ).status_code
        == 404
    )

    # Role guards
    assert (
        client.get("/setup-lock/my", headers=fam_a["parent_headers"]).status_code
        == 403
    )
    assert (
        client.put(
            f"/setup-lock/{child_a}",
            json={"setup_lock_enabled": True},
            headers=fam_a["child_headers"],
        ).status_code
        == 403
    )


def test_tamper_alert_validation_and_deduplication(client: TestClient):
    fam = _create_family(client, "tamper")

    # Parent cannot call child tamper-alert endpoint
    assert (
        client.post(
            "/setup-lock/tamper-alert",
            json={"missing_permissions": ["Usage Access"]},
            headers=fam["parent_headers"],
        ).status_code
        == 403
    )

    # Empty list rejected with 422
    assert (
        client.post(
            "/setup-lock/tamper-alert",
            json={"missing_permissions": []},
            headers=fam["child_headers"],
        ).status_code
        == 422
    )

    # First alert created
    first = client.post(
        "/setup-lock/tamper-alert",
        json={"missing_permissions": ["Usage Access", "Location"]},
        headers=fam["child_headers"],
    )
    assert first.status_code == 201
    assert first.json()["created"] is True
    assert first.json()["deduplicated"] is False
    alert_id = first.json()["alert_id"]
    assert alert_id is not None

    # Second alert within 10 minutes deduplicated
    second = client.post(
        "/setup-lock/tamper-alert",
        json={"missing_permissions": ["Usage Access"]},
        headers=fam["child_headers"],
    )
    assert second.status_code == 201
    assert second.json()["created"] is False
    assert second.json()["deduplicated"] is True
    assert second.json()["alert_id"] == alert_id


def test_watchdog_disabled_permission_sends_parent_push(
    client: TestClient,
    monkeypatch,
) -> None:
    family = _create_family(client, "watchdogpush")
    sent: list[tuple[int, dict[str, Any]]] = []

    def capture(_session, family_id: int, **kwargs: Any) -> None:
        sent.append((family_id, kwargs))

    monkeypatch.setattr("app.routers.alerts.send_family_notification", capture)
    response = client.post(
        "/alerts/watchdog",
        json={
            "event_type": "ACCESSIBILITY_DISABLED",
            "details": "Accessibility service is disabled.",
        },
        headers=family["child_headers"],
    )

    assert response.status_code == 201
    assert response.json()["alert_type"] == "ACCESSIBILITY_DISABLED"
    assert len(sent) == 1
    assert sent[0][0] > 0
    assert sent[0][1] == {
        "title": "Safety Permission Off",
        "body": "Accessibility Disabled: Accessibility service is disabled.",
        "data_type": "PERMISSION_TAMPER",
    }


def test_parent_reads_child_consents_and_cross_family_404(client: TestClient):
    fam_a = _create_family(client, "cons_a")
    fam_b = _create_family(client, "cons_b")
    child_a = fam_a["child_id"]

    # Default returns all 6 consent rows, all REVOKED
    res = client.get(
        f"/consent/children/{child_a}", headers=fam_a["parent_headers"]
    )
    assert res.status_code == 200
    rows = res.json()
    assert len(rows) == 6
    assert all(row["status"] == "REVOKED" for row in rows)

    # Child grants one -> parent sees the updated status
    client.put(
        "/consent/usage_summary",
        json={"status": "GRANTED"},
        headers=fam_a["child_headers"],
    )
    updated = {
        row["permission_type"]: row["status"]
        for row in client.get(
            f"/consent/children/{child_a}", headers=fam_a["parent_headers"]
        ).json()
    }
    assert updated["usage_summary"] == "GRANTED"
    assert updated["live_location"] == "REVOKED"

    # Cross-family parent gets 404; child gets 403
    assert (
        client.get(
            f"/consent/children/{child_a}", headers=fam_b["parent_headers"]
        ).status_code
        == 404
    )
    assert (
        client.get(
            f"/consent/children/{child_a}", headers=fam_a["child_headers"]
        ).status_code
        == 403
    )
