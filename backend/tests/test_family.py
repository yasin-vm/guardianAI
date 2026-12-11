from datetime import timedelta

from app.core.config import settings
from app.core.rate_limit import limiter
from app.core.security import create_access_token, hash_password
from app.db.models import Family, User, UserRole, utcnow


def _register_and_headers(
    client, *, name: str, email: str, role: str, family_name: str | None = None
):
    payload = {
        "name": name,
        "email": email,
        "password": "StrongPassword123",
        "role": role,
    }
    if family_name is not None:
        payload["family_name"] = family_name
    res = client.post("/auth/register", json=payload)
    assert res.status_code == 201
    data = res.json()
    return data["user"], {"Authorization": f"Bearer {data['access_token']}"}


def _create_admin_headers(session, *, email: str = "admin_test@example.com"):
    admin = User(
        family_id=None,
        role=UserRole.ADMIN,
        name="Admin",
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


def test_family_creation_pairing_and_multiple_children(client, session):
    _, parent1_headers = _register_and_headers(
        client, name="Parent 1", email="p1@example.com", role="PARENT"
    )
    _, parent2_headers = _register_and_headers(
        client, name="Parent 2", email="p2@example.com", role="PARENT"
    )
    _, child1_headers = _register_and_headers(
        client, name="Child 1", email="c1@example.com", role="CHILD"
    )
    _, child2_headers = _register_and_headers(
        client, name="Child 2", email="c2@example.com", role="CHILD"
    )
    admin_headers = _create_admin_headers(session)

    # Child/Admin cannot create family or generate pairing code
    assert (
        client.post("/family", json={"family_name": "Nope"}, headers=child1_headers).status_code
        == 403
    )
    assert (
        client.post("/family", json={"family_name": "Nope"}, headers=admin_headers).status_code
        == 403
    )
    assert client.post("/family/pairing-code", headers=parent1_headers).status_code == 400

    # Parent 1 creates family
    fam_res = client.post("/family", json={"family_name": "Smiths"}, headers=parent1_headers)
    assert fam_res.status_code == 201
    family_id = fam_res.json()["id"]

    # Cannot create a second family
    assert (
        client.post("/family", json={"family_name": "Other"}, headers=parent1_headers).status_code
        == 400
    )

    # Generate first single-use 6-digit pairing code
    code1 = client.post("/family/pairing-code", headers=parent1_headers).json()["pairing_code"]
    assert len(code1) == 6 and code1.isdigit()

    # Wrong role restrictions on pair / get
    assert (
        client.post(
            "/family/pair",
            json={"pairing_code": code1, "device_name": "Phone"},
            headers=parent2_headers,
        ).status_code
        == 403
    )
    assert client.get("/family", headers=admin_headers).status_code == 403

    # Child 1 redeems first code; Parent generates second code for Child 2
    pair1 = client.post(
        "/family/pair",
        json={"pairing_code": code1, "device_name": "Pixel 8", "os_type": "android"},
        headers=child1_headers,
    )
    assert pair1.status_code == 201
    assert pair1.json()["family_id"] == family_id

    code2 = client.post("/family/pairing-code", headers=parent1_headers).json()["pairing_code"]
    pair2 = client.post(
        "/family/pair",
        json={"pairing_code": code2, "device_name": "Galaxy A54"},
        headers=child2_headers,
    )
    assert pair2.status_code == 201

    details = client.get("/family", headers=parent1_headers)
    assert details.status_code == 200
    body = details.json()
    assert len(body["members"]) == 3
    assert len(body["devices"]) == 2


def test_family_join_route_does_not_exist(client):
    _, parent_headers = _register_and_headers(
        client, name="Parent", email="nojoin_p@example.com", role="PARENT"
    )
    res = client.post(
        "/family/join", json={"pairing_code": "123456"}, headers=parent_headers
    )
    assert res.status_code == 404
    schema = client.get("/openapi.json").json()
    assert "/family/join" not in schema["paths"]


def test_pairing_code_single_use_and_cleared_after_redemption(client, session):
    parent, parent_headers = _register_and_headers(
        client,
        name="Parent",
        email="single_p@example.com",
        role="PARENT",
        family_name="SingleUse",
    )
    _, child1_headers = _register_and_headers(
        client, name="Child1", email="single_c1@example.com", role="CHILD"
    )
    _, child2_headers = _register_and_headers(
        client, name="Child2", email="single_c2@example.com", role="CHILD"
    )

    code = client.post("/family/pairing-code", headers=parent_headers).json()["pairing_code"]

    first = client.post(
        "/family/pair",
        json={"pairing_code": code, "device_name": "Device 1"},
        headers=child1_headers,
    )
    assert first.status_code == 201

    # Code is cleared in DB after redemption
    family = session.get(Family, parent["family_id"])
    assert family is not None
    assert family.pairing_code is None
    assert family.pairing_expires_at is None

    # Reusing the same code is rejected
    reuse = client.post(
        "/family/pair",
        json={"pairing_code": code, "device_name": "Device 2"},
        headers=child2_headers,
    )
    assert reuse.status_code == 400


def test_expired_and_invalid_pairing_code_rejected(client, session):
    parent, parent_headers = _register_and_headers(
        client,
        name="Parent",
        email="exp_p@example.com",
        role="PARENT",
        family_name="Expired Family",
    )
    _, child_headers = _register_and_headers(
        client, name="Child", email="exp_c@example.com", role="CHILD"
    )

    code = client.post("/family/pairing-code", headers=parent_headers).json()["pairing_code"]

    # Force expiration in DB
    family = session.get(Family, parent["family_id"])
    assert family is not None
    family.pairing_expires_at = utcnow() - timedelta(minutes=1)
    session.add(family)
    session.commit()

    expired_res = client.post(
        "/family/pair",
        json={"pairing_code": code, "device_name": "Child Phone"},
        headers=child_headers,
    )
    assert expired_res.status_code == 400

    wrong_code_res = client.post(
        "/family/pair",
        json={"pairing_code": "000000", "device_name": "Child Phone"},
        headers=child_headers,
    )
    assert wrong_code_res.status_code == 400


def test_pairing_lockout_after_repeated_wrong_codes(client):
    _, parent_headers = _register_and_headers(
        client,
        name="Parent",
        email="lock_p@example.com",
        role="PARENT",
        family_name="Lockout Family",
    )
    _, child_headers = _register_and_headers(
        client, name="Child", email="lock_c@example.com", role="CHILD"
    )
    valid_code = client.post("/family/pairing-code", headers=parent_headers).json()[
        "pairing_code"
    ]

    for _ in range(settings.pairing_lockout_max_attempts):
        res = client.post(
            "/family/pair",
            json={"pairing_code": "000000", "device_name": "Child Phone"},
            headers=child_headers,
        )
        assert res.status_code == 400

    # Once locked out, even the real valid code is rejected with 429
    locked = client.post(
        "/family/pair",
        json={"pairing_code": valid_code, "device_name": "Child Phone"},
        headers=child_headers,
    )
    assert locked.status_code == 429


def test_pairing_rate_limit_per_user_and_per_ip(client, monkeypatch):
    monkeypatch.setattr(settings, "pair_rate_limit", "3/minute")

    _, child1_headers = _register_and_headers(
        client, name="RL Child1", email="rl_c1@example.com", role="CHILD"
    )
    _, child2_headers = _register_and_headers(
        client, name="RL Child2", email="rl_c2@example.com", role="CHILD"
    )
    _, child3_headers = _register_and_headers(
        client, name="RL Child3", email="rl_c3@example.com", role="CHILD"
    )

    # Per-user rate limit triggers on 4th request (< 5 lockout threshold)
    for _ in range(3):
        assert (
            client.post(
                "/family/pair",
                json={"pairing_code": "000000", "device_name": "Phone"},
                headers=child1_headers,
            ).status_code
            == 400
        )
    assert (
        client.post(
            "/family/pair",
            json={"pairing_code": "000000", "device_name": "Phone"},
            headers=child1_headers,
        ).status_code
        == 429
    )

    # Reset limiter and verify per-IP limit across distinct users
    limiter.reset()
    for headers in [child1_headers, child2_headers, child3_headers]:
        assert (
            client.post(
                "/family/pair",
                json={"pairing_code": "000000", "device_name": "Phone"},
                headers=headers,
            ).status_code
            == 400
        )
    # 4th request from same IP with a different user still hits IP limit
    _, child4_headers = _register_and_headers(
        client, name="RL Child4", email="rl_c4@example.com", role="CHILD"
    )
    assert (
        client.post(
            "/family/pair",
            json={"pairing_code": "000000", "device_name": "Phone"},
            headers=child4_headers,
        ).status_code
        == 429
    )
