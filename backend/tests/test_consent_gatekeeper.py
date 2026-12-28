import logging

import pytest
from fastapi import APIRouter, FastAPI
from sqlmodel import select

from app.core.security import create_access_token, hash_password
from app.db.models import (
    AuditLog,
    AuditResult,
    ConsentStatus,
    Device,
    FlaggedContentLog,
    FlaggedSourceType,
    UsageLog,
    User,
    UserRole,
)
from app.main import app

ROUTE_ALLOWLIST = {
    ("GET", "/openapi.json"): "Serves the public API schema.",
    ("HEAD", "/openapi.json"): "Supports metadata checks for the API schema.",
    ("GET", "/docs"): "Serves interactive API documentation.",
    ("HEAD", "/docs"): "Supports metadata checks for interactive documentation.",
    ("GET", "/docs/oauth2-redirect"): "Completes the documentation OAuth flow.",
    ("HEAD", "/docs/oauth2-redirect"): "Supports metadata checks for OAuth docs.",
    ("GET", "/redoc"): "Serves ReDoc API documentation.",
    ("HEAD", "/redoc"): "Supports metadata checks for ReDoc.",
    ("GET", "/health"): "Reports API process liveness, not child data.",
    ("GET", "/health/db"): "Reports database readiness, not child data.",
    ("POST", "/auth/register"): "Creates the authenticated account.",
    ("POST", "/auth/login"): "Authenticates the caller.",
    ("POST", "/auth/refresh"): "Rotates the caller's authentication tokens.",
    ("POST", "/auth/logout"): "Revokes the caller's refresh token.",
    ("GET", "/auth/me"): "Returns only the caller's own profile.",
    ("POST", "/family"): "Creates the caller's family.",
    ("GET", "/family"): "Returns family membership for an authorized member.",
    ("POST", "/family/pairing-code"): "Creates a pairing code for the caller's family.",
    ("POST", "/family/pair"): "Pairs the authenticated child device.",
    ("PATCH", "/family/child/{child_user_id}/age-group"): "Sets the parent's age tier for their child.",
    ("GET", "/consent"): "Returns the child's own consent or parent-visible consent settings.",
    ("GET", "/consent/policy"): "Returns the child's age-tier consent policy label and description.",
    ("GET", "/consent/children/{child_user_id}"): "Returns a same-family child's consent statuses (read-only settings, not telemetry).",
    ("PUT", "/consent/{permission_type}"): "Lets the child manage their own consent.",
    ("GET", "/consent/history"): "Returns the authenticated child's consent history.",
    ("GET", "/consent/audit-log"): "Returns the authenticated child's access audit.",
    ("POST", "/usage/sync"): "Accepts consent-gated child usage and active-app uploads.",
    ("GET", "/usage/my/apps/{package_name}/history"): "Returns the authenticated child's own app history.",
    ("GET", "/usage/my/daily-stats"): "Returns the authenticated child's own weekly device statistics.",
    ("POST", "/location/update"): "Accepts consent-gated child location uploads.",
    ("POST", "/location/geofences/{child_user_id}"): "Creates child-scoped geofence rules for a same-family child.",
    ("GET", "/location/geofences/{child_user_id}"): "Returns same-family child-scoped geofence rules.",
    ("PATCH", "/location/geofences/{geofence_id}"): "Updates a same-family geofence rule.",
    ("DELETE", "/location/geofences/{geofence_id}"): "Deletes a same-family geofence rule.",
    ("POST", "/location/sos"): "Accepts the child's Safety Net SOS independent of location consent.",
    ("GET", "/location/sos/pin/status"): "Returns family SOS PIN configuration and lockout status for parent or child.",
    ("PUT", "/location/sos/pin"): "Sets or updates the family SOS PIN for parents only.",
    ("GET", "/location/sos/{child_user_id}"): "Returns one same-family child's SOS events with parent audit entries.",
    ("POST", "/location/sos/{sos_id}/resolve"): "Resolves a same-family SOS event with parent audit.",
    ("GET", "/policies/my"): "Returns child rules and local policy state; enforcement is consent-independent.",
    ("GET", "/policies/{child_user_id}"): "Returns parent-managed family rules, not consented telemetry.",
    ("PUT", "/policies/{child_user_id}"): "Writes parent-managed family rules, not consented telemetry.",
    ("DELETE", "/policies/{child_user_id}/all"): "Clears same-family parent-managed rules and schedules.",
    ("DELETE", "/policies/{child_user_id}/{package_name}"): "Deletes parent-managed family rules.",
    ("POST", "/policies/instant-lock/{child_user_id}"): "Sets a parent-managed lock enforced independently of consent.",
    ("GET", "/policies/schedules/{child_user_id}"): "Returns parent-managed local enforcement schedules.",
    ("POST", "/policies/schedules/{child_user_id}"): "Creates a parent-managed local enforcement schedule.",
    ("PUT", "/policies/schedules/{child_user_id}/{schedule_id}"): "Updates a parent-managed local enforcement schedule.",
    ("DELETE", "/policies/schedules/{child_user_id}/{schedule_id}"): "Deletes a parent-managed local enforcement schedule.",
    ("POST", "/policies/schedules/{child_user_id}/{schedule_id}/toggle"): "Toggles a child-scoped schedule's enabled state.",
    ("POST", "/requests/extra-time"): "Lets the child request a time-limited app exception.",
    ("GET", "/requests/my"): "Returns only the authenticated child's extra-time requests.",
    ("GET", "/requests/{child_user_id}"): "Returns a parent's child requests with family scoping and audit.",
    ("POST", "/requests/{request_id}/resolve"): "Lets a same-family parent resolve a child request with audit.",
    ("POST", "/devices/fcm-token"): "Registers the authenticated user's or owned device's FCM token.",
    ("PUT", "/policies/my/installed-apps"): "Syncs the child's launchable app catalog without usage details.",
    ("GET", "/policies/{child_user_id}/apps"): "Returns family-scoped app rules and catalog, not usage telemetry.",
    ("POST", "/alerts/watchdog"): "Reports a child Safety Net event regardless of sharing consent.",
    ("GET", "/alerts"): "Returns Safety Net alerts to an authenticated family parent.",
    ("POST", "/alerts/{alert_id}/read"): "Acknowledges a Safety Net alert in the caller's family.",
    ("GET", "/ai/habits/{child_user_id}"): "Returns consent-gated usage aggregates and a scrubbed insight.",
    ("GET", "/ai/habits/my"): "Returns the authenticated child's own habit summary.",
    ("GET", "/ai/biomarkers/{child_user_id}"): "Returns consent-gated personal-baseline wellbeing metrics.",
    ("GET", "/ai/biomarkers/my"): "Returns the authenticated child's own wellbeing metrics.",
    ("GET", "/ai/glassbox/my"): "Returns anonymized Gemini request payloads to the authenticated child.",
    ("GET", "/ai/study-plan/my"): "Builds a private focus plan from the authenticated child's own usage.",
    ("POST", "/ai/study-chat/my"): "Provides a private, child-only study chat without reading parent data.",
    ("GET", "/ai/recommendations/{child_user_id}"): "Returns read-only rule suggestions after usage consent.",
    ("POST", "/ai/notifications/screen"): "Screens a child notification preview only after its specific consent is granted.",
    ("GET", "/ai/flagged/{child_user_id}"): "Returns consent-gated scrubbed notification alerts with an audit event.",
    ("POST", "/ai/flagged/{alert_id}/ack"): "Acknowledges a same-family flagged notification only with child consent.",
    ("POST", "/ai/searches/screen"): "Screens a child search query only after flagged_searches consent is granted.",
    ("POST", "/ai/parent/ask"): "Answers a parent's anonymized, consent-aware wellbeing question.",
    ("POST", "/wellbeing/focus/start"): "Lets the authenticated child start their own Focus Mode session.",
    ("POST", "/wellbeing/focus/{session_id}/complete"): "Lets the authenticated child complete their own Focus Mode session.",
    ("POST", "/wellbeing/focus/{session_id}/cancel"): "Lets the authenticated child cancel their own Focus Mode session.",
    ("GET", "/wellbeing/focus/my"): "Returns only the authenticated child's focus sessions, points, and rewards.",
    ("GET", "/wellbeing/children/{child_user_id}"): "Returns family-scoped Focus Mode & Rewards summary with audit logging.",
    ("POST", "/wellbeing/children/{child_user_id}/rewards"): "Lets a same-family parent create a reward perk with audit logging.",
    ("POST", "/wellbeing/rewards/{reward_id}/approve"): "Lets a same-family parent approve a reward perk with audit logging.",
    ("GET", "/wellbeing/contract"): "Lists family digital contract rules for a same-family parent.",
    ("POST", "/wellbeing/contract"): "Creates a family digital contract rule for a same-family parent.",
    ("PATCH", "/wellbeing/contract/{rule_id}"): "Updates or toggles a family digital contract rule for a same-family parent.",
    ("DELETE", "/wellbeing/contract/{rule_id}"): "Deletes a family digital contract rule for a same-family parent.",
    ("GET", "/wellbeing/contract/my"): "Lists active family digital contract rules for the authenticated child.",
    ("POST", "/wellbeing/contract/{rule_id}/acknowledge"): "Lets the authenticated child agree to a family digital contract rule.",
    ("GET", "/wellbeing/goals/my"): "Returns the authenticated child's weekly goals and focus progress.",
    ("GET", "/wellbeing/children/{child_user_id}/goals"): "Returns a same-family child's weekly goals with audit logging.",
    ("POST", "/wellbeing/children/{child_user_id}/goals"): "Creates or updates a weekly goal for a same-family child with audit logging.",
    ("PATCH", "/wellbeing/goals/{goal_id}"): "Updates a weekly goal for a same-family parent.",
    ("DELETE", "/wellbeing/goals/{goal_id}"): "Deletes a weekly goal for a same-family parent.",
    ("GET", "/wellbeing/my/export"): "Exports only the authenticated child's own data.",
    ("POST", "/wellbeing/my/data/delete"): "Lets the authenticated child delete their own usage/location history.",
    ("GET", "/wellbeing/autonomy/my"): "Returns the authenticated child's own autonomy/trust score.",
    ("GET", "/setup-lock/my"): "Returns the child's own Guided Setup Lock enforcement flag.",
    ("GET", "/setup-lock/{child_user_id}"): "Returns a same-family child's Guided Setup Lock flag (enforcement, not telemetry).",
    ("PUT", "/setup-lock/{child_user_id}"): "Sets a same-family child's Guided Setup Lock flag with audit logging.",
    ("POST", "/setup-lock/tamper-alert"): "Reports missing OS permissions as a Safety Net alert independent of consent.",
    ("GET", "/payments/my"): "Returns the child's own payment limit rule and spend summary.",
    ("GET", "/payments/children/{child_user_id}"): "Returns a same-family child's payment limit rule and events with parent scoping.",
    ("PUT", "/payments/children/{child_user_id}"): "Sets a same-family child's payment limit rule with audit logging.",
    ("POST", "/payments/attempt"): "Reports a child purchase attempt alert independent of sharing consent.",
    ("POST", "/payments/spend"): "Logs an agreed/self-reported spend for the child or same-family child.",
    ("POST", "/payments/events/{event_id}/decision"): "Lets a same-family parent approve or deny a purchase attempt event.",
    ("GET", "/reports/children/{child_user_id}/weekly"): "Returns a consent-aware weekly PDF/CSV wellbeing report for a same-family child.",
    ("GET", "/admin/summary"): "Returns aggregate-only system counts to ADMIN users with zero per-child PII.",
    ("GET", "/admin/logs"): "Returns sanitized system audit action metadata to ADMIN users with zero PII.",
    ("PUT", "/admin/ai-service"): "Lets an ADMIN pause or resume the global AI engine.",
}


