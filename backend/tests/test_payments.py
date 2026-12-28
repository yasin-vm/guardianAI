from typing import Any

from fastapi.testclient import TestClient


def _create_family(client: TestClient, suffix: str) -> dict[str, Any]:
    parent_res = client.post(
        "/auth/register",
        json={
            "name": f"Pay Parent {suffix}",
            "email": f"pay_parent_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "PARENT",
            "family_name": f"Pay Family {suffix}",
        },
    )
    child_res = client.post(
        "/auth/register",
        json={
            "name": f"Pay Child {suffix}",
            "email": f"pay_child_{suffix}@example.com",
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
        json={"pairing_code": pairing_code, "device_name": "Pay test phone"},
        headers=child_headers,
    )
    assert paired.status_code == 201
    return {
        "parent_headers": parent_headers,
        "child_headers": child_headers,
        "child_id": child_res.json()["user"]["id"],
    }


def _set_age_group(client: TestClient, fam: dict[str, Any], age_group: str) -> None:
    res = client.patch(
        f"/family/child/{fam['child_id']}/age-group",
        json={"age_group": age_group},
        headers=fam["parent_headers"],
    )
    assert res.status_code == 200


def test_age_tier_defaults(client: TestClient):
    fam_kids = _create_family(client, "kids")
    _set_age_group(client, fam_kids, "KIDS_6_10")
    kids_rule = client.get("/payments/my", headers=fam_kids["child_headers"]).json()["rule"]
    assert kids_rule["mode"] == "BLOCKED"
    assert kids_rule["daily_limit_inr"] == 0
    assert kids_rule["monthly_limit_inr"] == 0

    fam_preteen = _create_family(client, "preteen")
    _set_age_group(client, fam_preteen, "PRETEEN_11_14")
    preteen_rule = client.get("/payments/my", headers=fam_preteen["child_headers"]).json()["rule"]
    assert preteen_rule["mode"] == "APPROVAL_REQUIRED"
    assert preteen_rule["daily_limit_inr"] == 0
    assert preteen_rule["monthly_limit_inr"] == 0

    fam_teen = _create_family(client, "teen")
    _set_age_group(client, fam_teen, "TEEN_15_17")
    teen_rule = client.get("/payments/my", headers=fam_teen["child_headers"]).json()["rule"]
    assert teen_rule["mode"] == "ALLOWANCE_LIMITED"
    assert teen_rule["daily_limit_inr"] == 300
    assert teen_rule["monthly_limit_inr"] == 2000


def test_parent_update_validation_and_cross_family_404(client: TestClient):
    fam_a = _create_family(client, "upd_a")
    fam_b = _create_family(client, "upd_b")
    child_a = fam_a["child_id"]

    # Daily > Monthly rejected when both > 0
    bad = client.put(
        f"/payments/children/{child_a}",
        json={
            "mode": "ALLOWANCE_LIMITED",
            "daily_limit_inr": 500,
            "monthly_limit_inr": 200,
            "block_game_packs": True,
        },
        headers=fam_a["parent_headers"],
    )
    assert bad.status_code == 422

    # Valid update persists and writes audit entry
    ok = client.put(
        f"/payments/children/{child_a}",
        json={
            "mode": "ALLOWANCE_LIMITED",
            "daily_limit_inr": 250,
            "monthly_limit_inr": 1500,
            "block_game_packs": False,
        },
        headers=fam_a["parent_headers"],
    )
    assert ok.status_code == 200
    data = ok.json()
    assert data["rule"]["mode"] == "ALLOWANCE_LIMITED"
    assert data["rule"]["daily_limit_inr"] == 250
    assert data["rule"]["monthly_limit_inr"] == 1500
    assert data["rule"]["block_game_packs"] is False

    # Cross-family parent gets 404 on GET and PUT
    assert client.get(
        f"/payments/children/{child_a}", headers=fam_b["parent_headers"]
    ).status_code == 404
    assert client.put(
        f"/payments/children/{child_a}",
        json={
            "mode": "BLOCKED",
            "daily_limit_inr": 0,
            "monthly_limit_inr": 0,
            "block_game_packs": True,
        },
        headers=fam_b["parent_headers"],
    ).status_code == 404


def test_spend_math_and_limit_reached_alert(client: TestClient):
    fam = _create_family(client, "spend")
    child_id = fam["child_id"]
    upd = client.put(
        f"/payments/children/{child_id}",
        json={
            "mode": "ALLOWANCE_LIMITED",
            "daily_limit_inr": 200,
            "monthly_limit_inr": 1000,
            "block_game_packs": True,
        },
        headers=fam["parent_headers"],
    )
    assert upd.status_code == 200

    first = client.post(
        "/payments/spend",
        json={"amount_inr": 120, "source_app": "manual", "note": "Lunch snacks"},
        headers=fam["child_headers"],
    )
    assert first.status_code == 201
    assert first.json()["spent_today_inr"] == 120
    assert first.json()["limit_reached"] is False
    assert first.json()["limit_alert_created"] is False

    second = client.post(
        "/payments/spend",
        json={"amount_inr": 100, "source_app": "manual", "note": "Bookstore"},
        headers=fam["child_headers"],
    )
    assert second.status_code == 201
    assert second.json()["spent_today_inr"] == 220
    assert second.json()["spent_month_inr"] == 220
    assert second.json()["limit_reached"] is True
    assert second.json()["limit_alert_created"] is True

    summary = client.get("/payments/my", headers=fam["child_headers"]).json()
    assert summary["remaining_today_inr"] == 0
    assert summary["remaining_month_inr"] == 780
    assert summary["limit_reached"] is True
    assert any(ev["event_type"] == "LIMIT_REACHED" for ev in summary["events"])

    alerts = client.get("/alerts", headers=fam["parent_headers"]).json()
    assert any(a["alert_type"] == "PAYMENT_LIMIT_REACHED" for a in alerts)


def test_purchase_attempt_throttle_and_decision(client: TestClient):
    fam_a = _create_family(client, "att_a")
    fam_b = _create_family(client, "att_b")

    first = client.post(
        "/payments/attempt",
        json={
            "source_app": "com.android.vending",
            "amount_inr": 499,
            "note": "In-app pack 123456",
        },
        headers=fam_a["child_headers"],
    )
    assert first.status_code == 201
    assert first.json()["created"] is True
    assert first.json()["deduplicated"] is False
    event = first.json()["event"]
    assert event["status"] == "ALERTED"
    assert "123456" not in (event["note"] or "")

    # Duplicate within 60 seconds is deduplicated
    second = client.post(
        "/payments/attempt",
        json={"source_app": "com.android.vending", "amount_inr": 499},
        headers=fam_a["child_headers"],
    )
    assert second.status_code == 201
    assert second.json()["created"] is False
    assert second.json()["deduplicated"] is True

    # Cross-family parent cannot decide on event
    assert client.post(
        f"/payments/events/{event['id']}/decision",
        json={"decision": "DENIED"},
        headers=fam_b["parent_headers"],
    ).status_code == 404

    # Same-family parent approves
    decided = client.post(
        f"/payments/events/{event['id']}/decision",
        json={"decision": "APPROVED"},
        headers=fam_a["parent_headers"],
    )
    assert decided.status_code == 200
    assert decided.json()["status"] == "APPROVED"

    alerts = client.get("/alerts", headers=fam_a["parent_headers"]).json()
    assert any(a["alert_type"] == "PURCHASE_ATTEMPT" for a in alerts)
