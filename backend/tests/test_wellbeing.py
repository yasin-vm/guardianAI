from typing import Any

from fastapi.testclient import TestClient


def _create_family(client: TestClient, suffix: str) -> dict[str, Any]:
    parent_res = client.post(
        "/auth/register",
        json={
            "name": f"Focus Parent {suffix}",
            "email": f"focus_parent_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "PARENT",
            "family_name": f"Focus Family {suffix}",
        },
    )
    child_res = client.post(
        "/auth/register",
        json={
            "name": f"Focus Child {suffix}",
            "email": f"focus_child_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "CHILD",
        },
    )
    assert parent_res.status_code == 201
    assert child_res.status_code == 201
    parent = parent_res.json()
    child = child_res.json()
    parent_headers = {"Authorization": f"Bearer {parent['access_token']}"}
    child_headers = {"Authorization": f"Bearer {child['access_token']}"}
    pairing_code = client.post(
        "/family/pairing-code", headers=parent_headers
    ).json()["pairing_code"]
    paired = client.post(
        "/family/pair",
        json={"pairing_code": pairing_code, "device_name": "Focus test phone"},
        headers=child_headers,
    )
    assert paired.status_code == 201
    return {
        "parent_headers": parent_headers,
        "child_headers": child_headers,
        "child_id": child["user"]["id"],
    }


def test_focus_session_lifecycle_and_points(client: TestClient):
    fam = _create_family(client, "life")
    child_h = fam["child_headers"]
    parent_h = fam["parent_headers"]
    child_id = fam["child_id"]

    start = client.post(
        "/wellbeing/focus/start",
        json={"duration_mins": 25, "blocked_packages": ["com.example.game"]},
        headers=child_h,
    )
    assert start.status_code == 201
    session_data = start.json()
    session_id = session_data["id"]
    assert session_data["status"] == "ACTIVE"
    assert session_data["points_earned"] == 0
    assert session_data["blocked_packages"] == ["com.example.game"]

    # Starting a second active session returns 409
    dup = client.post(
        "/wellbeing/focus/start",
        json={"duration_mins": 15},
        headers=child_h,
    )
    assert dup.status_code == 409

    # Complete grants points equal to duration_mins
    completed = client.post(
        f"/wellbeing/focus/{session_id}/complete",
        headers=child_h,
    )
    assert completed.status_code == 200
    assert completed.json()["status"] == "COMPLETED"
    assert completed.json()["completed"] is True
    assert completed.json()["points_earned"] == 25

    # Completing again returns 409
    again = client.post(
        f"/wellbeing/focus/{session_id}/complete",
        headers=child_h,
    )
    assert again.status_code == 409

    # Start and cancel gives 0 points
    cancelled_start = client.post(
        "/wellbeing/focus/start",
        json={"duration_mins": 15},
        headers=child_h,
    )
    assert cancelled_start.status_code == 201
    cancelled_id = cancelled_start.json()["id"]
    cancelled = client.post(
        f"/wellbeing/focus/{cancelled_id}/cancel",
        headers=child_h,
    )
    assert cancelled.status_code == 200
    assert cancelled.json()["status"] == "CANCELLED"
    assert cancelled.json()["points_earned"] == 0

    # Child summary matches
    my_summary = client.get("/wellbeing/focus/my", headers=child_h)
    assert my_summary.status_code == 200
    body = my_summary.json()
    assert body["total_points"] == 25
    assert body["available_points"] == 25
    assert body["completed_sessions_count"] == 1
    assert body["active_session"] is None
    assert len(body["sessions"]) == 2

    # Parent summary matches and writes audit log
    parent_summary = client.get(
        f"/wellbeing/children/{child_id}", headers=parent_h
    )
    assert parent_summary.status_code == 200
    assert parent_summary.json()["total_points"] == 25

    audit = client.get("/consent/audit-log", headers=child_h)
    assert audit.status_code == 200
    assert any(entry["resource"] == "focus_and_rewards" for entry in audit.json())


