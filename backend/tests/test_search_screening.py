from typing import Any

from fastapi.testclient import TestClient
from sqlmodel import Session, select

from app.db.models import Alert, FlaggedContentLog


def _create_family(client: TestClient, suffix: str) -> dict[str, Any]:
    parent_res = client.post(
        "/auth/register",
        json={
            "name": f"Search Parent {suffix}",
            "email": f"search_parent_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "PARENT",
            "family_name": f"Search Family {suffix}",
        },
    )
    child_res = client.post(
        "/auth/register",
        json={
            "name": f"Search Child {suffix}",
            "email": f"search_child_{suffix}@example.com",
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
        json={"pairing_code": pairing_code, "device_name": "Search test phone"},
        headers=child_headers,
    )
    assert paired.status_code == 201
    return {
        "parent_headers": parent_headers,
        "child_headers": child_headers,
        "child_id": child_res.json()["user"]["id"],
    }


def _grant_flagged_searches(client: TestClient, child_headers: dict[str, str]) -> None:
    res = client.put(
        "/consent/flagged_searches",
        json={"status": "GRANTED"},
        headers=child_headers,
    )
    assert res.status_code == 200


def test_search_screening_requires_consent_revoked_returns_403(
    client: TestClient,
    session: Session,
):
    fam = _create_family(client, "revoked")
    res = client.post(
        "/ai/searches/screen",
        json={"source_app": "com.android.chrome", "raw_query": "online casino"},
        headers=fam["child_headers"],
    )
    assert res.status_code == 403
    assert session.exec(select(FlaggedContentLog)).all() == []
    assert session.exec(select(Alert)).all() == []


def test_clean_query_persists_nothing(client: TestClient, session: Session):
    fam = _create_family(client, "clean")
    _grant_flagged_searches(client, fam["child_headers"])

    res = client.post(
        "/ai/searches/screen",
        json={"source_app": "com.android.chrome", "raw_query": "photosynthesis diagram"},
        headers=fam["child_headers"],
    )
    assert res.status_code == 200
    assert res.json()["flagged"] is False
    assert session.exec(select(FlaggedContentLog)).all() == []
    assert session.exec(select(Alert)).all() == []


def test_risky_query_flags_and_scrubs_pii(client: TestClient, session: Session):
    fam = _create_family(client, "risky")
    _grant_flagged_searches(client, fam["child_headers"])

    res = client.post(
        "/ai/searches/screen",
        json={
            "source_app": "com.google.android.youtube",
            "raw_query": "online casino test@example.com 9876543210",
        },
        headers=fam["child_headers"],
    )
    assert res.status_code == 200
    data = res.json()
    assert data["flagged"] is True
    assert data["risk_label"] == "gambling"
    assert data["severity"] == "MEDIUM"

    logs = session.exec(select(FlaggedContentLog)).all()
    assert len(logs) == 1
    assert "test@example.com" not in logs[0].snippet
    assert "9876543210" not in logs[0].snippet
    assert logs[0].risk_label == "gambling"

    alerts = session.exec(
        select(Alert).where(Alert.alert_type == "FLAGGED_SEARCH")
    ).all()
    assert len(alerts) == 1
    assert "online casino" in alerts[0].message
    assert "test@example.com" not in alerts[0].message
    assert "9876543210" not in alerts[0].message
