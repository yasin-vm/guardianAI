from typing import Any

import pytest
from fastapi.testclient import TestClient
from sqlmodel import Session, select

from app.core.config import settings
from app.db.models import Device, UsageLog, utcnow
from app.routers import ai as ai_router


@pytest.mark.parametrize("question", ["hi", "hello"])
def test_parent_ai_greetings_return_one_short_sentence_without_gemini(
    client: TestClient,
    monkeypatch,
    question: str,
) -> None:
    family = _create_family(client, f"greeting-{question}")

    def unexpected_gemini_client(*_args, **_kwargs):
        raise AssertionError("greetings should not call Gemini")

    monkeypatch.setattr(settings, "gemini_api_key", "test-gemini-key")
    monkeypatch.setattr(ai_router, "is_ai_engine_enabled", lambda _session: True)
    monkeypatch.setattr(ai_router.httpx, "Client", unexpected_gemini_client)
    response = client.post(
        "/ai/parent/ask",
        json={
            "child_user_id": family["child_id"],
            "question": question,
            "mode": "CUSTOM",
        },
        headers=family["parent_headers"],
    )

    assert response.status_code == 200
    answer = response.json()["answer"]
    assert answer
    assert sum(answer.count(mark) for mark in ".!?") == 1
    assert response.json()["source"] == "fallback"


def _create_family(client: TestClient, suffix: str) -> dict[str, Any]:
    parent_res = client.post(
        "/auth/register",
        json={
            "name": f"Ai Parent {suffix}",
            "email": f"ai_parent_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "PARENT",
            "family_name": f"Ai Family {suffix}",
        },
    )
    child_res = client.post(
        "/auth/register",
        json={
            "name": f"Ai Child {suffix}",
            "email": f"ai_child_{suffix}@example.com",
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
        json={"pairing_code": pairing_code, "device_name": "AI test phone"},
        headers=child_headers,
    )
    assert paired.status_code == 201
    return {
        "parent_headers": parent_headers,
        "child_headers": child_headers,
        "child_id": child_res.json()["user"]["id"],
    }


def test_parent_ai_ask_role_and_cross_family_guards(client: TestClient):
    fam_a = _create_family(client, "a")
    fam_b = _create_family(client, "b")

    # Child cannot call parent endpoint
    child_res = client.post(
        "/ai/parent/ask",
        json={"child_user_id": fam_a["child_id"], "mode": "HABIT_INSIGHT"},
        headers=fam_a["child_headers"],
    )
    assert child_res.status_code == 403

    # Cross-family parent gets 404
    cross_res = client.post(
        "/ai/parent/ask",
        json={"child_user_id": fam_a["child_id"], "mode": "HABIT_INSIGHT"},
        headers=fam_b["parent_headers"],
    )
    assert cross_res.status_code == 404


def test_parent_ai_ask_mocked_gemini_and_fallback(client: TestClient, monkeypatch):
    fam = _create_family(client, "ok")

    # Fallback when no Gemini key is configured
    monkeypatch.setattr(settings, "gemini_api_key", "")
    fallback_res = client.post(
        "/ai/parent/ask",
        json={
            "child_user_id": fam["child_id"],
            "question": "How is balance today?",
            "mode": "SUGGESTIONS",
        },
        headers=fam["parent_headers"],
    )
    assert fallback_res.status_code == 200
    fb = fallback_res.json()
    assert fb["source"] == "fallback"
    assert fb["mode"] == "SUGGESTIONS"
    assert fb["answer"]
    assert fb["generated_at"]

    # Mocked Gemini response
    class _FakeResp:
        def raise_for_status(self):
            return None

        def json(self):
            return {
                "candidates": [
                    {
                        "content": {
                            "parts": [
                                {"text": "Screen balance looks steady. Keep a calm bedtime routine."}
                            ]
                        }
                    }
                ]
            }

    class _FakeClient:
        def __init__(self, *args, **kwargs):
            pass

        def __enter__(self):
            return self

        def __exit__(self, *args):
            return False

        def post(self, *args, **kwargs):
            return _FakeResp()

    monkeypatch.setattr(settings, "gemini_api_key", "fake-test-key")
    monkeypatch.setattr(ai_router.httpx, "Client", _FakeClient)
    gem_res = client.post(
        "/ai/parent/ask",
        json={
            "child_user_id": fam["child_id"],
            "question": "Any tips for evening focus?",
            "mode": "CUSTOM",
        },
        headers=fam["parent_headers"],
    )
    assert gem_res.status_code == 200
    data = gem_res.json()
    assert data["source"] == "gemini"
    assert data["mode"] == "CUSTOM"
    assert "Screen balance looks steady" in data["answer"]
    assert data["generated_at"]


def test_parent_ai_ask_with_usage_consent_and_real_usage_log(
    client: TestClient,
    session: Session,
    monkeypatch,
):
    fam = _create_family(client, "usage")
    child_id = fam["child_id"]

    # Grant usage_summary consent
    consent_res = client.put(
        "/consent/usage_summary",
        json={"status": "GRANTED"},
        headers=fam["child_headers"],
    )
    assert consent_res.status_code == 200

    # Insert a real UsageLog row on the paired device
    device = session.exec(
        select(Device).where(Device.child_user_id == child_id)
    ).first()
    assert device is not None and device.id is not None
    now = utcnow()
    session.add(
        UsageLog(
            device_id=device.id,
            usage_date=now.date(),
            app_name="Khan Academy",
            package_name="org.khanacademy.android",
            category="study",
            duration_mins=45,
            launch_count=3,
            recorded_at=now,
        )
    )
    session.commit()

    monkeypatch.setattr(settings, "gemini_api_key", "")
    res = client.post(
        "/ai/parent/ask",
        json={
            "child_user_id": child_id,
            "question": "How is focus today?",
            "mode": "BIOMARKERS",
        },
        headers=fam["parent_headers"],
    )
    assert res.status_code == 200
    body = res.json()
    assert body["mode"] == "BIOMARKERS"
    assert body["source"] == "fallback"
    assert "risk score" in body["answer"].lower()