def test_rewards_creation_approval_and_points_deduction(client: TestClient):
    fam = _create_family(client, "rew")
    child_h = fam["child_headers"]
    parent_h = fam["parent_headers"]
    child_id = fam["child_id"]

    # Earn 45 focus points
    s = client.post(
        "/wellbeing/focus/start",
        json={"duration_mins": 45},
        headers=child_h,
    ).json()
    client.post(f"/wellbeing/focus/{s['id']}/complete", headers=child_h)

    # Create a pending reward (does not deduct until approved)
    pending_res = client.post(
        f"/wellbeing/children/{child_id}/rewards",
        json={
            "title": "Extra gaming time",
            "reason": "Finished homework",
            "bonus_mins": 20,
            "points_cost": 30,
            "auto_approve": False,
        },
        headers=parent_h,
    )
    assert pending_res.status_code == 201
    reward_id = pending_res.json()["id"]
    assert pending_res.json()["status"] == "PENDING"

    before = client.get(f"/wellbeing/children/{child_id}", headers=parent_h).json()
    assert before["total_points"] == 45
    assert before["available_points"] == 45

    # Approve deducts points_cost
    approved = client.post(
        f"/wellbeing/rewards/{reward_id}/approve", headers=parent_h
    )
    assert approved.status_code == 200
    assert approved.json()["status"] == "APPROVED"

    after = client.get("/wellbeing/focus/my", headers=child_h).json()
    assert after["total_points"] == 45
    assert after["available_points"] == 15
    assert len(after["rewards"]) == 1


def test_cross_family_and_role_guards(client: TestClient):
    fam_a = _create_family(client, "a")
    fam_b = _create_family(client, "b")

    # Child A starts a session
    session_id = client.post(
        "/wellbeing/focus/start",
        json={"duration_mins": 15},
        headers=fam_a["child_headers"],
    ).json()["id"]

    # Child B cannot complete/cancel Child A's session
    assert (
        client.post(
            f"/wellbeing/focus/{session_id}/complete",
            headers=fam_b["child_headers"],
        ).status_code
        == 404
    )
    assert (
        client.post(
            f"/wellbeing/focus/{session_id}/cancel",
            headers=fam_b["child_headers"],
        ).status_code
        == 404
    )

    # Parent B gets 404 for Family A child
    assert (
        client.get(
            f"/wellbeing/children/{fam_a['child_id']}",
            headers=fam_b["parent_headers"],
        ).status_code
        == 404
    )
    assert (
        client.post(
            f"/wellbeing/children/{fam_a['child_id']}/rewards",
            json={"title": "Sneaky perk", "bonus_mins": 10},
            headers=fam_b["parent_headers"],
        ).status_code
        == 404
    )

    reward_id = client.post(
        f"/wellbeing/children/{fam_a['child_id']}/rewards",
        json={"title": "Movie night", "bonus_mins": 30, "auto_approve": False},
        headers=fam_a["parent_headers"],
    ).json()["id"]
    assert (
        client.post(
            f"/wellbeing/rewards/{reward_id}/approve",
            headers=fam_b["parent_headers"],
        ).status_code
        == 404
    )

    # Role checks: parent cannot start focus; child cannot create/approve rewards
    assert (
        client.post(
            "/wellbeing/focus/start",
            json={"duration_mins": 15},
            headers=fam_a["parent_headers"],
        ).status_code
        == 403
    )
    assert (
        client.post(
            f"/wellbeing/children/{fam_a['child_id']}/rewards",
            json={"title": "Self reward", "bonus_mins": 15},
            headers=fam_a["child_headers"],
        ).status_code
        == 403
    )
    assert (
        client.post(
            f"/wellbeing/rewards/{reward_id}/approve",
            headers=fam_a["child_headers"],
        ).status_code
        == 403
    )

    # Validation checks
    assert (
        client.post(
            "/wellbeing/focus/start",
            json={"duration_mins": 0},
            headers=fam_a["child_headers"],
        ).status_code
        == 422
    )
    assert (
        client.post(
            f"/wellbeing/children/{fam_a['child_id']}/rewards",
            json={"title": "Bad bonus", "bonus_mins": -5},
            headers=fam_a["parent_headers"],
        ).status_code
        == 422
    )


