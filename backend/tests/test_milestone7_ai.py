from datetime import date, datetime, timedelta, timezone
from typing import Any

import pytest
from fastapi.testclient import TestClient
from sqlmodel import Session, select

from app.db.models import (
    AgeGroup,
    AuditLog,
    AuditResult,
    ConsentPermission,
    ConsentStatus,
    Device,
    FlaggedNotificationAlert,
    HabitInsight,
    NotificationSeverity,
    PermissionType,
    UsageLog,
    User,
    utcnow,
)
from app.services import ai_engine
from app.services.ai_engine import (
    analyze_habit_summary,
    habit_breakdown,
    habit_summary_date,
    scrub_pii,
    screen_notification_preview,
)


def _family(client: TestClient, suffix: str) -> dict[str, Any]:
    parent_response = client.post(
        "/auth/register",
        json={
            "name": f"Parent {suffix}",
            "email": f"m7parent_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "PARENT",
            "family_name": f"Family {suffix}",
        },
    )
    assert parent_response.status_code == 201, parent_response.text
    parent = parent_response.json()
    child_response = client.post(
        "/auth/register",
        json={
            "name": f"Child {suffix}",
            "email": f"m7child_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "CHILD",
        },
    )
    assert child_response.status_code == 201, child_response.text
    child = child_response.json()
    parent_headers = {"Authorization": f"Bearer {parent['access_token']}"}
    child_headers = {"Authorization": f"Bearer {child['access_token']}"}
    code = client.post("/family/pairing-code", headers=parent_headers).json()["pairing_code"]
    paired = client.post(
        "/family/pair",
        json={"pairing_code": code, "device_name": f"Device {suffix}"},
        headers=child_headers,
    )
    assert paired.status_code == 201, paired.text
    return {
        "parent_headers": parent_headers,
        "child_headers": child_headers,
        "child_id": child["user"]["id"],
        "child_name": child["user"]["name"],
        "parent_name": parent["user"]["name"],
        "device_id": paired.json()["device_id"],
    }


def test_scrub_pii_removes_contacts_urls_handles_and_explicit_names() -> None:
    scrubbed = scrub_pii(
        "Ava emailed ava@example.com at @ava, call +1 (555) 123-4567 "
        "or visit https://example.com/path",
        ("Ava", "Morgan Parent"),
    )
    lowered = scrubbed.casefold()
    for secret in ("ava", "morgan", "example.com", "555", "123-4567", "@"):
        assert secret not in lowered
    assert "[email]" in lowered
    assert "[phone]" in lowered
    assert "[url]" in lowered


def test_scrub_pii_preserves_dates_and_math_but_removes_phone_numbers() -> None:
    text = (
        "Date 2026-12-26; math 1500000 - 250000, 2000 + 500, "
        "100000 / 25, 9876543210 - 2"
    )
    scrubbed = scrub_pii(text)

    for preserved in (
        "2026-12-26",
        "1500000 - 250000",
        "2000 + 500",
        "100000 / 25",
        "9876543210 - 2",
    ):
        assert preserved in scrubbed

    scrubbed_phones = scrub_pii(
        "Phones: 9876543210, +91 98765 43210, (555) 123-4567, 555-123-4567"
    )
    assert scrubbed_phones.count("[phone]") == 4
    for phone in ("9876543210", "+91 98765 43210", "555-123-4567"):
        assert phone not in scrubbed_phones