def _iter_routes(routes):
    """Yield API and documentation routes reachable from app.routes.

    Newer FastAPI versions mount included routers as wrapper objects rather
    than flattening them into app.routes, so unwrap router containers while
    still scanning the actual route table of the application.
    """
    for route in routes:
        if (
            getattr(route, "path", None) is not None
            and (
                getattr(route, "methods", None)
                or getattr(route, "endpoint", None) is not None
            )
        ):
            yield route
            continue
        nested = getattr(route, "routes", None)
        if nested is None:
            original_router = getattr(route, "original_router", None)
            nested = getattr(original_router, "routes", None)
        if nested is not None:
            yield from _iter_routes(nested)


def _collect_dependencies(dependant):
    for dep in dependant.dependencies:
        yield dep
        yield from _collect_dependencies(dep)


def _assert_route_security(routes, allowlist):
    discovered = {}
    for route in _iter_routes(routes):
        methods = getattr(route, "methods", None) or {"WEBSOCKET"}
        for method in methods:
            discovered[(method, route.path)] = route

    missing = set(allowlist) - set(discovered)
    assert not missing, f"Allowlist entries no longer exist: {sorted(missing)}"

    for route_key, route in discovered.items():
        if route_key in allowlist:
            continue
        dependant = getattr(route, "dependant", None)
        deps = list(_collect_dependencies(dependant)) if dependant is not None else []
        has_gatekeeper = any(
            getattr(dep.call, "_is_consent_gatekeeper", False) for dep in deps
        )
        assert has_gatekeeper, (
            f"Route {route_key[0]} {route_key[1]} is not allowlisted and "
            "lacks require_consent gatekeeper"
        )


