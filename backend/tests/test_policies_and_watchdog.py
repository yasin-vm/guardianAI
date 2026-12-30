import pytest

from app.db.models import (
    Alert,
    AlertSeverity,
    FlaggedNotificationAlert,
    NotificationSeverity,
    User,
)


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


def test_clear_all_child_rules_removes_policies_schedules_and_instant_lock(client):
    family = _create_family(client, "clearallrules")
    child_id = family["child"]["user"]["id"]
    path = f"/policies/{child_id}/all"
    parent_headers = family["parent_headers"]
    child_headers = family["child_headers"]

    assert client.put(
        f"/policies/{child_id}",
        json=_policy_payload(is_blocked=True),
        headers=parent_headers,
    ).status_code == 200
    assert client.post(
        f"/policies/schedules/{child_id}",
        json={
            "schedule_type": "BEDTIME",
            "days_of_week": [0, 1, 2, 3, 4, 5, 6],
            "start_time": "21:00",
            "end_time": "07:00",
        },
        headers=parent_headers,
    ).status_code == 201
    assert client.post(
        f"/policies/instant-lock/{child_id}",
        json={"instant_locked": True},
        headers=parent_headers,
    ).json()["instant_locked"] is True

    assert client.delete(path, headers=child_headers).status_code == 403
    other_family = _create_family(client, "clearallother")
    assert client.delete(path, headers=other_family["parent_headers"]).status_code == 404

    cleared = client.delete(path, headers=parent_headers)
    assert cleared.status_code == 204
    assert client.get(f"/policies/{child_id}", headers=parent_headers).json() == []
    assert client.get(
        f"/policies/schedules/{child_id}", headers=parent_headers
    ).json() == []
    bundle = client.get("/policies/my", headers=child_headers).json()
    assert bundle["instant_locked"] is False
    assert bundle["rules"] == []
    assert bundle["schedules"] == []


@pytest.mark.parametrize(
    ("package_name", "app_name"),
    [
        ("com.android.camera", "Camera"),
        ("com.android.calculator2", "Calculator"),
        ("com.mi.android.globalFileexplorer", "App Vault"),
    ],
)
def test_allow_policy_write_clears_existing_blocked_rule(client, package_name, app_name):
    family = _create_family(client, f"allow{app_name.lower().replace(' ', '')}")
    child_id = family["child"]["user"]["id"]
    path = f"/policies/{child_id}"
    blocked = client.put(
        path,
        json=_policy_payload(package_name, app_name=app_name, is_blocked=True, time_limit_mins=None),
        headers=family["parent_headers"],
    )
    assert blocked.status_code == 200
    allowed = client.put(
        path,
        json=_policy_payload(package_name, app_name=app_name, is_blocked=False, time_limit_mins=None),
        headers=family["parent_headers"],
    )
    assert allowed.status_code == 200
    assert allowed.json() is None
    assert all(item["package_name"] != package_name for item in client.get(
        path, headers=family["parent_headers"],
    ).json())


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
    assert child_policies.json()["rules"][0]["is_blocked"] is True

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


def test_child_installed_apps_sync_replaces_catalog_without_usage_fields(client):
    family = _create_family(client, "appcatalog")
    path = "/policies/my/installed-apps"
    payload = {
        "apps": [
            {
                "package_name": "com.example.video",
                "app_name": "Video",
                "category": "entertainment",
            },
            {
                "package_name": "com.example.game",
                "app_name": "Game",
                "category": "game",
            },
        ]
    }

    synced = client.put(path, json=payload, headers=family["child_headers"])
    assert synced.status_code == 200
    assert synced.json() == {"synced_count": 2}
    replaced = client.put(
        path,
        json={
            "apps": [
                {
                    "package_name": "com.example.game",
                    "app_name": "Updated game",
                    "category": "game",
                }
            ]
        },
        headers=family["child_headers"],
    )
    assert replaced.status_code == 200
    assert replaced.json() == {"synced_count": 1}

    child_id = family["child"]["user"]["id"]
    listed = client.get(
        f"/policies/{child_id}/apps",
        headers=family["parent_headers"],
    )
    assert listed.status_code == 200
    assert listed.json() == [
        {
            "package_name": "com.example.game",
            "app_name": "Updated game",
            "category": "game",
            "is_blocked": False,
            "time_limit_mins": None,
        }
    ]
    assert "duration_mins" not in listed.text
    assert client.put(
        path,
        json={"apps": [{**payload["apps"][0], "duration_mins": 60}]},
        headers=family["child_headers"],
    ).status_code == 422


