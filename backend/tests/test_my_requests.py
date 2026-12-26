from typing import Any

from fastapi.testclient import TestClient
from sqlmodel import Session

from app.core.security import create_access_token
from app.db.models import User, UserRole


def _family(client: TestClient, suffix: str) -> dict[str, Any]:
    parent_response = client.post(
        "/auth/register",
        json={
            "name": f"Request Parent {suffix}",
            "email": f"request_parent_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "PARENT",
            "family_name": f"Request Family {suffix}",
        },
    )
    child_response = client.post(
        "/auth/register",
        json={
            "name": f"Request Child {suffix}",
            "email": f"request_child_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "CHILD",
        },
    )
    assert parent_response.status_code == 201
    assert child_response.status_code == 201
    parent = parent_response.json()
    child = child_response.json()
    parent_headers = {"Authorization": f"Bearer {parent['access_token']}"}
    child_headers = {"Authorization": f"Bearer {child['access_token']}"}
    pairing_code = client.post(
        "/family/pairing-code",
        headers=parent_headers,
    ).json()["pairing_code"]
    paired = client.post(
        "/family/pair",
        json={"pairing_code": pairing_code, "device_name": "Request test device"},
        headers=child_headers,
    )
    assert paired.status_code == 201
    return {
        "parent_headers": parent_headers,
        "child_headers": child_headers,
    }


def _admin_headers(session: Session) -> dict[str, str]:
    admin = User(
        role=UserRole.ADMIN,
        name="Request Admin",
        email="request-admin@example.com",
        password_hash="not-used",
    )
    session.add(admin)
    session.commit()
    session.refresh(admin)
    assert admin.id is not None
    token = create_access_token(
        user_id=admin.id,
        role=admin.role,
        family_id=admin.family_id,
    )
    return {"Authorization": f"Bearer {token}"}


def test_child_reads_only_own_requests_and_parent_admin_are_forbidden(
    client: TestClient,
    session: Session,
) -> None:
    first_family = _family(client, "first")
    second_family = _family(client, "second")
    for headers, app_name in (
        (first_family["child_headers"], "First app"),
        (second_family["child_headers"], "Second app"),
    ):
        created = client.post(
            "/requests/extra-time",
            json={
                "app_name": app_name,
                "package_name": f"example.{app_name.split()[0].lower()}",
                "requested_mins": 15,
            },
            headers=headers,
        )
        assert created.status_code == 201, created.text

    response = client.get("/requests/my", headers=first_family["child_headers"])
    assert response.status_code == 200, response.text
    assert [item["app_name"] for item in response.json()] == ["First app"]

    for headers in (
        first_family["parent_headers"],
        _admin_headers(session),
    ):
        forbidden = client.get("/requests/my", headers=headers)
        assert forbidden.status_code == 403
