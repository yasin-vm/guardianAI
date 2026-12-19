from datetime import date, datetime, time, timedelta, timezone
from typing import Any

import pytest
from fastapi.testclient import TestClient
from sqlmodel import Session, select

from app.db.models import (
    AIInsight,
    AgeGroup,
    AppRestrictionPolicy,
    Device,
    DeviceDailyStat,
    ScheduleRule,
    SystemLogAndConfig,
    UsageLog,
)
from app.routers.ai import _study_plan_schedule
from app.services.ai_engine import habit_summary_date
from scripts.seed_demo_data import seed_demo_usage


def _family(client: TestClient, suffix: str) -> dict[str, Any]:
    parent_response = client.post(
        "/auth/register",
        json={
            "name": f"Parent {suffix}",
            "email": f"showcase_parent_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "PARENT",
            "family_name": f"Showcase {suffix}",
        },
    )
    assert parent_response.status_code == 201, parent_response.text
    child_response = client.post(
        "/auth/register",
        json={
            "name": f"Child {suffix}",
            "email": f"showcase_child_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "CHILD",
        },
    )
    assert child_response.status_code == 201, child_response.text
    parent = parent_response.json()
    child = child_response.json()
    parent_headers = {"Authorization": f"Bearer {parent['access_token']}"}
    child_headers = {"Authorization": f"Bearer {child['access_token']}"}
    pairing_code = client.post(
        "/family/pairing-code", headers=parent_headers
    ).json()["pairing_code"]
    paired = client.post(
        "/family/pair",
        json={"pairing_code": pairing_code, "device_name": f"Device {suffix}"},
        headers=child_headers,
    )
    assert paired.status_code == 201, paired.text
    return {
        "parent_headers": parent_headers,
        "child_headers": child_headers,
        "child_id": child["user"]["id"],
        "child_name": child["user"]["name"],
        "child_email": child["user"]["email"],
        "device_id": paired.json()["device_id"],
    }


def _add_usage(
    session: Session,
    device_id: int,
    day: date,
    *,
    package_name: str,
    app_name: str,
    category: str,
    duration_mins: int,
    hour: int = 16,
) -> None:
    session.add(
        UsageLog(
            device_id=device_id,
            usage_date=day,
            package_name=package_name,
            app_name=app_name,
            category=category,
            duration_mins=duration_mins,
            recorded_at=datetime.combine(
                day, time(hour=hour, tzinfo=timezone.utc)
            ),
        )
    )
    session.commit()


def _grant_usage_consent(client: TestClient, family: dict[str, Any]) -> None:
    response = client.put(
        "/consent/usage_summary",
        json={"status": "GRANTED"},
        headers=family["child_headers"],
    )
    assert response.status_code == 200, response.text


def test_biomarkers_use_personal_14_day_baseline_and_persist(
    client: TestClient, session: Session
) -> None:
    family = _family(client, "baseline")
    today = habit_summary_date(0)
    device_id = family["device_id"]
    _add_usage(
        session,
        device_id,
        today - timedelta(days=1),
        package_name="study",
        app_name="Study",
        category="study",
        duration_mins=60,
    )
    _add_usage(
        session,
        device_id,
        today - timedelta(days=1),
        package_name="video",
        app_name="Video",
        category="entertainment",
        duration_mins=40,
    )
    _add_usage(
        session,
        device_id,
        today - timedelta(days=1),
        package_name="other",
        app_name="Other",
        category="other",
        duration_mins=20,
    )
    _add_usage(
        session,
        device_id,
        today - timedelta(days=2),
        package_name="study",
        app_name="Study",
        category="study",
        duration_mins=40,
    )
    _add_usage(
        session,
        device_id,
        today - timedelta(days=2),
        package_name="video",
        app_name="Video",
        category="entertainment",
        duration_mins=20,
    )
    _add_usage(
        session,
        device_id,
        today,
        package_name="study",
        app_name="Study",
        category="study",
        duration_mins=30,
        hour=10,
    )
    _add_usage(
        session,
        device_id,
        today,
        package_name="video",
        app_name="Video",
        category="entertainment",
        duration_mins=60,
        hour=23,
    )

    response = client.get(
        "/ai/biomarkers/my?tz_offset_mins=0",
        headers=family["child_headers"],
    )
    assert response.status_code == 200, response.text
    result = response.json()
    assert result["summary_date"] == today.isoformat()
    assert (result["study_mins"], result["entertainment_mins"], result["other_mins"]) == (
        30,
        60,
        0,
    )
    assert result["baseline_days_available"] == 2
    assert result["baseline_avg_mins"] == 90
    assert result["baseline_study_avg_mins"] == 50
    assert result["baseline_entertainment_avg_mins"] == 30
    assert result["entertainment_spike_ratio"] == 2.0
    assert result["late_night_ratio"] == pytest.approx(0.667, abs=0.001)
    assert result["digital_fatigue_index"] in range(101)
    assert result["risk_score"] in range(101)
    assert result["risk_breakdown"]
    assert result["predicted_next_day_mins"] == 90

    stored = session.exec(
        select(AIInsight).where(AIInsight.child_user_id == family["child_id"])
    ).one()
    assert stored.risk_score == result["risk_score"]
    assert stored.predicted_next_day_mins == result["predicted_next_day_mins"]
    assert stored.summary_text == result["summary_text"]
    assert stored.recommendation == result["recommendation"]
    assert stored.generated_at is not None

    offset_response = client.get(
        "/ai/biomarkers/my?tz_offset_mins=840",
        headers=family["child_headers"],
    )
    assert offset_response.status_code == 200
    assert offset_response.json()["summary_date"] == habit_summary_date(840).isoformat()
    assert client.get(
        "/ai/biomarkers/my?tz_offset_mins=841",
        headers=family["child_headers"],
    ).status_code == 422