def test_parent_lists_installed_apps_with_rules_when_usage_consent_is_revoked(client):
    family = _create_family(client, "appconsentrevoked")
    child_id = family["child"]["user"]["id"]
    synced = client.put(
        "/policies/my/installed-apps",
        json={
            "apps": [
                {
                    "package_name": "com.example.allowed",
                    "app_name": "Alpha",
                    "category": "productivity",
                },
                {
                    "package_name": "com.example.blocked",
                    "app_name": "Zulu",
                    "category": "social",
                },
                {
                    "package_name": "com.example.limited",
                    "app_name": "Bravo",
                    "category": "game",
                },
                {
                    "package_name": "com.example.blocked-first",
                    "app_name": "beta Blocked",
                    "category": "social",
                },
                {
                    "package_name": "com.example.limited-next",
                    "app_name": "charlie",
                    "category": "game",
                },
                {
                    "package_name": "com.example.allowed-first",
                    "app_name": "Delta",
                    "category": "productivity",
                },
            ]
        },
        headers=family["child_headers"],
    )
    assert synced.status_code == 200
    assert client.put(
        f"/policies/{child_id}",
        json=_policy_payload("com.example.limited", app_name="Bravo"),
        headers=family["parent_headers"],
    ).status_code == 200
    assert client.put(
        f"/policies/{child_id}",
        json=_policy_payload(
            "com.example.blocked",
            app_name="Zulu",
            time_limit_mins=None,
            is_blocked=True,
        ),
        headers=family["parent_headers"],
    ).status_code == 200
    assert client.put(
        f"/policies/{child_id}",
        json=_policy_payload(
            "com.example.blocked-first",
            app_name="beta Blocked",
            time_limit_mins=None,
            is_blocked=True,
        ),
        headers=family["parent_headers"],
    ).status_code == 200
    assert client.put(
        f"/policies/{child_id}",
        json=_policy_payload(
            "com.example.limited-next",
            app_name="charlie",
        ),
        headers=family["parent_headers"],
    ).status_code == 200
    assert client.get(
        "/consent",
        headers=family["child_headers"],
    ).json()[0]["status"] == "REVOKED"

    response = client.get(
        f"/policies/{child_id}/apps",
        headers=family["parent_headers"],
    )
    assert response.status_code == 200
    assert [app["app_name"] for app in response.json()] == [
        "beta Blocked",
        "Zulu",
        "Bravo",
        "charlie",
        "Alpha",
        "Delta",
    ]
    assert response.json()[0]["is_blocked"] is True
    assert response.json()[1]["is_blocked"] is True
    assert response.json()[2]["time_limit_mins"] == 45
    assert response.json()[3]["time_limit_mins"] == 45
    assert response.json()[4]["time_limit_mins"] is None
    assert response.json()[5]["time_limit_mins"] is None
    assert all("duration_mins" not in app for app in response.json())


def test_installed_apps_routes_enforce_roles_and_family_scope(client):
    family_a = _create_family(client, "appscopea")
    family_b = _create_family(client, "appscopeb")
    child_b_id = family_b["child"]["user"]["id"]
    sync_path = "/policies/my/installed-apps"

    assert client.put(
        sync_path,
        json={"apps": []},
        headers=family_a["parent_headers"],
    ).status_code == 403
    assert client.get(
        f"/policies/{child_b_id}/apps",
        headers=family_a["parent_headers"],
    ).status_code == 404
    assert client.get(
        f"/policies/{family_a['child']['user']['id']}/apps",
        headers=family_a["child_headers"],
    ).status_code == 403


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


def test_parent_mark_all_read_preserves_sos_and_limits_history(client, session):
    family = _create_family(client, "bulkread")
    child_id = family["child"]["user"]["id"]
    child = session.get(User, child_id)
    assert child is not None and child.family_id is not None
    session.add_all(
        [
            Alert(
                family_id=child.family_id,
                child_user_id=child_id,
                alert_type="CLOCK_TAMPERED",
                severity=AlertSeverity.WARNING,
                message="Routine alert",
            ),
            Alert(
                family_id=child.family_id,
                child_user_id=child_id,
                alert_type="SOS",
                severity=AlertSeverity.CRITICAL,
                message="Emergency",
            ),
            FlaggedNotificationAlert(
                child_user_id=child_id,
                source_app="Messages",
                scrubbed_excerpt="A concerning message",
                severity=NotificationSeverity.MEDIUM,
                category="harassment",
                confidence=0.8,
            ),
        ]
    )
    session.commit()

    grant = client.put(
        "/consent/notification_content",
        json={"status": "GRANTED"},
        headers=family["child_headers"],
    )
    assert grant.status_code == 200

    marked = client.post(
        "/alerts/mark-all-read",
        headers=family["parent_headers"],
    )
    assert marked.status_code == 200
    assert marked.json() == {
        "alerts_updated": 1,
        "flagged_notifications_updated": 1,
    }

    alerts = client.get("/alerts", headers=family["parent_headers"]).json()
    by_type = {alert["alert_type"]: alert for alert in alerts}
    assert by_type["CLOCK_TAMPERED"]["is_read"] is True
    assert by_type["SOS"]["is_read"] is False
    assert client.get(
        f"/ai/flagged/{child_id}",
        headers=family["parent_headers"],
    ).json()[0]["parent_ack"] is True

    assert len(
        client.get("/alerts?limit=1", headers=family["parent_headers"]).json()
    ) == 1
    assert client.get(
        "/alerts?limit=0",
        headers=family["parent_headers"],
    ).status_code == 422
    assert client.get(
        "/alerts?limit=201",
        headers=family["parent_headers"],
    ).status_code == 422
    assert client.get(
        f"/ai/flagged/{child_id}?limit=0",
        headers=family["parent_headers"],
    ).status_code == 422
    assert client.get(
        f"/ai/flagged/{child_id}?limit=201",
        headers=family["parent_headers"],
    ).status_code == 422


@pytest.mark.parametrize(
    ("event_type", "severity"),
    [
        ("USAGE_ACCESS_DISABLED", "WARNING"),
        ("USAGE_ACCESS_RESTORED", "INFO"),
        ("ACCESSIBILITY_DISABLED", "WARNING"),
        ("ACCESSIBILITY_RESTORED", "INFO"),
        ("CLOCK_TAMPERED", "WARNING"),
        ("HEARTBEAT_MISSED", "WARNING"),
    ],
)
def test_all_supported_watchdog_events_are_accepted(client, event_type, severity):
    family = _create_family(client, f"event{event_type.lower()}")
    response = client.post(
        "/alerts/watchdog",
        json={"event_type": event_type, "details": "device status"},
        headers=family["child_headers"],
    )
    assert response.status_code == 201
    assert response.json()["alert_type"] == event_type
    assert response.json()["severity"] == severity
