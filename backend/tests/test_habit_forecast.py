from datetime import date, timedelta
from typing import Any

from fastapi.testclient import TestClient

from app.services.habit_forecast import DailyUsageAggregate, compute_habit_forecast


def _create_family(client: TestClient, suffix: str) -> dict[str, Any]:
    parent_res = client.post(
        "/auth/register",
        json={
            "name": f"Fc Parent {suffix}",
            "email": f"fc_parent_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "PARENT",
            "family_name": f"Fc Family {suffix}",
        },
    )
    child_res = client.post(
        "/auth/register",
        json={
            "name": f"Fc Child {suffix}",
            "email": f"fc_child_{suffix}@example.com",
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
        json={"pairing_code": pairing_code, "device_name": "FC test phone"},
        headers=child_headers,
    )
    assert paired.status_code == 201
    return {
        "parent_headers": parent_headers,
        "child_headers": child_headers,
        "child_id": child_res.json()["user"]["id"],
    }


def test_forecast_under_three_days_returns_steady_fallback():
    today = date(2026, 12, 28)
    result = compute_habit_forecast(
        [
            DailyUsageAggregate(day=today - timedelta(days=1), total_minutes=90, study_minutes=45, entertainment_minutes=30),
            DailyUsageAggregate(day=today, total_minutes=110, study_minutes=55, entertainment_minutes=40),
        ],
        today=today,
    )
    assert result.trend == "STEADY"
    assert result.history_days == 2
    assert len(result.points) == 7
    assert result.predicted_daily_avg_mins == 100


def test_forecast_detects_rising_risk_and_improving_trends():
    today = date(2026, 12, 28)
    rising = [
        DailyUsageAggregate(
            day=today - timedelta(days=6 - i),
            total_minutes=100 + i * 25,
            study_minutes=20,
            entertainment_minutes=70 + i * 20,
        )
        for i in range(7)
    ]
    res_rising = compute_habit_forecast(rising, today=today)
    assert res_rising.trend == "RISING_RISK"
    assert res_rising.slope_mins_per_day > 10

    improving = [
        DailyUsageAggregate(
            day=today - timedelta(days=6 - i),
            total_minutes=240 - i * 20,
            study_minutes=90,
            entertainment_minutes=100 - i * 15,
        )
        for i in range(7)
    ]
    res_improving = compute_habit_forecast(improving, today=today)
    assert res_improving.trend == "IMPROVING"
    assert res_improving.slope_mins_per_day < -8


def test_forecast_weekend_uplift_and_api_guards(client: TestClient):
    today = date(2026, 12, 28)  # Monday
    history = []
    for offset in range(10):
        d = today - timedelta(days=9 - offset)
        is_wknd = d.weekday() >= 5
        history.append(
            DailyUsageAggregate(
                day=d,
                total_minutes=200 if is_wknd else 100,
                study_minutes=40,
                entertainment_minutes=120 if is_wknd else 40,
            )
        )
    res = compute_habit_forecast(history, today=today)
    weekday_avg = sum(p.predicted_minutes for p in res.points if not p.is_weekend) / 5
    weekend_avg = sum(p.predicted_minutes for p in res.points if p.is_weekend) / 2
    assert weekend_avg > weekday_avg

    fam_a = _create_family(client, "fa")
    fam_b = _create_family(client, "fb")
    child_a = fam_a["child_id"]

    # Revoked consent -> 403
    assert client.get(f"/ai/forecast/{child_a}", headers=fam_a["parent_headers"]).status_code == 403

    # Cross-family parent -> 404
    assert client.get(f"/ai/forecast/{child_a}", headers=fam_b["parent_headers"]).status_code == 404

    # Grant usage_summary consent -> 200 with zero PII
    assert (
        client.put(
            "/consent/usage_summary",
            json={"status": "GRANTED"},
            headers=fam_a["child_headers"],
        ).status_code
        == 200
    )
    ok = client.get(f"/ai/forecast/{child_a}", headers=fam_a["parent_headers"])
    assert ok.status_code == 200
    body = ok.json()
    assert len(body["points"]) == 7
    assert body["trend"] in {"IMPROVING", "STEADY", "RISING_RISK"}
    assert "fc child" not in ok.text.lower()
    assert "email" not in ok.text.lower()

    # Age-tier consent policy endpoint
    policy_res = client.get("/consent/policy", headers=fam_a["child_headers"])
    assert policy_res.status_code == 200
    assert policy_res.json()["mode"] in {"PARENT_GUIDED", "CO_MANAGED", "TRANSPARENT_CONSENT"}