def test_family_digital_contract_crud_ack_and_guards(client: TestClient):
    fam_a = _create_family(client, "con_a")
    fam_b = _create_family(client, "con_b")

    # Parent creates a family-wide contract rule
    created = client.post(
        "/wellbeing/contract",
        json={
            "title": "No phones at dinner",
            "category": "FAMILY",
            "description": "Keep phones charging during dinner time.",
        },
        headers=fam_a["parent_headers"],
    )
    assert created.status_code == 201
    rule = created.json()
    rule_id = rule["id"]
    assert rule["is_active"] is True
    assert rule["agreed_by_child"] is False
    assert rule["parent_approved_at"] is not None

    # Child lists and acknowledges
    my_rules = client.get("/wellbeing/contract/my", headers=fam_a["child_headers"])
    assert my_rules.status_code == 200
    assert len(my_rules.json()) == 1

    ack = client.post(
        f"/wellbeing/contract/{rule_id}/acknowledge",
        json={"agreed": True},
        headers=fam_a["child_headers"],
    )
    assert ack.status_code == 200
    assert ack.json()["agreed_by_child"] is True
    assert ack.json()["child_acknowledged_at"] is not None

    # Child can un-agree
    unack = client.post(
        f"/wellbeing/contract/{rule_id}/acknowledge",
        json={"agreed": False},
        headers=fam_a["child_headers"],
    )
    assert unack.status_code == 200
    assert unack.json()["agreed_by_child"] is False
    assert unack.json()["child_acknowledged_at"] is None

    # Cross-family guards (404)
    assert (
        client.patch(
            f"/wellbeing/contract/{rule_id}",
            json={"is_active": False},
            headers=fam_b["parent_headers"],
        ).status_code
        == 404
    )
    assert (
        client.delete(
            f"/wellbeing/contract/{rule_id}",
            headers=fam_b["parent_headers"],
        ).status_code
        == 404
    )
    assert (
        client.post(
            f"/wellbeing/contract/{rule_id}/acknowledge",
            json={"agreed": True},
            headers=fam_b["child_headers"],
        ).status_code
        == 404
    )

    # Role checks (403)
    assert (
        client.post(
            "/wellbeing/contract",
            json={"title": "Child rule"},
            headers=fam_a["child_headers"],
        ).status_code
        == 403
    )
    assert (
        client.post(
            f"/wellbeing/contract/{rule_id}/acknowledge",
            json={"agreed": True},
            headers=fam_a["parent_headers"],
        ).status_code
        == 403
    )

    # Parent disables rule -> hidden from child's /contract/my
    toggled = client.patch(
        f"/wellbeing/contract/{rule_id}",
        json={"is_active": False},
        headers=fam_a["parent_headers"],
    )
    assert toggled.status_code == 200
    assert toggled.json()["is_active"] is False
    assert client.get("/wellbeing/contract/my", headers=fam_a["child_headers"]).json() == []

    # Parent deletes rule
    deleted = client.delete(
        f"/wellbeing/contract/{rule_id}", headers=fam_a["parent_headers"]
    )
    assert deleted.status_code == 204
    assert client.get("/wellbeing/contract", headers=fam_a["parent_headers"]).json() == []