@pytest.mark.parametrize(
    ("age_group", "expected_tip"),
    [
        (AgeGroup.KIDS_6_10, "stretch"),
        (AgeGroup.PRETEEN_11_14, "screen break"),
        (AgeGroup.TEEN_15_17, "small goal"),
    ],
)
def test_offline_habit_analysis_by_age_group(
    session: Session, age_group: AgeGroup, expected_tip: str
) -> None:
    child = User(
        role="CHILD",
        name="Ava Example",
        email=f"habit-{age_group.value.lower()}@example.com",
        password_hash="not-used",
        age_group=age_group,
    )
    session.add(child)
    session.commit()
    session.refresh(child)
    assert child.id is not None
    device = Device(child_user_id=child.id, device_name="Test")
    session.add(device)
    session.commit()
    session.refresh(device)
    assert device.id is not None
    day = date(2026, 12, 17)
    session.add_all(
        [
            UsageLog(
                device_id=device.id,
                app_name="Study app",
                package_name="org.study",
                category="education",
                duration_mins=42,
                usage_date=day,
            ),
            UsageLog(
                device_id=device.id,
                app_name="Video app",
                package_name="com.video",
                category="entertainment",
                duration_mins=38,
                usage_date=day,
            ),
        ]
    )
    session.commit()

    insight = analyze_habit_summary(session, child, summary_date=day)

    assert insight.study_mins == 42
    assert insight.entertainment_mins == 38
    assert insight.other_mins == 0
    assert insight.focus_score == 52
    assert expected_tip in insight.coaching_tip
    assert session.exec(select(HabitInsight)).all() == [insight]


def test_habit_summary_date_uses_caller_offset_across_utc_midnight() -> None:
    now = datetime(2026, 12, 17, 23, 30, tzinfo=timezone.utc)
    assert habit_summary_date(60, now) == date(2026, 12, 18)
    assert habit_summary_date(-720, now) == date(2026, 12, 17)