def _setup_family_with_child_data(client, session, *, suffix: str):
    p_res = client.post(
        "/auth/register",
        json={
            "name": f"Parent {suffix}",
            "email": f"parent_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "PARENT",
            "family_name": f"Family {suffix}",
        },
    )
    assert p_res.status_code == 201
    parent_user = p_res.json()["user"]
    parent_headers = {"Authorization": f"Bearer {p_res.json()['access_token']}"}

    c_res = client.post(
        "/auth/register",
        json={
            "name": f"Child {suffix}",
            "email": f"child_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "CHILD",
        },
    )
    assert c_res.status_code == 201
    child_user = c_res.json()["user"]
    child_headers = {"Authorization": f"Bearer {c_res.json()['access_token']}"}

    code = client.post("/family/pairing-code", headers=parent_headers).json()["pairing_code"]
    pair_res = client.post(
        "/family/pair",
        json={"pairing_code": code, "device_name": f"Device {suffix}"},
        headers=child_headers,
    )
    assert pair_res.status_code == 201
    device_id = pair_res.json()["device_id"]

    # Seed sample telemetry on child's device
    device = session.get(Device, device_id)
    assert device is not None
    device.latest_lat = 12.9716
    device.latest_lng = 77.5946
    device.battery_level = 85
    session.add(device)
    session.add(
        UsageLog(
            device_id=device_id,
            app_name="StudyApp",
            package_name="com.example.study",
            category="education",
            duration_mins=45,
        )
    )
    session.add(
        FlaggedContentLog(
            device_id=device_id,
            source_type=FlaggedSourceType.search,
            snippet="flagged query sample",
            risk_label="self_harm",
        )
    )
    session.commit()

    return {
        "parent": parent_user,
        "parent_headers": parent_headers,
        "child": child_user,
        "child_headers": child_headers,
        "device_id": device_id,
    }