def test_weekly_goals_crud_live_progress_and_guards(client: TestClient):
    fam_a = _create_family(client, "goal_a")
    fam_b = _create_family(client, "goal_b")
    child_id = fam_a["child_id"]

    # Create FOCUS_MINUTES goal (target 50) and COMPLETED_SESSIONS goal (target 2)
    g1 = client.post(
        f"/wellbeing/children/{child_id}/goals",
        json={"goal_type": "FOCUS_MINUTES", "target_value": 50},
        headers=fam_a["parent_headers"],
    )
    assert g1.status_code == 201
    goal_id = g1.json()["id"]
    assert g1.json()["current_value"] == 0
    assert g1.json()["progress_percent"] == 0
    assert g1.json()["completed"] is False

    g2 = client.post(
        f"/wellbeing/children/{child_id}/goals",
        json={"goal_type": "COMPLETED_SESSIONS", "target_value": 2},
        headers=fam_a["parent_headers"],
    )
    assert g2.status_code == 201

    # Child completes one 25-min focus session
    s = client.post(
        "/wellbeing/focus/start",
        json={"duration_mins": 25},
        headers=fam_a["child_headers"],
    ).json()
    client.post(f"/wellbeing/focus/{s['id']}/complete", headers=fam_a["child_headers"])

    my_goals = client.get("/wellbeing/goals/my", headers=fam_a["child_headers"])
    assert my_goals.status_code == 200
    by_type = {g["goal_type"]: g for g in my_goals.json()}
    assert by_type["FOCUS_MINUTES"]["current_value"] == 25
    assert by_type["FOCUS_MINUTES"]["progress_percent"] == 50
    assert by_type["FOCUS_MINUTES"]["completed"] is False
    assert by_type["COMPLETED_SESSIONS"]["current_value"] == 1
    assert by_type["COMPLETED_SESSIONS"]["progress_percent"] == 50

    # Parent updates target to 25 -> now completed (100%)
    updated = client.patch(
        f"/wellbeing/goals/{goal_id}",
        json={"target_value": 25},
        headers=fam_a["parent_headers"],
    )
    assert updated.status_code == 200
    assert updated.json()["progress_percent"] == 100
    assert updated.json()["completed"] is True

    # Cross-family 404s and role 403s
    assert (
        client.get(
            f"/wellbeing/children/{child_id}/goals",
            headers=fam_b["parent_headers"],
        ).status_code
        == 404
    )
    assert (
        client.patch(
            f"/wellbeing/goals/{goal_id}",
            json={"target_value": 10},
            headers=fam_b["parent_headers"],
        ).status_code
        == 404
    )
    assert (
        client.delete(
            f"/wellbeing/goals/{goal_id}",
            headers=fam_b["parent_headers"],
        ).status_code
        == 404
    )
    assert (
        client.post(
            f"/wellbeing/children/{child_id}/goals",
            json={"goal_type": "FOCUS_MINUTES", "target_value": 10},
            headers=fam_a["child_headers"],
        ).status_code
        == 403
    )

    # Delete goal
    assert (
        client.delete(
            f"/wellbeing/goals/{goal_id}", headers=fam_a["parent_headers"]
        ).status_code
        == 204
    )


