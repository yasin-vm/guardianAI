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
    NotificationSeverity,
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
                f"{family['child_name']} can we meet alone after school and send a private photo "
                f"at address {family['child_email']}"
            ),
        },
        headers=family["child_headers"],
    )
    assert response.status_code == 200
    assert response.json()["screening_layer"] == "gemini_layer2"
    assert response.json()["flagged"] is True
    assert sent_payloads[0]["generationConfig"]["maxOutputTokens"] == 160
    prompt = sent_payloads[0]["contents"][0]["parts"][0]["text"].casefold()
    assert "friendly" in prompt
    assert "bullying" in prompt
    assert "grooming" in prompt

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


def test_gray_zone_teasing_cue_is_sent_to_gemini_for_context(
    client: TestClient,
    session: Session,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    from app.services import ai_engine

    family = _family(client, "grayzone")
    consent = client.put(
        "/consent/notification_content",
        json={"status": "GRANTED"},
        headers=family["child_headers"],
    )
    assert consent.status_code == 200
    payloads: list[dict[str, Any]] = []

    class FakeResponse:
        def raise_for_status(self) -> None:
            return None

        def json(self) -> dict[str, Any]:
            return {
                "candidates": [
                    {"content": {"parts": [{"text": '{"risk_level":"SAFE","risk_label":"teasing"}'}]}}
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
            payloads.append(json)
            return FakeResponse()

    monkeypatch.setattr(settings, "gemini_api_key", "test-key")
    monkeypatch.setattr(ai_engine.httpx, "Client", FakeClient)
    response = client.post(
        "/ai/notifications/screen",
        json={
            "source_app": "Chat",
            "raw_text": "That was a normal message with no cue words.",
            "ml_tier": "gray",
        },
        headers=family["child_headers"],
    )
    assert response.status_code == 200
    assert response.json()["flagged"] is False
    assert response.json()["screening_layer"] == "gemini_layer2"
    assert payloads


@pytest.mark.parametrize(
    ("suffix", "message"),
    [
        ("meeting", "meeting at 10am"),
        ("sendnotes", "send notes"),
        ("timestamp", "8:55 am"),
        ("unread", "105 unread messages"),
        ("admins", "Only admins can send messages"),
        ("todaytime", "Today, 4:17 pm"),
    ],
)
def test_benign_college_notifications_do_not_escalate_or_alert(
    client: TestClient,
    session: Session,
    monkeypatch: pytest.MonkeyPatch,
    suffix: str,
    message: str,
) -> None:
    from app.services import ai_engine

    family = _family(client, f"college-{suffix}")
    consent = client.put(
        "/consent/notification_content",
        json={"status": "GRANTED"},
        headers=family["child_headers"],
    )
    assert consent.status_code == 200
    pushed: list[dict[str, Any]] = []
    monkeypatch.setattr(ai_router, "send_family_notification", lambda *_args, **kwargs: pushed.append(kwargs))
    monkeypatch.setattr(settings, "gemini_api_key", "test-key")

    def unexpected_gemini(*_args: object, **_kwargs: object):
        pytest.fail("Benign college messages must not escalate to Gemini")

    monkeypatch.setattr(ai_engine, "_gemini_notification_layer2", unexpected_gemini)
    response = client.post(
        "/ai/notifications/screen",
        json={"source_app": "College", "raw_text": message},
        headers=family["child_headers"],
    )

    assert response.status_code == 200
    assert response.json()["flagged"] is False
    assert response.json()["screening_layer"] in {"keyword_rules", "ui_chrome"}
    assert pushed == []
    assert session.exec(
        select(FlaggedNotificationAlert).where(
            FlaggedNotificationAlert.child_user_id == family["child_id"]
        )
    ).all() == []
    assert session.exec(
        select(Alert).where(
            Alert.child_user_id == family["child_id"],
            Alert.alert_type == "FLAGGED_NOTIFICATION",
        )
    ).all() == []


def test_low_notification_is_saved_quietly_without_parent_alert_or_push(
    client: TestClient,
    session: Session,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    family = _family(client, "quietlow")
    consent = client.put(
        "/consent/notification_content",
        json={"status": "GRANTED"},
        headers=family["child_headers"],
    )
    assert consent.status_code == 200
    pushed: list[dict[str, Any]] = []
    monkeypatch.setattr(ai_router, "send_family_notification", lambda *_args, **kwargs: pushed.append(kwargs))
    monkeypatch.setattr(settings, "gemini_api_key", "")

    response = client.post(
        "/ai/notifications/screen",
        json={"source_app": "College", "raw_text": "shut up"},
        headers=family["child_headers"],
    )

    assert response.status_code == 200
    assert response.json()["flagged"] is True
    assert response.json()["severity"] == "LOW"
    flagged = session.exec(
        select(FlaggedNotificationAlert).where(
            FlaggedNotificationAlert.child_user_id == family["child_id"]
        )
    ).all()
    assert len(flagged) == 1
    assert flagged[0].severity.value == "LOW"
    assert session.exec(
        select(Alert).where(
            Alert.child_user_id == family["child_id"],
            Alert.alert_type == "FLAGGED_NOTIFICATION",
        )
    ).all() == []
    assert pushed == []


@pytest.mark.parametrize(
    ("suffix", "message", "severity", "alert_severity"),
    [
        ("medium", "I will hurt you", "MEDIUM", "WARNING"),
        ("high", "I will kill you", "HIGH", "CRITICAL"),
        ("kidnap", "I will kidnap you", "HIGH", "CRITICAL"),
    ],
)
def test_medium_and_high_notifications_still_create_alert_and_push(
    client: TestClient,
    session: Session,
    monkeypatch: pytest.MonkeyPatch,
    suffix: str,
    message: str,
    severity: str,
    alert_severity: str,
) -> None:
    family = _family(client, f"push-{suffix}")
    consent = client.put(
        "/consent/notification_content",
        json={"status": "GRANTED"},
        headers=family["child_headers"],
    )
    assert consent.status_code == 200
    pushed: list[dict[str, Any]] = []
    monkeypatch.setattr(ai_router, "send_family_notification", lambda *_args, **kwargs: pushed.append(kwargs))
    monkeypatch.setattr(settings, "gemini_api_key", "")

    response = client.post(
        "/ai/notifications/screen",
        json={"source_app": "College", "raw_text": message},
        headers=family["child_headers"],
    )

    assert response.status_code == 200
    assert response.json()["severity"] == severity
    flagged = session.exec(
        select(FlaggedNotificationAlert).where(
            FlaggedNotificationAlert.child_user_id == family["child_id"]
        )
    ).one()
    parent_alert = session.exec(
        select(Alert).where(
            Alert.child_user_id == family["child_id"],
            Alert.alert_type == "FLAGGED_NOTIFICATION",
        )
    ).one()
    assert parent_alert.severity.value == alert_severity
    if suffix == "kidnap":
        assert flagged.category == "violence_threat"
    assert len(pushed) == 1
    assert pushed[0]["extra_data"]["severity"] == severity
    assert pushed[0]["extra_data"]["category"] == flagged.category


@pytest.mark.parametrize(
    "preview",
    [
        "An unseen high-confidence model match.",
        "8:55 am",
        "105 unread messages",
        "Only admins can send messages",
        "Today, 3:59 pm",
        "ഇന്ന് രാത്രി മലയാളം റേഡിയോ വാർത്താ സംപ്രേഷണം കേൾക്കാം",
    ],
)
def test_unverified_on_device_high_risk_is_not_saved_or_pushed(
    client: TestClient,
    session: Session,
    monkeypatch: pytest.MonkeyPatch,
    preview: str,
) -> None:
    suffix = f"ondevicehigh{len(preview)}"
    family = _family(client, suffix)
    consent = client.put(
        "/consent/notification_content",
        json={"status": "GRANTED"},
        headers=family["child_headers"],
    )
    assert consent.status_code == 200
    pushed: list[dict[str, Any]] = []
    monkeypatch.setattr(ai_router, "send_family_notification", lambda *_args, **kwargs: pushed.append(kwargs))
    monkeypatch.setattr(settings, "gemini_api_key", "")
    response = client.post(
        "/ai/notifications/screen",
        json={
            "source_app": "Chat",
            "raw_text": preview,
            "ml_tier": "high",
        },
        headers=family["child_headers"],
    )

    assert response.status_code == 200
    assert response.json()["flagged"] is False
    assert pushed == []
    assert session.exec(
        select(FlaggedNotificationAlert).where(
            FlaggedNotificationAlert.child_user_id == family["child_id"]
        )
    ).all() == []
    assert session.exec(
        select(Alert).where(
            Alert.child_user_id == family["child_id"],
            Alert.alert_type == "FLAGGED_NOTIFICATION",
        )
    ).all() == []


@pytest.mark.parametrize(
    ("severity", "category", "expected_flagged"),
    [
        (NotificationSeverity.LOW, "safe", False),
        (NotificationSeverity.HIGH, "verified_harm", True),
        (NotificationSeverity.LOW, "Threatening Language", True),
    ],
)
def test_unmatched_on_device_high_requires_gemini_verification(
    client: TestClient,
    session: Session,
    monkeypatch: pytest.MonkeyPatch,
    severity: NotificationSeverity,
    category: str,
    expected_flagged: bool,
) -> None:
    from app.services import ai_engine

    family = _family(client, f"geminiverify{severity.value.lower()}")
    consent = client.put(
        "/consent/notification_content",
        json={"status": "GRANTED"},
        headers=family["child_headers"],
    )
    assert consent.status_code == 200
    pushed: list[dict[str, Any]] = []
    monkeypatch.setattr(ai_router, "send_family_notification", lambda *_args, **kwargs: pushed.append(kwargs))
    monkeypatch.setattr(settings, "gemini_api_key", "test-key")
    monkeypatch.setattr(
        ai_engine,
        "_gemini_notification_layer2",
        lambda *_args, **_kwargs: (severity, category, 0.9),
    )

    response = client.post(
        "/ai/notifications/screen",
        json={
            "source_app": "Chat",
            "raw_text": "An unmatched model suggestion for review.",
            "ml_tier": "high",
        },
        headers=family["child_headers"],
    )

    assert response.status_code == 200
    assert response.json()["flagged"] is expected_flagged
    if expected_flagged:
        assert response.json()["severity"] == "HIGH"
        assert response.json()["screening_layer"] == "gemini_layer2"
        assert len(pushed) == 1
        assert pushed[0]["extra_data"]["severity"] == "HIGH"
        assert session.exec(
            select(Alert).where(
                Alert.child_user_id == family["child_id"],
                Alert.alert_type == "FLAGGED_NOTIFICATION",
            )
        ).one().severity.value == "CRITICAL"
    else:
        assert pushed == []
        assert session.exec(
            select(FlaggedNotificationAlert).where(
                FlaggedNotificationAlert.child_user_id == family["child_id"]
            )
        ).all() == []


def test_search_safety_flags_murder_keyword(
    client: TestClient,
    session: Session,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    family = _family(client, "murdersearch")
    consent = client.put(
        "/consent/flagged_searches",
        json={"status": "GRANTED"},
        headers=family["child_headers"],
    )
    assert consent.status_code == 200
    monkeypatch.setattr(settings, "gemini_api_key", "")

    response = client.post(
        "/ai/searches/screen",
        json={
            "source_app": "com.google.android.googlequicksearchbox",
            "raw_query": "murder",
        },
        headers=family["child_headers"],
    )

    assert response.status_code == 200
    assert response.json()["flagged"] is True
    assert response.json()["risk_label"] == "violence"
    assert response.json()["severity"] == "HIGH"


def test_notification_screen_rejects_unknown_ml_tier(
    client: TestClient,
) -> None:
    family = _family(client, "invalidmltier")
    client.put(
        "/consent/notification_content",
        json={"status": "GRANTED"},
        headers=family["child_headers"],
    )
    response = client.post(
        "/ai/notifications/screen",
        json={
            "source_app": "Chat",
            "raw_text": "ordinary preview text",
            "ml_tier": "critical",
        },
        headers=family["child_headers"],
    )

    assert response.status_code == 422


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
    from app.services import ai_engine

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
    start = datetime.now(timezone.utc)
    clock = [start]
    monkeypatch.setattr(ai_engine, "utcnow", lambda: clock[0])

    first = client.post(
        "/ai/notifications/screen",
        json={"source_app": "com.whatsapp", "raw_text": "Ponnu: I will kill you"},
        headers=family["child_headers"],
    )
    clock[0] = start + timedelta(seconds=30)
    second = client.post(
        "/ai/notifications/screen",
        json={"source_app": "WhatsApp", "raw_text": "I will kill you"},
        headers=family["child_headers"],
    )
    assert second.json()["alert_id"] == first.json()["alert_id"]
    assert len(pushed) == 1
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
    clock[0] = start + timedelta(seconds=61)
    third = client.post(
        "/ai/notifications/screen",
        json={"source_app": "WhatsApp", "raw_text": "I will kill you"},
        headers=family["child_headers"],
    )

    assert all(response.status_code == 200 for response in (first, second, third))
    assert first.json()["flagged"] is True
    assert first.json()["screening_layer"] == "keyword_rules"
    assert second.json()["alert_id"] == first.json()["alert_id"]
    assert second.json()["screening_layer"] == "duplicate"
    assert third.json()["screening_layer"] == "keyword_rules"
    assert third.json()["alert_id"] != first.json()["alert_id"]
    assert len(pushed) == 2
    assert pushed[0]["extra_data"]["child_id"] == str(family["child_id"])
    assert pushed[0]["notification_tag"] == f"guardian-flagged-{first.json()['alert_id']}"
    assert len(
        session.exec(
            select(FlaggedNotificationAlert).where(
                FlaggedNotificationAlert.child_user_id == family["child_id"]
            )
        ).all()
    ) == 2
    assert len(
        session.exec(
            select(Alert).where(
                Alert.child_user_id == family["child_id"],
                Alert.alert_type == "FLAGGED_NOTIFICATION",
            )
        ).all()
    ) == 2


def test_duplicate_notification_upgrades_low_alert_and_emits_one_parent_alert(
    client: TestClient,
    session: Session,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    from app.services import ai_engine

    family = _family(client, "notification-upgrade")
    consent = client.put(
        "/consent/notification_content",
        json={"status": "GRANTED"},
        headers=family["child_headers"],
    )
    assert consent.status_code == 200
    pushed: list[dict[str, Any]] = []
    monkeypatch.setattr(
        ai_router,
        "send_family_notification",
        lambda *_args, **kwargs: pushed.append(kwargs),
    )
    monkeypatch.setattr(settings, "gemini_api_key", "test-key")
    layer2_results = iter(
        [
            (NotificationSeverity.LOW, "review", 0.65),
            (NotificationSeverity.HIGH, "review", 0.90),
        ]
    )
    monkeypatch.setattr(
        ai_engine,
        "_gemini_notification_layer2",
        lambda *_args, **_kwargs: next(layer2_results),
    )
    request = {
        "source_app": "com.whatsapp",
        "raw_text": "A confusing but concerning message.",
        "ml_tier": "high",
    }

    first = client.post(
        "/ai/notifications/screen",
        json=request,
        headers=family["child_headers"],
    )
    second = client.post(
        "/ai/notifications/screen",
        json={**request, "source_app": "WhatsApp"},
        headers=family["child_headers"],
    )

    assert first.status_code == second.status_code == 200
    assert first.json()["severity"] == "LOW"
    assert second.json()["severity"] == "HIGH"
    assert second.json()["alert_id"] == first.json()["alert_id"]
    assert second.json()["screening_layer"] == "duplicate"
    assert len(pushed) == 1
    flagged = session.exec(
        select(FlaggedNotificationAlert).where(
            FlaggedNotificationAlert.child_user_id == family["child_id"]
        )
    ).one()
    assert flagged.severity == NotificationSeverity.HIGH
    assert len(
        session.exec(
            select(Alert).where(
                Alert.child_user_id == family["child_id"],
                Alert.alert_type == "FLAGGED_NOTIFICATION",
            )
        ).all()
    ) == 1