def _create_admin_headers(session, *, email: str = "sysadmin@example.com"):
    admin = User(
        family_id=None,
        role=UserRole.ADMIN,
        name="SysAdmin",
        email=email,
        password_hash=hash_password("AdminPassword123"),
    )
    session.add(admin)
    session.commit()
    session.refresh(admin)
    assert admin.id is not None
    token = create_access_token(
        user_id=admin.id, role=admin.role, family_id=admin.family_id
    )
    return {"Authorization": f"Bearer {token}"}


def _assert_no_sensitive_keys(payload):
    if isinstance(payload, dict):
        for key, value in payload.items():
            lowered = str(key).lower()
            assert "hash" not in lowered, f"Sensitive key leaked: {key}"
            assert "password" not in lowered, f"Sensitive key leaked: {key}"
            assert "pin" not in lowered, f"Sensitive key leaked: {key}"
            _assert_no_sensitive_keys(value)
    elif isinstance(payload, list):
        for item in payload:
            _assert_no_sensitive_keys(item)


def test_all_child_data_routes_depend_on_consent_gatekeeper():
    """Default-deny every route unless explicitly allowlisted or consent-guarded."""
    assert all(reason for reason in ROUTE_ALLOWLIST.values())
    _assert_route_security(app.routes, ROUTE_ALLOWLIST)