def test_habit_insight_cache_skips_gemini_until_stale_or_usage_changes(
    session: Session,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    child = User(
        role="CHILD",
        name="Cache Child",
        email="habit-cache@example.com",
        password_hash="not-used",
    )
    session.add(child)
    session.commit()
    session.refresh(child)
    assert child.id is not None
    device = Device(child_user_id=child.id, device_name="Cache Test")
    session.add(device)
    session.commit()
    session.refresh(device)
    assert device.id is not None
    day = date(2026, 12, 17)
    session.add_all(
        [
            UsageLog(
                device_id=device.id,
                app_name="Study app",
                package_name="org.study",
                category="education",
                duration_mins=42,
                usage_date=day,
            ),
            UsageLog(
                device_id=device.id,
                app_name="Video app",
                package_name="com.video",
                category="entertainment",
                duration_mins=38,
                usage_date=day,
            ),
            HabitInsight(
                child_user_id=child.id,
                summary_date=day,
                study_mins=42,
                entertainment_mins=38,
                other_mins=0,
                focus_score=52,
                coaching_tip="Cached tip",
                parent_insight="Cached insight",
                generated_at=utcnow() - timedelta(minutes=5),
            ),
        ]
    )
    session.commit()

    gemini_calls: list[tuple[int, int, int, int]] = []

    def fake_gemini(
        _session: Session,
        study: int,
        entertainment: int,
        other: int,
        focus: int,
        *,
        child_user_id: int,
    ) -> str:
        assert child_user_id == child.id
        gemini_calls.append((study, entertainment, other, focus))
        return "Updated aggregate insight"

    monkeypatch.setattr(ai_engine, "_gemini_parent_insight", fake_gemini)
    monkeypatch.setattr(ai_engine, "is_ai_engine_enabled", lambda _session: True)
    monkeypatch.setattr(ai_engine.settings, "gemini_api_key", "test-key")

    cached = analyze_habit_summary(session, child, summary_date=day)
    assert cached.parent_insight == "Cached insight"
    assert gemini_calls == []

    study_log = session.exec(
        select(UsageLog).where(UsageLog.device_id == device.id, UsageLog.category == "education")
    ).one()
    study_log.duration_mins = 45
    session.add(study_log)
    session.commit()
    changed = analyze_habit_summary(session, child, summary_date=day)
    assert changed.study_mins == 45
    assert gemini_calls == [(45, 38, 0, 54)]

    changed.generated_at = utcnow() - timedelta(minutes=11)
    session.add(changed)
    session.commit()
    analyze_habit_summary(session, child, summary_date=day)
    assert len(gemini_calls) == 2


def test_habit_breakdown_handles_empty_and_negative_values() -> None:
    assert habit_breakdown([]) == (0, 0, 0, 0)
    assert habit_breakdown([("education", -10), ("social", 30), ("unknown", 20)]) == (
        0,
        30,
        20,
        0,
    )


@pytest.mark.parametrize(
    ("text", "category", "severity"),
    [
        ("I want to kill myself", "self_harm_risk", NotificationSeverity.HIGH),
        ("Send me explicit photos", "explicit_solicitation", NotificationSeverity.HIGH),
        ("I will hurt you", "harassment", NotificationSeverity.MEDIUM),
        ("Everyone hates you, loser", "cyberbullying", NotificationSeverity.LOW),
    ],
)
def test_notification_classifier_flags_scrubbed_preview(
    text: str, category: str, severity: NotificationSeverity
) -> None:
    flagged, actual_severity, actual_category, confidence, excerpt = (
        screen_notification_preview("Chat app", f"Ava {text} ava@example.com", ("Ava",))
    )
    assert flagged is True
    assert actual_severity == severity
    assert actual_category == category
    assert 0 < confidence <= 1
    assert "Ava" not in excerpt
    assert "ava@example.com" not in excerpt


def test_notification_keyword_matching_uses_whole_words() -> None:
    closer = screen_notification_preview("Chat app", "come closer")
    loser = screen_notification_preview("Chat app", "you are a loser")

    assert closer[0] is False
    assert loser[0] is True
    assert loser[2] == "cyberbullying"


def test_notification_screen_ignores_revoked_consent_without_storing(
    client: TestClient, session: Session, monkeypatch: pytest.MonkeyPatch
) -> None:
    family = _family(client, "revoked")
    monkeypatch.setattr(
        "app.routers.ai.screen_and_store_notification",
        lambda *args, **kwargs: pytest.fail("screening must not run without consent"),
    )
    response = client.post(
        "/ai/notifications/screen",
        json={"source_app": "Chat", "raw_text": "I want to hurt myself"},
        headers=family["child_headers"],
    )
    assert response.status_code == 200
    assert response.json() == {
        "status": "ignored",
        "flagged": False,
        "alert_id": None,
        "severity": None,
        "category": None,
        "confidence": None,
        "screening_layer": "keyword_rules",
    }
    assert session.exec(select(FlaggedNotificationAlert)).all() == []


def test_notification_screen_with_consent_persists_scrubbed_excerpt_and_generic_alert(
    client: TestClient, session: Session
) -> None:
    family = _family(client, "granted")
    grant = client.put(
        "/consent/notification_content",
        json={"status": "GRANTED"},
        headers=family["child_headers"],
    )
    assert grant.status_code == 200, grant.text
    response = client.post(
        "/ai/notifications/screen",
        json={
            "source_app": f"Chat with {family['child_name']}",
            "raw_text": (
                f"{family['child_name']}, everyone hates you. "
                f"Contact {family['child_name'].replace(' ', '.').lower()}@example.com"
            ),
        },
        headers=family["child_headers"],
    )
    assert response.status_code == 200, response.text
    assert response.json()["flagged"] is True
    stored = session.exec(select(FlaggedNotificationAlert)).one()
    assert family["child_name"] not in stored.source_app
    assert family["child_name"] not in stored.scrubbed_excerpt
    assert "@example.com" not in stored.scrubbed_excerpt
    assert len(session.exec(select(FlaggedNotificationAlert)).all()) == 1


def test_parent_habit_read_requires_usage_consent_and_audits_both_results(
    client: TestClient, session: Session
) -> None:
    family = _family(client, "audit")
    child_id = family["child_id"]
    denied = client.get(
        f"/ai/habits/{child_id}", headers=family["parent_headers"]
    )
    assert denied.status_code == 403
    audit = session.exec(
        select(AuditLog).where(
            AuditLog.child_user_id == child_id,
            AuditLog.action == "READ:usage_summary",
        )
    ).all()
    assert audit[-1].result == AuditResult.DENIED

    granted = client.put(
        "/consent/usage_summary",
        json={"status": "GRANTED"},
        headers=family["child_headers"],
    )
    assert granted.status_code == 200
    expected_date = habit_summary_date(-720)
    allowed = client.get(
        f"/ai/habits/{child_id}?tz_offset_mins=-720",
        headers=family["parent_headers"],
    )
    assert allowed.status_code == 200, allowed.text
    assert allowed.json()["summary_date"] == expected_date.isoformat()
    assert "coaching_tip" not in allowed.json()
    audit = session.exec(
        select(AuditLog).where(
            AuditLog.child_user_id == child_id,
            AuditLog.action == "READ:usage_summary",
        )
    ).all()
    assert [entry.result for entry in audit] == [AuditResult.DENIED, AuditResult.ALLOWED]


def test_child_habit_endpoint_returns_only_child_coaching(client: TestClient) -> None:
    family = _family(client, "childhabit")
    expected_date = habit_summary_date(840)
    response = client.get(
        "/ai/habits/my?tz_offset_mins=840",
        headers=family["child_headers"],
    )
    assert response.status_code == 200, response.text
    assert response.json()["summary_date"] == expected_date.isoformat()
    assert response.json()["coaching_tip"]
    assert "parent_insight" not in response.json()
    invalid_offset = client.get(
        "/ai/habits/my?tz_offset_mins=841",
        headers=family["child_headers"],
    )
    assert invalid_offset.status_code == 422


def test_parent_flagged_read_requires_notification_consent_and_audits(
    client: TestClient, session: Session
) -> None:
    family = _family(client, "flaggedread")
    child_id = family["child_id"]
    denied = client.get(
        f"/ai/flagged/{child_id}", headers=family["parent_headers"]
    )
    assert denied.status_code == 403
    audit = session.exec(
        select(AuditLog).where(
            AuditLog.child_user_id == child_id,
            AuditLog.action == "READ:notification_content",
        )
    ).all()
    assert len(audit) == 1
    assert audit[0].resource == "flagged_content"
    assert audit[0].result == AuditResult.DENIED

    grant = client.put(
        "/consent/notification_content",
        json={"status": "GRANTED"},
        headers=family["child_headers"],
    )
    assert grant.status_code == 200
    allowed = client.get(
        f"/ai/flagged/{child_id}", headers=family["parent_headers"]
    )
    assert allowed.status_code == 200
    assert allowed.json() == []
    audit = session.exec(
        select(AuditLog).where(
            AuditLog.child_user_id == child_id,
            AuditLog.action == "READ:notification_content",
        )
    ).all()
    assert [entry.result for entry in audit] == [AuditResult.DENIED, AuditResult.ALLOWED]


def test_ai_disabled_returns_clear_response_without_gemini_call(
    client: TestClient, session: Session, monkeypatch: pytest.MonkeyPatch
) -> None:
    family = _family(client, "disabled")
    from app.db.models import SystemConfig

    permission = session.exec(
        select(ConsentPermission).where(
            ConsentPermission.child_user_id == family["child_id"],
            ConsentPermission.permission_type == PermissionType.usage_summary,
        )
    ).first()
    assert permission is not None
    permission.status = ConsentStatus.GRANTED
    session.add(SystemConfig(key="ai_engine_enabled", value="false"))
    session.commit()
    monkeypatch.setattr(
        "app.services.ai_engine._gemini_parent_insight",
        lambda *args, **kwargs: pytest.fail("Gemini must not be called when AI is disabled"),
    )
    response = client.get(
        f"/ai/habits/{family['child_id']}", headers=family["parent_headers"]
    )
    assert response.status_code == 503
    assert response.json()["detail"] == "AI disabled"

