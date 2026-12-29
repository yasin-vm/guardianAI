from datetime import datetime, time, timedelta, timezone
from typing import Any

import pytest
import httpx
from fastapi.testclient import TestClient
from sqlmodel import Session, select

from app.core.config import settings
from app.db.models import (
    Alert,
    FlaggedNotificationAlert,
    SystemLogAndConfig,
    UsageLog,
    User,
)
from app.routers import ai as ai_router
from app.services.ai_engine import habit_summary_date
from app.services.biomarkers import calculate_digital_biomarkers


def _family(client: TestClient, suffix: str) -> dict[str, Any]:
    parent = client.post(
        "/auth/register",
        json={
            "name": f"Hybrid Parent {suffix}",
            "email": f"hybrid_parent_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "PARENT",
            "family_name": f"Hybrid {suffix}",
        },
    )
    child = client.post(
        "/auth/register",
        json={
            "name": f"Hybrid Child {suffix}",
            "email": f"hybrid_child_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "CHILD",
        },
    )
    assert parent.status_code == 201
    assert child.status_code == 201
    parent_body = parent.json()
    child_body = child.json()
    parent_headers = {"Authorization": f"Bearer {parent_body['access_token']}"}
    child_headers = {"Authorization": f"Bearer {child_body['access_token']}"}
    pairing = client.post(
        "/family/pairing-code", headers=parent_headers
    ).json()["pairing_code"]
    paired = client.post(
        "/family/pair",
        json={"pairing_code": pairing, "device_name": "Hybrid device"},
        headers=child_headers,
    )
    assert paired.status_code == 201
    return {
        "child_id": child_body["user"]["id"],
        "child_name": child_body["user"]["name"],
        "child_email": child_body["user"]["email"],
        "device_id": paired.json()["device_id"],
        "parent_headers": parent_headers,
        "child_headers": child_headers,
    }


def _add_usage(
    session: Session,
    device_id: int,
    day,
    category: str,
    minutes: int,
    hour: int = 16,
) -> None:
    session.add(
        UsageLog(
            device_id=device_id,
            usage_date=day,
            package_name=f"zero-pii-{category}",
            app_name=f"Private {category}",
            category=category,
            duration_mins=minutes,
            recorded_at=datetime.combine(day, time(hour=hour, tzinfo=timezone.utc)),
        )
    )
    session.commit()


def test_isolation_forest_runs_for_enough_history(
    client: TestClient,
    session: Session,
) -> None:
    family = _family(client, "isolation")
    today = habit_summary_date()
    child = session.get(User, family["child_id"])
    assert child is not None
    for offset in range(11, 1, -1):
        day = today - timedelta(days=offset)
        variation = 5 * (offset % 4)
        _add_usage(session, family["device_id"], day, "study", 40 + variation)
        _add_usage(session, family["device_id"], day, "entertainment", 25 + variation)
    _add_usage(session, family["device_id"], today, "study", 10)
    _add_usage(session, family["device_id"], today, "entertainment", 600, hour=23)

    result = calculate_digital_biomarkers(
        session,
        child,
        tz_offset_mins=0,
        now=datetime.now(timezone.utc),
    )
    assert result["detection_method"] == "isolation_forest"
    assert result["anomaly_score"] is not None
    assert result["training_days_used"] >= 10
    assert result["anomaly_detected"] is True


def test_isolation_forest_falls_back_below_ten_days(
    client: TestClient,
    session: Session,
) -> None:
    family = _family(client, "baselinefallback")
    today = habit_summary_date()
    child = session.get(User, family["child_id"])
    assert child is not None
    for offset in range(5, 0, -1):
        _add_usage(
            session,
            family["device_id"],
            today - timedelta(days=offset),
            "study",
            30,
        )
    result = calculate_digital_biomarkers(
        session,
        child,
        tz_offset_mins=0,
        now=datetime.now(timezone.utc),
    )
    assert result["detection_method"] == "statistical_baseline"
    assert result["anomaly_score"] is None