def test_route_scanner_rejects_unprotected_route():
    throwaway = FastAPI(docs_url=None, redoc_url=None, openapi_url=None)
    router = APIRouter()

    @router.get("/unprotected")
    def unprotected():
        return {"ok": True}

    throwaway.include_router(router)
    with pytest.raises(AssertionError, match="lacks require_consent"):
        _assert_route_security(throwaway.routes, {})


def test_consent_defaults_to_revoked_and_blocks_all_parent_reads(client, session):
    fam = _setup_family_with_child_data(client, session, suffix="a")
    child_id = fam["child"]["id"]

    # Child sees every permission defaulting to REVOKED, including notification previews.
    consents = client.get("/consent", headers=fam["child_headers"])
    assert consents.status_code == 200
    rows = consents.json()
    assert len(rows) == 6
    assert all(r["status"] == "REVOKED" for r in rows)

    # All 4 parent read endpoints return 403 while REVOKED
    endpoints = [
        f"/usage/{child_id}",
        f"/usage/{child_id}/flagged",
        f"/location/{child_id}/live",
        f"/location/{child_id}/history",
    ]
    for path in endpoints:
        res = client.get(path, headers=fam["parent_headers"])
        assert res.status_code == 403

    # Every denied access attempt is audit-logged and visible to the child
    audit_res = client.get("/consent/audit-log", headers=fam["child_headers"])
    assert audit_res.status_code == 200
    logs = audit_res.json()
    assert len(logs) == 4
    assert all(entry["result"] == "DENIED" for entry in logs)
    assert all(entry["actor_user_id"] == fam["parent"]["id"] for entry in logs)


def test_child_grant_and_revoke_controls_access_and_writes_history(client, session):
    fam = _setup_family_with_child_data(client, session, suffix="b")
    child_id = fam["child"]["id"]

    # Parent cannot modify child consent
    assert (
        client.put(
            "/consent/usage_summary",
            json={"status": "GRANTED"},
            headers=fam["parent_headers"],
        ).status_code
        == 403
    )

    # Grant each of the 4 permissions and verify access transitions from 403 -> 200 -> 403
    perm_to_endpoint = [
        ("usage_summary", f"/usage/{child_id}"),
        ("flagged_searches", f"/usage/{child_id}/flagged"),
        ("live_location", f"/location/{child_id}/live"),
        ("location_history", f"/location/{child_id}/history"),
    ]
    for perm, path in perm_to_endpoint:
        assert (
            client.put(
                f"/consent/{perm}",
                json={"status": "GRANTED"},
                headers=fam["child_headers"],
            ).status_code
            == 200
        )
        ok_res = client.get(path, headers=fam["parent_headers"])
        assert ok_res.status_code == 200

        # Revoke immediately re-blocks with 403
        assert (
            client.put(
                f"/consent/{perm}",
                json={"status": "REVOKED"},
                headers=fam["child_headers"],
            ).status_code
            == 200
        )
        blocked_res = client.get(path, headers=fam["parent_headers"])
        assert blocked_res.status_code == 403

    # Verify consent_history has 8 transitions (4 grants + 4 revokes)
    hist_res = client.get("/consent/history", headers=fam["child_headers"])
    assert hist_res.status_code == 200
    assert len(hist_res.json()) == 8

    # Verify audit_log has 4 ALLOWED and 4 DENIED entries
    audit_logs = client.get("/consent/audit-log", headers=fam["child_headers"]).json()
    assert len(audit_logs) == 8
    assert sum(1 for row in audit_logs if row["result"] == "ALLOWED") == 4
    assert sum(1 for row in audit_logs if row["result"] == "DENIED") == 4


