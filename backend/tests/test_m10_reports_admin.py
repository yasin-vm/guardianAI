from typing import Any

from fastapi.testclient import TestClient
from sqlmodel import Session

from app.core.security import create_access_token, hash_password
from app.db.models import User, UserRole
from app.routers.reports import _csv_safe, _top_app_totals


def _create_family(client: TestClient, suffix: str) -> dict[str, Any]:
    parent_res = client.post(
        "/auth/register",
        json={
            "name": f"Rep Parent {suffix}",
            "email": f"rep_parent_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "PARENT",
            "family_name": f"Rep Family {suffix}",
        },
    )
    child_res = client.post(
        "/auth/register",
        json={
            "name": f"Rep Child {suffix}",
            "email": f"rep_child_{suffix}@example.com",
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
        json={"pairing_code": pairing_code, "device_name": "Rep test phone"},
        headers=child_headers,
    )
    assert paired.status_code == 201
    return {
        "parent_headers": parent_headers,
        "child_headers": child_headers,
        "child_id": child_res.json()["user"]["id"],
    }


def _create_admin_headers(session: Session) -> dict[str, str]:
    admin = User(
        family_id=None,
        name="System Admin",
        email="m10_admin@example.com",
        password_hash=hash_password("AdminStrongPass123"),
        role=UserRole.ADMIN,
    )
    session.add(admin)
    session.commit()
    session.refresh(admin)
    assert admin.id is not None
    token = create_access_token(user_id=admin.id, role=admin.role, family_id=None)
    return {"Authorization": f"Bearer {token}"}


def test_weekly_report_pdf_csv_consent_and_cross_family_404(client: TestClient):
    fam_a = _create_family(client, "a")
    fam_b = _create_family(client, "b")
    child_a = fam_a["child_id"]

    # Cross-family gets 404
    assert (
        client.get(
            f"/reports/children/{child_a}/weekly?format=pdf",
            headers=fam_b["parent_headers"],
        ).status_code
        == 404
    )

    # Default consents are REVOKED -> report must note "Paused by child"
    csv_res = client.get(
        f"/reports/children/{child_a}/weekly?format=csv",
        headers=fam_a["parent_headers"],
    )
    assert csv_res.status_code == 200
    assert "text/csv" in csv_res.headers["content-type"]
    assert "Paused by child" in csv_res.text

    # PDF starts with %PDF
    pdf_res = client.get(
        f"/reports/children/{child_a}/weekly?format=pdf",
        headers=fam_a["parent_headers"],
    )
    assert pdf_res.status_code == 200
    assert pdf_res.headers["content-type"] == "application/pdf"
    assert pdf_res.content.startswith(b"%PDF")

    # Formula injection neutralization helper
    assert _csv_safe("=SUM(A1:A2)") == "'=SUM(A1:A2)"
    assert _csv_safe("@cmd") == "'@cmd"
    assert _csv_safe("-100") == "'-100"
    assert _csv_safe("+100") == "'+100"
    assert _csv_safe("normal") == "normal"


def test_weekly_report_top_apps_are_aggregated_and_ranked():
    assert _top_app_totals(
        [
            ("Reader", 10),
            ("Video", 25),
            ("Reader", 15),
            ("Chat", 12),
            ("Zero use", 0),
        ]
    ) == [("Reader", 25), ("Video", 25), ("Chat", 12)]


def test_admin_endpoints_guards_aggregates_and_ai_toggle(
    client: TestClient,
    session: Session,
):
    fam = _create_family(client, "adm")
    admin_headers = _create_admin_headers(session)

    # PARENT and CHILD strictly get 403
    for path in ("/admin/summary", "/admin/logs"):
        assert client.get(path, headers=fam["parent_headers"]).status_code == 403
        assert client.get(path, headers=fam["child_headers"]).status_code == 403
    assert (
        client.put(
            "/admin/ai-service",
            json={"enabled": False},
            headers=fam["parent_headers"],
        ).status_code
        == 403
    )

    # ADMIN summary contains aggregate counts only (zero PII)
    summary_res = client.get("/admin/summary", headers=admin_headers)
    assert summary_res.status_code == 200
    summary = summary_res.json()
    assert summary["total_users"] >= 3
    assert summary["parents_count"] >= 1
    assert summary["children_count"] >= 1
    assert summary["admins_count"] >= 1
    assert summary["families_count"] >= 1
    assert "ai_calls_today" in summary
    assert "ai_service_enabled" in summary
    assert "email" not in summary_res.text.lower()
    assert "rep child" not in summary_res.text.lower()

    # Logs have sanitized metadata only
    logs_res = client.get("/admin/logs?limit=10", headers=admin_headers)
    assert logs_res.status_code == 200
    assert isinstance(logs_res.json(), list)
    for row in logs_res.json():
        assert set(row.keys()) == {"id", "action", "resource", "result", "created_at"}

    # Toggle AI service OFF then ON
    off_res = client.put(
        "/admin/ai-service", json={"enabled": False}, headers=admin_headers
    )
    assert off_res.status_code == 200
    assert off_res.json()["ai_service_enabled"] is False

    on_res = client.put(
        "/admin/ai-service", json={"enabled": True}, headers=admin_headers
    )
    assert on_res.status_code == 200
    assert on_res.json()["ai_service_enabled"] is True
