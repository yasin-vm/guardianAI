import pytest
from fastapi.testclient import TestClient

from app.core.config import settings
from app.db.models import RefreshToken, UserRole
from app.main import app
from app.scripts import create_admin
from sqlmodel import select


def _register(
    client,
    *,
    name: str,
    email: str,
    password: str,
    role: str,
    family_name: str | None = None,
):
    payload = {"name": name, "email": email, "password": password, "role": role}
    if family_name is not None:
        payload["family_name"] = family_name
    return client.post("/auth/register", json=payload)


def test_register_parent_child_admin_and_me(client, session, monkeypatch):
    parent_res = _register(
        client,
        name="Parent One",
        email="Parent@Example.com",
        password="StrongPassword123",
        role="PARENT",
        family_name="Care Family",
    )
    assert parent_res.status_code == 201
    parent_data = parent_res.json()
    assert parent_data["token_type"] == "bearer"
    assert parent_data["user"]["email"] == "parent@example.com"
    assert parent_data["user"]["role"] == "PARENT"
    assert parent_data["user"]["family_id"] is not None

    me_res = client.get(
        "/auth/me", headers={"Authorization": f"Bearer {parent_data['access_token']}"}
    )
    assert me_res.status_code == 200
    assert me_res.json()["email"] == "parent@example.com"

    child_res = _register(
        client,
        name="Child One",
        email="child@example.com",
        password="ChildPassword123",
        role="CHILD",
    )
    assert child_res.status_code == 201
    assert child_res.json()["user"]["family_id"] is None

    # Public registration must reject ADMIN
    admin_reg = _register(
        client,
        name="Admin One",
        email="admin@example.com",
        password="AdminPassword123",
        role="ADMIN",
    )
    assert admin_reg.status_code == 403

    # ADMIN accounts are created only via the interactive CLI script
    inputs = iter(["Admin One", "admin@example.com"])
    passwords = iter(["AdminPassword123", "AdminPassword123"])
    monkeypatch.setattr("builtins.input", lambda _prompt="": next(inputs))
    monkeypatch.setattr("getpass.getpass", lambda _prompt="": next(passwords))
    admin_user = create_admin.create_admin_interactive(session)
    assert admin_user.role == UserRole.ADMIN
    assert admin_user.email == "admin@example.com"
    assert create_admin.main(["--password", "nope"]) == 2

    admin_login = client.post(
        "/auth/login",
        json={"email": "admin@example.com", "password": "AdminPassword123"},
    )
    assert admin_login.status_code == 200
    assert admin_login.json()["user"]["role"] == "ADMIN"


def test_register_duplicate_email_and_validation_errors(client):
    res1 = _register(
        client,
        name="P1",
        email="dup@example.com",
        password="StrongPassword123",
        role="PARENT",
    )
    assert res1.status_code == 201

    res2 = _register(
        client,
        name="P2",
        email="DUP@example.com",
        password="StrongPassword123",
        role="PARENT",
    )
    assert res2.status_code == 409

    bad_child = _register(
        client,
        name="Child",
        email="child_fam@example.com",
        password="StrongPassword123",
        role="CHILD",
        family_name="Invalid",
    )
    assert bad_child.status_code == 400


def test_password_minimum_length_10(client):
    too_short = _register(
        client,
        name="Short",
        email="short9@example.com",
        password="123456789",
        role="CHILD",
    )
    assert too_short.status_code == 422

    exact_min = _register(
        client,
        name="Exact",
        email="exact10@example.com",
        password="1234567890",
        role="CHILD",
    )
    assert exact_min.status_code == 201


def test_login_refresh_rotation_and_logout(client):
    _register(
        client,
        name="User",
        email="user@example.com",
        password="StrongPassword123",
        role="PARENT",
    )

    bad_login = client.post(
        "/auth/login", json={"email": "user@example.com", "password": "wrong"}
    )
    assert bad_login.status_code == 401

    login_res = client.post(
        "/auth/login",
        json={"email": "user@example.com", "password": "StrongPassword123"},
    )
    assert login_res.status_code == 200
    tokens = login_res.json()

    # Refresh token cannot be used as bearer access token
    wrong_token_use = client.get(
        "/auth/me", headers={"Authorization": f"Bearer {tokens['refresh_token']}"}
    )
    assert wrong_token_use.status_code == 401

    # Unauthenticated /auth/me fails
    assert client.get("/auth/me").status_code == 401

    # Refresh rotates token
    ref_res = client.post("/auth/refresh", json={"refresh_token": tokens["refresh_token"]})
    assert ref_res.status_code == 200
    new_tokens = ref_res.json()
    assert new_tokens["refresh_token"] != tokens["refresh_token"]

    # Logout revokes current refresh token
    logout_res = client.post(
        "/auth/logout",
        json={"refresh_token": new_tokens["refresh_token"]},
        headers={"Authorization": f"Bearer {new_tokens['access_token']}"},
    )
    assert logout_res.status_code == 200
    assert (
        client.post(
            "/auth/refresh", json={"refresh_token": new_tokens["refresh_token"]}
        ).status_code
        == 401
    )


def test_refresh_token_reuse_revokes_all_user_tokens(client, session):
    reg = _register(
        client,
        name="ReuseUser",
        email="reuse@example.com",
        password="StrongPassword123",
        role="PARENT",
    )
    user_id = reg.json()["user"]["id"]
    first_refresh = reg.json()["refresh_token"]

    rotated = client.post("/auth/refresh", json={"refresh_token": first_refresh})
    assert rotated.status_code == 200
    newest_refresh = rotated.json()["refresh_token"]

    # Reusing already-rotated token triggers family-wide revocation
    reuse = client.post("/auth/refresh", json={"refresh_token": first_refresh})
    assert reuse.status_code == 401

    # Newest valid token stops working immediately afterwards
    newest_after_reuse = client.post(
        "/auth/refresh", json={"refresh_token": newest_refresh}
    )
    assert newest_after_reuse.status_code == 401

    stored_tokens = session.exec(
        select(RefreshToken).where(RefreshToken.user_id == user_id)
    ).all()
    assert len(stored_tokens) == 2
    assert all(tok.revoked_at is not None for tok in stored_tokens)


def test_login_rate_limit(client):
    _register(
        client,
        name="RateUser",
        email="rate@example.com",
        password="StrongPassword123",
        role="PARENT",
    )
    for _ in range(5):
        res = client.post(
            "/auth/login", json={"email": "rate@example.com", "password": "wrong"}
        )
        assert res.status_code == 401

    blocked = client.post(
        "/auth/login", json={"email": "rate@example.com", "password": "wrong"}
    )
    assert blocked.status_code == 429


def test_startup_refuses_insecure_secret_key_outside_dev_or_test(monkeypatch):
    monkeypatch.setattr(settings, "environment", "production")
    monkeypatch.setattr(settings, "secret_key", "change-me")
    with pytest.raises(RuntimeError):
        with TestClient(app):
            pass

    monkeypatch.setattr(settings, "environment", "staging")
    monkeypatch.setattr(settings, "secret_key", "short-key-under-32-chars")
    with pytest.raises(RuntimeError):
        with TestClient(app):
            pass

    monkeypatch.setattr(settings, "environment", "production")
    monkeypatch.setattr(settings, "secret_key", "a" * 32)
    with TestClient(app) as ok_client:
        assert ok_client.get("/health").status_code == 200