def test_unchanged_consent_status_writes_no_history(client, session):
    fam = _setup_family_with_child_data(client, session, suffix="unchanged")

    # Already REVOKED -> sending REVOKED writes no history row
    assert (
        client.put(
            "/consent/usage_summary",
            json={"status": "REVOKED"},
            headers=fam["child_headers"],
        ).status_code
        == 200
    )
    assert client.get("/consent/history", headers=fam["child_headers"]).json() == []

    # REVOKED -> GRANTED writes 1 history row
    assert (
        client.put(
            "/consent/usage_summary",
            json={"status": "GRANTED"},
            headers=fam["child_headers"],
        ).status_code
        == 200
    )
    assert len(client.get("/consent/history", headers=fam["child_headers"]).json()) == 1

    # GRANTED -> GRANTED again writes no additional history row
    assert (
        client.put(
            "/consent/usage_summary",
            json={"status": "GRANTED"},
            headers=fam["child_headers"],
        ).status_code
        == 200
    )
    assert len(client.get("/consent/history", headers=fam["child_headers"]).json()) == 1


@pytest.mark.parametrize(
    "route_template",
    [
        "/usage/{child_id}",
        "/usage/{child_id}/flagged",
        "/location/{child_id}/live",
        "/location/{child_id}/history",
    ],
)
def test_cross_family_parent_gets_404_on_every_consent_gated_route(
    client, session, route_template
):
    fam_a = _setup_family_with_child_data(client, session, suffix="fa")
    fam_b = _setup_family_with_child_data(client, session, suffix="fb")
    child_b_id = fam_b["child"]["id"]

    # Child B grants ALL permissions to their own family
    for perm in ["usage_summary", "flagged_searches", "live_location", "location_history"]:
        assert (
            client.put(
                f"/consent/{perm}",
                json={"status": "GRANTED"},
                headers=fam_b["child_headers"],
            ).status_code
            == 200
        )

    # Cross-family Parent A gets 404 (not 403) on every consent-gated route
    path = route_template.format(child_id=child_b_id)
    assert client.get(path, headers=fam_a["parent_headers"]).status_code == 404

    # Cross-family Parent A also gets 404 on /consent?child_user_id=...
    assert (
        client.get(
            f"/consent?child_user_id={child_b_id}", headers=fam_a["parent_headers"]
        ).status_code
        == 404
    )

    fa_logs = session.exec(
        select(AuditLog).where(AuditLog.family_id == fam_a["parent"]["family_id"])
    ).all()
    assert len(fa_logs) == 1
    assert fa_logs[0].result == AuditResult.DENIED
    assert client.get("/consent/audit-log", headers=fam_b["child_headers"]).json() == []


def test_wrong_role_cannot_access_parent_endpoints_or_child_audit_log(client, session):
    fam = _setup_family_with_child_data(client, session, suffix="wr")
    child_id = fam["child"]["id"]
    admin_headers = _create_admin_headers(session)

    for perm in ["usage_summary", "flagged_searches", "live_location", "location_history"]:
        client.put(
            f"/consent/{perm}",
            json={"status": ConsentStatus.GRANTED.value},
            headers=fam["child_headers"],
        )

    for caller_headers in [fam["child_headers"], admin_headers]:
        for path in [
            f"/usage/{child_id}",
            f"/usage/{child_id}/flagged",
            f"/location/{child_id}/live",
            f"/location/{child_id}/history",
        ]:
            assert client.get(path, headers=caller_headers).status_code == 403

    for caller_headers in [fam["parent_headers"], admin_headers]:
        assert client.get("/consent/audit-log", headers=caller_headers).status_code == 403
        assert client.get("/consent/history", headers=caller_headers).status_code == 403

    assert (
        client.get(
            f"/consent?child_user_id={child_id}", headers=fam["parent_headers"]
        ).status_code
        == 200
    )
    assert (
        client.get(f"/consent?child_user_id={child_id}", headers=admin_headers).status_code
        == 403
    )