def test_child_data_export_and_delete_preserve_integrity(client: TestClient):
    fam = _create_family(client, "exp")
    child_h = fam["child_headers"]
    parent_h = fam["parent_headers"]
    child_id = fam["child_id"]

    # Grant usage_summary and sync one row so delete has real data to clear
    client.put(
        "/consent/usage_summary",
        json={"status": "GRANTED"},
        headers=child_h,
    )
    device_id = client.get("/family", headers=parent_h).json()["members"]
    # Grab device id from pairing response via a second test helper lookup
    me = client.get("/auth/me", headers=child_h).json()
    assert me["id"] == child_id

    # Create a focus session & contract rule
    s = client.post(
        "/wellbeing/focus/start", json={"duration_mins": 20}, headers=child_h
    ).json()
    client.post(f"/wellbeing/focus/{s['id']}/complete", headers=child_h)
    client.post(
        "/wellbeing/contract",
        json={"title": "Charge outside bedroom"},
        headers=parent_h,
    )

    # Export returns clean bundle with ZERO secret/hash/token keys
    export_res = client.get("/wellbeing/my/export", headers=child_h)
    assert export_res.status_code == 200
    raw_text = export_res.text.lower()
    assert "password_hash" not in raw_text
    assert "fcm_token" not in raw_text
    assert "emergency_pin_hash" not in raw_text
    assert "token_hash" not in raw_text
    body = export_res.json()
    assert body["profile"]["id"] == child_id
    assert len(body["focus_sessions"]) == 1

    # Role guard: parent cannot call child export/delete
    assert client.get("/wellbeing/my/export", headers=parent_h).status_code == 403
    assert (
        client.post(
            "/wellbeing/my/data/delete",
            json={"confirm": True},
            headers=parent_h,
        ).status_code
        == 403
    )

    # Confirm=false returns 422
    assert (
        client.post(
            "/wellbeing/my/data/delete",
            json={"confirm": False},
            headers=child_h,
        ).status_code
        == 422
    )

    # Delete succeeds and writes audit events; account & contract stay intact
    del_res = client.post(
        "/wellbeing/my/data/delete",
        json={"confirm": True},
        headers=child_h,
    )
    assert del_res.status_code == 200
    assert client.get("/auth/me", headers=child_h).status_code == 200
    assert len(client.get("/wellbeing/contract/my", headers=child_h).json()) == 1

    actions = {entry["action"] for entry in client.get("/consent/audit-log", headers=child_h).json()}
    assert "DATA_EXPORTED" in actions
    assert "DATA_DELETED" in actions


def test_autonomy_score_computation_and_consent_gatekeeper(client: TestClient):
    fam_a = _create_family(client, "aut_a")
    fam_b = _create_family(client, "aut_b")
    child_a = fam_a["child_id"]

    # Default (no consent): parent gets 403; cross-family parent gets 404
    assert (
        client.get(
            f"/wellbeing/children/{child_a}/autonomy",
            headers=fam_a["parent_headers"],
        ).status_code
        == 403
    )
    assert (
        client.get(
            f"/wellbeing/children/{child_a}/autonomy",
            headers=fam_b["parent_headers"],
        ).status_code
        == 404
    )

    # Child always sees their own autonomy score (starts in BUILDING)
    initial = client.get("/wellbeing/autonomy/my", headers=fam_a["child_headers"])
    assert initial.status_code == 200
    assert initial.json()["tier"] == "BUILDING"
    assert initial.json()["score"] == 0
    assert len(initial.json()["factors"]) == 4

    # Complete a focus session, meet a weekly goal, agree to contract -> score rises
    s = client.post(
        "/wellbeing/focus/start",
        json={"duration_mins": 25},
        headers=fam_a["child_headers"],
    ).json()
    client.post(
        f"/wellbeing/focus/{s['id']}/complete", headers=fam_a["child_headers"]
    )
    client.post(
        f"/wellbeing/children/{child_a}/goals",
        json={"goal_type": "FOCUS_MINUTES", "target_value": 25},
        headers=fam_a["parent_headers"],
    )
    rule_id = client.post(
        "/wellbeing/contract",
        json={"title": "No phone at dinner"},
        headers=fam_a["parent_headers"],
    ).json()["id"]
    client.post(
        f"/wellbeing/contract/{rule_id}/acknowledge",
        json={"agreed": True},
        headers=fam_a["child_headers"],
    )

    my_score = client.get("/wellbeing/autonomy/my", headers=fam_a["child_headers"]).json()
    assert my_score["score"] >= 60
    assert my_score["tier"] == "STEADY"

    # Once usage_summary consent is granted, parent gets the same autonomy score
    client.put(
        "/consent/usage_summary",
        json={"status": "GRANTED"},
        headers=fam_a["child_headers"],
    )
    parent_score = client.get(
        f"/wellbeing/children/{child_a}/autonomy",
        headers=fam_a["parent_headers"],
    )
    assert parent_score.status_code == 200
    assert parent_score.json()["score"] == my_score["score"]
    assert parent_score.json()["tier"] == "STEADY"