def test_study_plan_gemini_payload_is_zero_pii_and_logged(
    client: TestClient,
    session: Session,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    from app.services import ai_engine

    family = _family(client, "geministudy")
    sent_payloads: list[dict[str, Any]] = []

    class FakeResponse:
        def raise_for_status(self) -> None:
            return None

        def json(self) -> dict[str, Any]:
            return {
                "candidates": [
                    {"content": {"parts": [{"text": "Try one calm 30-minute focus block."}]}}
                ]
            }

    class FakeClient:
        def __init__(self, *, timeout: float) -> None:
            assert timeout == 12.0

        def __enter__(self) -> "FakeClient":
            return self

        def __exit__(self, *_args: object) -> None:
            return None

        def post(self, _url: str, *, headers: dict[str, str], json: dict[str, Any]):
            assert headers["x-goog-api-key"] == "test-key"
            sent_payloads.append(json)
            return FakeResponse()

    monkeypatch.setattr(settings, "gemini_api_key", "test-key")
    monkeypatch.setattr(ai_engine.httpx, "Client", FakeClient)
    response = client.get(
        "/ai/study-plan/my?tz_offset_mins=0",
        headers=family["child_headers"],
    )
    assert response.status_code == 200
    result = response.json()
    assert result["ai_source"] == "gemini"
    assert result["coaching_note"]
    assert sent_payloads
    assert sent_payloads[0]["generationConfig"]["maxOutputTokens"] == 256
    sent_text = str(sent_payloads)
    assert family["child_name"] not in sent_text
    assert family["child_email"] not in sent_text
    assert "task" in sent_text
    assert "study_bucket" in sent_text
    assert "day_mode" in sent_text
    assert "is_weekend" in sent_text

    glassbox = client.get(
        "/ai/glassbox/my",
        headers=family["child_headers"],
    )
    assert glassbox.status_code == 200
    glassbox_text = str(glassbox.json())
    assert family["child_name"] not in glassbox_text
    assert family["child_email"] not in glassbox_text
    assert "day_mode" in glassbox_text
    assert "is_weekend" in glassbox_text


def test_parent_insight_uses_expanded_gemini_output_budget(
    session: Session,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    from app.services import ai_engine

    captured_payloads: list[dict[str, Any]] = []

    class FakeResponse:
        def raise_for_status(self) -> None:
            return None

        def json(self) -> dict[str, Any]:
            return {"candidates": [{"content": {"parts": [{"text": "A balanced day."}]}}]}

    class FakeClient:
        def __init__(self, *, timeout: float) -> None:
            assert timeout == 12.0

        def __enter__(self) -> "FakeClient":
            return self

        def __exit__(self, *_args: object) -> None:
            return None

        def post(self, _url: str, *, headers: dict[str, str], json: dict[str, Any]):
            captured_payloads.append(json)
            return FakeResponse()

    monkeypatch.setattr(ai_engine, "_log_gemini_payload", lambda *_args, **_kwargs: None)
    monkeypatch.setattr(ai_engine.httpx, "Client", FakeClient)

    insight = ai_engine._gemini_parent_insight(
        session,
        30,
        20,
        10,
        80,
        child_user_id=1,
    )

    assert insight == "A balanced day."
    assert captured_payloads[0]["generationConfig"]["maxOutputTokens"] == 256


def test_study_plan_falls_back_without_key(
    client: TestClient,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    monkeypatch.setattr(settings, "gemini_api_key", "")
    family = _family(client, "studyfallback")
    response = client.get(
        "/ai/study-plan/my",
        headers=family["child_headers"],
    )
    assert response.status_code == 200
    assert response.json()["ai_source"] == "rule_fallback"
    assert response.json()["coaching_note"] is None


def test_study_plan_falls_back_on_gemini_error(
    client: TestClient,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    from app.services import ai_engine

    family = _family(client, "studyerror")
    ai_engine._STUDY_PLAN_CACHE.clear()

    class FailingClient:
        def __init__(self, *, timeout: float) -> None:
            assert timeout == 12.0

        def __enter__(self) -> "FailingClient":
            return self

        def __exit__(self, *_args: object) -> None:
            return None

        def post(self, *_args: object, **_kwargs: object):
            raise httpx.TimeoutException("timed out")

    monkeypatch.setattr(settings, "gemini_api_key", "test-key")
    monkeypatch.setattr(ai_engine.httpx, "Client", FailingClient)
    response = client.get(
        "/ai/study-plan/my",
        headers=family["child_headers"],
    )
    assert response.status_code == 200
    assert response.json()["ai_source"] == "rule_fallback"
    assert response.json()["coaching_note"] is None


def test_notification_layer2_requires_scrubbing_and_respects_fallback(
    client: TestClient,
    session: Session,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    from app.services import ai_engine

    family = _family(client, "notificationlayer")
    sent_payloads: list[dict[str, Any]] = []
    consent = client.put(
        "/consent/notification_content",
        json={"status": "GRANTED"},
        headers=family["child_headers"],
    )
    assert consent.status_code == 200

    class FakeResponse:
        def raise_for_status(self) -> None:
            return None

        def json(self) -> dict[str, Any]:
            return {
                "candidates": [
                    {
                        "content": {
                            "parts": [
                                {"text": '{"risk_level":"MEDIUM","risk_label":"ambiguous meetup"}'}
                            ]
                        }
                    }
                ]
            }

    class FakeClient:
        def __init__(self, *, timeout: float) -> None:
            assert timeout == 12.0

        def __enter__(self) -> "FakeClient":
            return self

        def __exit__(self, *_args: object) -> None:
            return None

        def post(self, _url: str, *, headers: dict[str, str], json: dict[str, Any]):
            assert headers["x-goog-api-key"] == "test-key"
            sent_payloads.append(json)
            return FakeResponse()

    monkeypatch.setattr(settings, "gemini_api_key", "test-key")
    monkeypatch.setattr(ai_engine.httpx, "Client", FakeClient)
    response = client.post(
        "/ai/notifications/screen",
        json={
            "source_app": "Chat",
            "raw_text": (
                f"{family['child_name']} can we meet alone and send a photo "
                f"at address {family['child_email']}"
            ),
        },
        headers=family["child_headers"],
    )
    assert response.status_code == 200
    assert response.json()["screening_layer"] == "gemini_layer2"
    assert response.json()["flagged"] is True
    assert sent_payloads[0]["generationConfig"]["maxOutputTokens"] == 160

    gemini_logs = session.exec(
        select(SystemLogAndConfig).where(
            SystemLogAndConfig.event_type == "GEMINI_REQUEST"
        )
    ).all()
    assert gemini_logs
    log_text = " ".join(entry.details or "" for entry in gemini_logs)
    assert family["child_name"] not in log_text
    assert family["child_email"] not in log_text
    assert "meet alone" not in log_text


def test_notification_layer2_falls_back_on_kill_switch_and_failure(
    client: TestClient,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    family = _family(client, "notificationfallback")
    consent = client.put(
        "/consent/notification_content",
        json={"status": "GRANTED"},
        headers=family["child_headers"],
    )
    assert consent.status_code == 200
    monkeypatch.setattr(settings, "gemini_api_key", "")
    response = client.post(
        "/ai/notifications/screen",
        json={"source_app": "Chat", "raw_text": "Can we meet alone later?"},
        headers=family["child_headers"],
    )
    assert response.status_code == 200
    assert response.json()["screening_layer"] == "keyword_rules"


def test_notification_layer2_falls_back_on_gemini_error(
    client: TestClient,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    from app.services import ai_engine

    family = _family(client, "notificationerror")
    consent = client.put(
        "/consent/notification_content",
        json={"status": "GRANTED"},
        headers=family["child_headers"],
    )
    assert consent.status_code == 200

    class FailingClient:
        def __init__(self, *, timeout: float) -> None:
            assert timeout == 12.0

        def __enter__(self) -> "FailingClient":
            return self

        def __exit__(self, *_args: object) -> None:
            return None

        def post(self, *_args: object, **_kwargs: object):
            raise httpx.TimeoutException("timed out")

    monkeypatch.setattr(settings, "gemini_api_key", "test-key")
    monkeypatch.setattr(ai_engine.httpx, "Client", FailingClient)
    response = client.post(
        "/ai/notifications/screen",
        json={"source_app": "Chat", "raw_text": "Can we meet alone later?"},
        headers=family["child_headers"],
    )
    assert response.status_code == 200
    assert response.json()["screening_layer"] == "keyword_rules"


def test_duplicate_notification_screening_creates_one_alert_and_one_push(
    client: TestClient,
    session: Session,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    family = _family(client, "notification-dedupe")
    consent = client.put(
        "/consent/notification_content",
        json={"status": "GRANTED"},
        headers=family["child_headers"],
    )
    assert consent.status_code == 200
    pushed: list[dict[str, Any]] = []

    def record_push(*_args, **kwargs) -> None:
        pushed.append(kwargs)

    monkeypatch.setattr(ai_router, "send_family_notification", record_push)
    payloads = [
        {
            "source_app": "WhatsApp",
            "raw_text": "I will kill you",
        },
        {
            "source_app": "com.whatsapp",
            "raw_text": "  I   WILL KILL YOU  ",
        },
    ]
    responses = [
        client.post(
            "/ai/notifications/screen",
            json=payload,
            headers=family["child_headers"],
        )
        for payload in payloads
    ]

    assert all(response.status_code == 200 for response in responses)
    assert responses[0].json()["flagged"] is True
    assert responses[1].json()["alert_id"] == responses[0].json()["alert_id"]
    assert responses[1].json()["screening_layer"] == "duplicate"
    assert len(pushed) == 1
    assert pushed[0]["extra_data"]["child_id"] == str(family["child_id"])
    assert pushed[0]["notification_tag"] == (
        f"guardian-flagged-{responses[0].json()['alert_id']}"
    )
    assert len(
        session.exec(
            select(FlaggedNotificationAlert).where(
                FlaggedNotificationAlert.child_user_id == family["child_id"]
            )
        ).all()
    ) == 1
    assert len(
        session.exec(
            select(Alert).where(
                Alert.child_user_id == family["child_id"],
                Alert.alert_type == "FLAGGED_NOTIFICATION",
            )
        ).all()
    ) == 1