def test_no_sensitive_keys_in_responses_and_no_secrets_in_logs(client, caplog):
    caplog.set_level(logging.DEBUG)
    secret_pw = "SuperSecretLeakCheck123!"

    reg_p = client.post(
        "/auth/register",
        json={
            "name": "Leak Parent",
            "email": "leak_p@example.com",
            "password": secret_pw,
            "role": "PARENT",
        },
    )
    assert reg_p.status_code == 201
    _assert_no_sensitive_keys(reg_p.json())

    login_p = client.post(
        "/auth/login",
        json={"email": "leak_p@example.com", "password": secret_pw},
    )
    assert login_p.status_code == 200
    _assert_no_sensitive_keys(login_p.json())
    p_token = login_p.json()["access_token"]
    p_refresh = login_p.json()["refresh_token"]
    p_headers = {"Authorization": f"Bearer {p_token}"}

    refresh_p = client.post("/auth/refresh", json={"refresh_token": p_refresh})
    assert refresh_p.status_code == 200
    _assert_no_sensitive_keys(refresh_p.json())
    p_token = refresh_p.json()["access_token"]
    p_headers = {"Authorization": f"Bearer {p_token}"}

    me_p = client.get("/auth/me", headers=p_headers)
    assert me_p.status_code == 200
    _assert_no_sensitive_keys(me_p.json())

    fam_create = client.post(
        "/family", json={"family_name": "LeakFamily"}, headers=p_headers
    )
    assert fam_create.status_code == 201
    _assert_no_sensitive_keys(fam_create.json())

    code_res = client.post("/family/pairing-code", headers=p_headers)
    assert code_res.status_code == 200
    _assert_no_sensitive_keys(code_res.json())
    code = code_res.json()["pairing_code"]

    reg_c = client.post(
        "/auth/register",
        json={
            "name": "Leak Child",
            "email": "leak_c@example.com",
            "password": secret_pw,
            "role": "CHILD",
        },
    )
    assert reg_c.status_code == 201
    _assert_no_sensitive_keys(reg_c.json())
    c_token = reg_c.json()["access_token"]
    c_headers = {"Authorization": f"Bearer {c_token}"}

    pair_c = client.post(
        "/family/pair",
        json={"pairing_code": code, "device_name": "Pixel"},
        headers=c_headers,
    )
    assert pair_c.status_code == 201
    _assert_no_sensitive_keys(pair_c.json())

    fam_get = client.get("/family", headers=p_headers)
    assert fam_get.status_code == 200
    _assert_no_sensitive_keys(fam_get.json())

    c_list = client.get("/consent", headers=c_headers)
    assert c_list.status_code == 200
    _assert_no_sensitive_keys(c_list.json())

    c_put = client.put(
        "/consent/usage_summary",
        json={"status": "GRANTED"},
        headers=c_headers,
    )
    assert c_put.status_code == 200
    _assert_no_sensitive_keys(c_put.json())

    c_hist = client.get("/consent/history", headers=c_headers)
    assert c_hist.status_code == 200
    _assert_no_sensitive_keys(c_hist.json())

    c_audit = client.get("/consent/audit-log", headers=c_headers)
    assert c_audit.status_code == 200
    _assert_no_sensitive_keys(c_audit.json())

    # Logs must never contain Authorization headers, bearer tokens, or passwords
    log_text = caplog.text
    assert secret_pw not in log_text
    assert p_token not in log_text
    assert c_token not in log_text
    assert "authorization" not in log_text.lower()