def test_parent_biomarkers_require_consent_and_ai_enabled(
    client: TestClient, session: Session
) -> None:
    family = _family(client, "biomarkeraccess")
    denied = client.get(
        f"/ai/biomarkers/{family['child_id']}",
        headers=family["parent_headers"],
    )
    assert denied.status_code == 403

    _grant_usage_consent(client, family)
    session.add(
        SystemLogAndConfig(
            ai_service_enabled=False,
            event_type="AI_DISABLED_TEST",
        )
    )
    session.commit()
    disabled = client.get(
        f"/ai/biomarkers/{family['child_id']}",
        headers=family["parent_headers"],
    )
    assert disabled.status_code == 503
    assert disabled.json()["detail"] == "AI disabled"


def test_glassbox_shows_logged_aggregate_payload_without_pii(
    client: TestClient,
    session: Session,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    from app.services import ai_engine

    family = _family(client, "glassbox")
    sent_payloads: list[dict[str, Any]] = []

    class FakeResponse:
        def raise_for_status(self) -> None:
            return None

        def json(self) -> dict[str, Any]:
            return {
                "candidates": [
                    {"content": {"parts": [{"text": "A gentle check-in may help."}]}}
                ]
            }

    class FakeHTTPClient:
        def __init__(self, *, timeout: float) -> None:
            assert timeout == 12.0

        def __enter__(self) -> "FakeHTTPClient":
            return self

        def __exit__(self, *_args: object) -> None:
            return None

        def post(self, _url: str, *, headers: dict[str, str], json: dict[str, Any]):
            assert headers["x-goog-api-key"] == "test-key"
            sent_payloads.append(json)
            return FakeResponse()

    monkeypatch.setattr(ai_engine.settings, "gemini_api_key", "test-key")
    monkeypatch.setattr(ai_engine.httpx, "Client", FakeHTTPClient)
    habit_response = client.get(
        "/ai/habits/my",
        headers=family["child_headers"],
    )
    assert habit_response.status_code == 200, habit_response.text
    glassbox = client.get("/ai/glassbox/my", headers=family["child_headers"])
    assert glassbox.status_code == 200, glassbox.text
    assert len(glassbox.json()) == 1
    payload_text = str(glassbox.json()[0]["payload"])
    assert sent_payloads
    for private_value in (
        family["child_name"],
        family["child_email"],
        "raw notification",
    ):
        assert private_value.casefold() not in payload_text.casefold()
    assert "study_minutes" in payload_text
    assert glassbox.json()[0]["created_at"]
    assert client.get(
        "/ai/glassbox/my", headers=family["parent_headers"]
    ).status_code == 403

    timestamp = datetime.now(timezone.utc) + timedelta(seconds=1)
    for sequence in range(11):
        session.add(
            SystemLogAndConfig(
                event_type="GEMINI_REQUEST",
                details=(
                    f'{{"child_user_id":{family["child_id"]},'
                    f'"payload":{{"sequence":{sequence}}}}}'
                ),
                created_at=timestamp + timedelta(seconds=sequence),
            )
        )
    session.add(
        SystemLogAndConfig(
            event_type="GEMINI_REQUEST",
            details='{"child_user_id":999999,"payload":{"sequence":99}}',
            created_at=timestamp + timedelta(seconds=20),
        )
    )
    session.commit()
    capped = client.get("/ai/glassbox/my", headers=family["child_headers"])
    assert capped.status_code == 200
    assert len(capped.json()) == 10
    assert capped.json()[0]["payload"]["sequence"] == 10


def test_study_plan_is_child_only_and_returns_age_appropriate_blocks(
    client: TestClient, session: Session
) -> None:
    family = _family(client, "studyplan")
    today = habit_summary_date()
    _add_usage(
        session,
        family["device_id"],
        today,
        package_name="study-plan-app",
        app_name="Study",
        category="education",
        duration_mins=45,
    )
    _add_usage(
        session,
        family["device_id"],
        today,
        package_name="video-plan-app",
        app_name="Video",
        category="video",
        duration_mins=60,
    )
    forbidden = client.get(
        "/ai/study-plan/my",
        headers=family["parent_headers"],
    )
    assert forbidden.status_code == 403

    response = client.get(
        "/ai/study-plan/my?tz_offset_mins=0",
        headers=family["child_headers"],
    )
    assert response.status_code == 200, response.text
    result = response.json()
    assert result["local_date"] == today.isoformat()
    if result["day_mode"] == "weekend_light":
        assert result["focus_block_mins"] == 25
        assert result["break_mins"] == 10
    else:
        assert result["focus_block_mins"] == 30
        assert result["break_mins"] == 8
    assert 1 <= len(result["blocks"]) <= 2
    assert result["recent_usage_study_mins"] == 45
    assert result["recent_usage_entertainment_mins"] == 60
    assert result["encouraging_tip"]
    assert result["day_mode"] in {"weekday_after_school", "weekend_light", "rest_tonight"}
    assert result["plan_label"]


@pytest.mark.parametrize(
    ("age_group", "focus_mins", "break_mins", "block_count", "start_time", "bedtime"),
    [
        (AgeGroup.KIDS_6_10, 20, 10, 2, "16:30", "20:00"),
        (AgeGroup.PRETEEN_11_14, 30, 8, 2, "17:00", "21:30"),
        (AgeGroup.TEEN_15_17, 45, 10, 3, "17:00", "22:30"),
    ],
)
def test_weekday_study_plan_respects_age_tiers_and_school_hours(
    age_group: AgeGroup,
    focus_mins: int,
    break_mins: int,
    block_count: int,
    start_time: str,
    bedtime: str,
) -> None:
    plan = _study_plan_schedule(age_group, datetime(2026, 12, 21, 9, 0))

    assert plan.day_mode == "weekday_after_school"
    assert not plan.is_weekend
    assert len(plan.blocks) == block_count
    assert plan.focus_block_mins == focus_mins
    assert plan.break_mins == break_mins
    assert plan.blocks[0].start_time == start_time
    assert all(block.start_time >= "15:30" for block in plan.blocks)
    assert all(block.end_time <= bedtime for block in plan.blocks)
    for previous, following in zip(plan.blocks, plan.blocks[1:]):
        previous_end = datetime.strptime(previous.end_time, "%H:%M")
        next_start = datetime.strptime(following.start_time, "%H:%M")
        assert int((next_start - previous_end).total_seconds() // 60) == break_mins


@pytest.mark.parametrize(
    ("local_now", "expected_start"),
    [
        (datetime(2026, 12, 26, 9, 0), "10:30"),
        (datetime(2026, 12, 27, 14, 0), "16:30"),
    ],
)
def test_weekend_study_plan_is_light_and_not_all_day(
    local_now: datetime,
    expected_start: str,
) -> None:
    plan = _study_plan_schedule(AgeGroup.PRETEEN_11_14, local_now)

    assert plan.day_mode == "weekend_light"
    assert plan.is_weekend
    assert plan.plan_label == "Today's light plan"
    assert 1 <= len(plan.blocks) <= 2
    assert plan.focus_block_mins == 25
    assert plan.break_mins == 10
    assert plan.blocks[0].start_time == expected_start
    assert all(block.end_time <= "21:30" for block in plan.blocks)
    assert "rest" in plan.encouraging_tip
    assert "hobbies" in plan.encouraging_tip


def test_late_night_study_plan_suggests_tomorrow_without_midnight_spillover() -> None:
    plan = _study_plan_schedule(
        AgeGroup.TEEN_15_17,
        datetime(2026, 12, 21, 23, 0),
    )

    assert plan.day_mode == "rest_tonight"
    assert plan.plan_label == "Tomorrow's plan"
    assert not plan.is_weekend
    assert "rest tonight" in plan.encouraging_tip
    assert plan.blocks[0].start_time == "17:00"
    for block in plan.blocks:
        start = datetime.strptime(block.start_time, "%H:%M")
        end = datetime.strptime(block.end_time, "%H:%M")
        assert start < end
        assert end.time() <= time(22, 30)


def test_late_weekend_study_plan_marks_local_weekend_but_schedules_tomorrow() -> None:
    plan = _study_plan_schedule(
        AgeGroup.PRETEEN_11_14,
        datetime(2026, 12, 27, 23, 0),
    )

    assert plan.day_mode == "rest_tonight"
    assert plan.is_weekend
    assert plan.plan_label == "Tomorrow's plan"
    assert plan.focus_block_mins == 30


def test_weekday_school_hours_plan_starts_after_school() -> None:
    plan = _study_plan_schedule(
        AgeGroup.PRETEEN_11_14,
        datetime(2026, 12, 21, 15, 0),
    )

    assert plan.day_mode == "weekday_after_school"
    assert plan.blocks[0].start_time == "17:00"
    assert all(block.start_time >= "15:30" for block in plan.blocks)


def test_recommendations_are_consent_gated_and_read_only(
    client: TestClient, session: Session
) -> None:
    family = _family(client, "recommendations")
    denied = client.get(
        f"/ai/recommendations/{family['child_id']}",
        headers=family["parent_headers"],
    )
    assert denied.status_code == 403
    _grant_usage_consent(client, family)

    _add_usage(
        session,
        family["device_id"],
        habit_summary_date() - timedelta(days=2),
        package_name="com.example.video",
        app_name="Video",
        category="entertainment",
        duration_mins=120,
    )
    policy_count = len(session.exec(select(AppRestrictionPolicy)).all())
    schedule_count = len(session.exec(select(ScheduleRule)).all())
    response = client.get(
        f"/ai/recommendations/{family['child_id']}",
        headers=family["parent_headers"],
    )
    assert response.status_code == 200, response.text
    suggestions = response.json()
    assert 1 <= len(suggestions) <= 3
    assert {item["action_type"] for item in suggestions} >= {
        "SET_TIME_LIMIT",
        "CREATE_BEDTIME",
    }
    limit = next(item for item in suggestions if item["action_type"] == "SET_TIME_LIMIT")
    assert limit["parameters"]["method"] == "PUT"
    assert limit["parameters"]["body"]["package_name"] == "com.example.video"
    assert limit["requires_parent_confirmation"] is True
    assert len(session.exec(select(AppRestrictionPolicy)).all()) == policy_count
    assert len(session.exec(select(ScheduleRule)).all()) == schedule_count


def test_demo_seeder_is_repeatable_without_duplicate_day_app_rows(
    session: Session,
) -> None:
    from app.db.models import User, UserRole

    child = User(
        role=UserRole.CHILD,
        name="Demo Child",
        email="demo-child@example.com",
        password_hash="not-used",
    )
    session.add(child)
    session.commit()
    session.refresh(child)
    assert child.id is not None
    device = Device(child_user_id=child.id, device_name="Demo device")
    session.add(device)
    session.commit()
    session.refresh(device)
    assert device.id is not None

    end_date = date(2026, 12, 19)
    first_insert_count = seed_demo_usage(
        session, child.email, today=end_date
    )
    second_insert_count = seed_demo_usage(
        session, child.email, today=end_date
    )
    seeded = session.exec(
        select(UsageLog).where(
            UsageLog.device_id == device.id,
            UsageLog.usage_date >= end_date - timedelta(days=29),
            UsageLog.usage_date <= end_date,
        )
    ).all()
    assert first_insert_count > 60
    assert second_insert_count == 0
    assert len(seeded) == first_insert_count
    assert len({(row.usage_date, row.package_name) for row in seeded}) == len(seeded)
    assert {"study", "entertainment", "social", "gaming"} <= {
        row.category for row in seeded
    }
    assert any(row.recorded_at.hour >= 22 for row in seeded)
    assert all(row.launch_count is not None for row in seeded)
    original_launch_count = seeded[0].launch_count

    seeded_stats = session.exec(
        select(DeviceDailyStat).where(
            DeviceDailyStat.device_id == device.id,
            DeviceDailyStat.stat_date >= end_date - timedelta(days=29),
            DeviceDailyStat.stat_date <= end_date,
        )
    ).all()
    assert len(seeded_stats) == 30
    assert all(stat.unlock_count is not None for stat in seeded_stats)

    seeded[0].launch_count = None
    seeded_stats[0].unlock_count = None
    session.add_all([seeded[0], seeded_stats[0]])
    session.commit()
    third_insert_count = seed_demo_usage(session, child.email, today=end_date)
    session.refresh(seeded[0])
    session.refresh(seeded_stats[0])
    assert third_insert_count == 0
    assert seeded[0].launch_count == original_launch_count
    assert seeded_stats[0].unlock_count is not None
