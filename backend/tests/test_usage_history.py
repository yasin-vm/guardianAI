from datetime import date, datetime, time, timedelta, timezone
from typing import Any, TypedDict

from fastapi.testclient import TestClient
from sqlmodel import Session, select

from app.db.models import (
    ConsentStatus,
    DeviceDailyStat,
    PermissionType,
    UsageLog,
)


class PairedFamily(TypedDict):
    child: dict[str, Any]
    child_headers: dict[str, str]
    parent_headers: dict[str, str]
    device_id: int


def _register_user(
    client: TestClient,
    *,
    name: str,
    email: str,
    role: str,
    family_name: str | None = None,
) -> tuple[dict[str, Any], dict[str, str]]:
    payload: dict[str, str] = {
        "name": name,
        "email": email,
        "password": "StrongPassword123",
        "role": role,
    }
    if family_name is not None:
        payload["family_name"] = family_name
    response = client.post("/auth/register", json=payload)
    assert response.status_code == 201, response.text
    body = response.json()
    return body["user"], {"Authorization": f"Bearer {body['access_token']}"}


def _paired_family(client: TestClient, suffix: str) -> PairedFamily:
    _, parent_headers = _register_user(
        client,
        name=f"Parent {suffix}",
        email=f"parent_{suffix}@example.com",
        role="PARENT",
        family_name=f"Family {suffix}",
    )
    child, child_headers = _register_user(
        client,
        name=f"Child {suffix}",
        email=f"child_{suffix}@example.com",
        role="CHILD",
    )
    code = client.post("/family/pairing-code", headers=parent_headers).json()[
        "pairing_code"
    ]
    paired = client.post(
        "/family/pair",
        json={"pairing_code": code, "device_name": f"Device {suffix}"},
        headers=child_headers,
    )
    assert paired.status_code == 201, paired.text
    return {
        "child": child,
        "child_headers": child_headers,
        "parent_headers": parent_headers,
        "device_id": paired.json()["device_id"],
    }


def _grant_usage(client: TestClient, family: PairedFamily) -> None:
    response = client.put(
        f"/consent/{PermissionType.usage_summary.value}",
        json={"status": ConsentStatus.GRANTED.value},
        headers=family["child_headers"],
    )
    assert response.status_code == 200, response.text


def _usage_row(
    device_id: int,
    package_name: str,
    usage_day: date,
    duration_mins: int,
    launch_count: int | None,
) -> UsageLog:
    return UsageLog(
        device_id=device_id,
        app_name="History App",
        package_name=package_name,
        category="entertainment",
        duration_mins=duration_mins,
        launch_count=launch_count,
        recorded_at=datetime.combine(
            usage_day,
            time(hour=12, tzinfo=timezone.utc),
        ),
        usage_date=usage_day,
    )


def test_usage_sync_upserts_opens_and_unlocks_and_preserves_omitted_opens(
    client: TestClient,
    session: Session,
) -> None:
    family = _paired_family(client, "opens-upsert")
    _grant_usage(client, family)
    today = datetime.now(timezone.utc).date()
    entry = {
        "app_name": "Reader",
        "package_name": "com.example.reader",
        "category": "study",
        "duration_mins": 18,
        "launch_count": 7,
        "recorded_at": datetime.now(timezone.utc).isoformat(),
        "usage_date": today.isoformat(),
    }
    first = client.post(
        "/usage/sync",
        json={
            "device_id": family["device_id"],
            "sync_date": today.isoformat(),
            "unlock_count": 54,
            "entries": [entry],
        },
        headers=family["child_headers"],
    )
    assert first.status_code == 201, first.text

    entry.pop("launch_count")
    entry["duration_mins"] = 20
    second = client.post(
        "/usage/sync",
        json={
            "device_id": family["device_id"],
            "sync_date": today.isoformat(),
            "unlock_count": 60,
            "entries": [entry],
        },
        headers=family["child_headers"],
    )
    assert second.status_code == 201, second.text

    usage = session.exec(select(UsageLog)).one()
    stat = session.exec(select(DeviceDailyStat)).one()
    assert usage.duration_mins == 20
    assert usage.launch_count == 7
    assert stat.stat_date == today
    assert stat.unlock_count == 60

    entry["launch_count"] = 0
    explicit_zero = client.post(
        "/usage/sync",
        json={
            "device_id": family["device_id"],
            "sync_date": today.isoformat(),
            "unlock_count": 60,
            "entries": [entry],
        },
        headers=family["child_headers"],
    )
    assert explicit_zero.status_code == 201, explicit_zero.text
    session.refresh(usage)
    assert usage.launch_count == 0


def test_unlock_sync_without_sync_date_uses_latest_entry_utc_date(
    client: TestClient,
    session: Session,
) -> None:
    family = _paired_family(client, "utc-unlock-date")
    _grant_usage(client, family)
    recorded_at = datetime(
        2026,
        12,
        19,
        1,
        0,
        tzinfo=timezone(timedelta(hours=5, minutes=30)),
    )
    response = client.post(
        "/usage/sync",
        json={
            "device_id": family["device_id"],
            "unlock_count": 41,
            "entries": [
                {
                    "app_name": "Reader",
                    "package_name": "com.example.reader",
                    "category": "study",
                    "duration_mins": 10,
                    "recorded_at": recorded_at.isoformat(),
                }
            ],
        },
        headers=family["child_headers"],
    )
    assert response.status_code == 201, response.text
    stat = session.exec(select(DeviceDailyStat)).one()
    assert stat.stat_date == recorded_at.astimezone(timezone.utc).date()
    assert stat.unlock_count == 41


def test_parent_usage_summary_returns_opens_unlock_average_and_checkin(
    client: TestClient,
    session: Session,
) -> None:
    family = _paired_family(client, "usage-summary-stats")
    _grant_usage(client, family)
    today = datetime.now(timezone.utc).date()
    session.add(
        _usage_row(
            family["device_id"],
            "com.example.reader",
            today,
            120,
            30,
        )
    )
    session.add(
        _usage_row(
            family["device_id"],
            "com.example.zero-duration",
            today,
            0,
            0,
        )
    )
    session.add_all(
        DeviceDailyStat(
            device_id=family["device_id"],
            stat_date=today - timedelta(days=day_offset),
            unlock_count=60 if day_offset == 0 else 20,
        )
        for day_offset in range(14)
    )
    session.commit()

    response = client.get(
        f"/usage/{family['child']['id']}",
        headers=family["parent_headers"],
        params={"tz_offset_mins": 0},
    )
    assert response.status_code == 200, response.text
    body = response.json()
    assert [entry["duration_mins"] for entry in body["entries"]] == [120, 0]
    assert body["entries"][0]["launch_count"] == 30
    assert body["entries"][1]["launch_count"] == 0
    assert body["unlock_count_today"] == 60
    assert body["unlock_count_avg_14d"] == (13 * 20 + 60) / 14
    assert body["checkin_signal"] == "frequent"

    daily_stats = client.get(
        f"/usage/{family['child']['id']}/daily-stats",
        headers=family["parent_headers"],
        params={"tz_offset_mins": 0},
    )
    assert daily_stats.status_code == 200, daily_stats.text
    daily_body = daily_stats.json()
    assert len(daily_body["days"]) == 7
    today_stats = next(day for day in daily_body["days"] if day["is_today"])
    assert today_stats["unlock_count"] == 60
    assert today_stats["total_mins"] == 120


def test_parent_app_history_has_local_monday_sunday_weeks_and_nullable_opens(
    client: TestClient,
    session: Session,
) -> None:
    family = _paired_family(client, "app-history")
    _grant_usage(client, family)
    today = datetime.now(timezone.utc).date()
    week_start = today - timedelta(days=today.weekday())
    available_days = [day for day in range(7) if day != today.weekday()]
    null_day = week_start + timedelta(days=available_days[0])
    zero_day = week_start + timedelta(days=available_days[1])
    session.add_all(
        [
            _usage_row(family["device_id"], "com.example.reader", null_day, 10, None),
            _usage_row(family["device_id"], "com.example.reader", zero_day, 20, 0),
            _usage_row(family["device_id"], "com.example.reader", today, 40, 4),
            _usage_row(
                family["device_id"],
                "com.example.reader",
                week_start - timedelta(days=1),
                7,
                1,
            ),
            _usage_row(
                family["device_id"],
                "com.example.reader",
                week_start - timedelta(days=8),
                5,
                1,
            ),
            _usage_row(
                family["device_id"],
                "com.example.older",
                week_start - timedelta(days=8),
                6,
                1,
            ),
        ]
    )
    session.commit()

    current_week = client.get(
        f"/usage/{family['child']['id']}/apps/com.example.reader/history",
        headers=family["parent_headers"],
        params={"tz_offset_mins": 0},
    )
    assert current_week.status_code == 200, current_week.text
    body = current_week.json()
    assert body["week_start"] == week_start.isoformat()
    assert body["week_end"] == (week_start + timedelta(days=6)).isoformat()
    assert [day["label"] for day in body["days"]] == [
        "Mon",
        "Tue",
        "Wed",
        "Thu",
        "Fri",
        "Sat",
        "Sun",
    ]
    assert len(body["days"]) == 7
    assert body["days"][available_days[0]]["launch_count"] is None
    assert body["days"][available_days[1]]["launch_count"] == 0
    assert body["today_mins"] == 40
    assert body["today_launch_count"] == 4
    assert body["avg_session_mins"] == 10.0
    assert body["total_mins"] == 70
    baseline_start = today - timedelta(days=13)
    reader_rows = [
        (null_day, 10),
        (zero_day, 20),
        (today, 40),
        (week_start - timedelta(days=1), 7),
        (week_start - timedelta(days=8), 5),
    ]
    expected_baseline_mins = sum(
        mins for usage_day, mins in reader_rows if baseline_start <= usage_day <= today
    )
    assert body["avg_daily_mins_14d"] == expected_baseline_mins / 14
    assert body["peak_day_date"] == today.isoformat()
    assert body["peak_day_mins"] == 40
    assert body["has_older_data"] is True
    assert body["has_newer_data"] is False

    previous_week = client.get(
        f"/usage/{family['child']['id']}/apps/com.example.reader/history",
        headers=family["parent_headers"],
        params={"week_offset": 1, "tz_offset_mins": 0},
    )
    assert previous_week.status_code == 200, previous_week.text
    previous_body = previous_week.json()
    assert previous_body["week_start"] == (week_start - timedelta(days=7)).isoformat()
    assert previous_body["has_older_data"] is True
    assert previous_body["has_newer_data"] is True

    empty_week = client.get(
        f"/usage/{family['child']['id']}/apps/com.example.older/history",
        headers=family["parent_headers"],
        params={"week_offset": 1, "tz_offset_mins": 0},
    )
    assert empty_week.status_code == 200, empty_week.text
    empty_body = empty_week.json()
    assert len(empty_body["days"]) == 7
    assert all(day["duration_mins"] == 0 for day in empty_body["days"])
    assert empty_body["has_older_data"] is True


def test_child_my_history_routes_precede_parent_id_routes_and_daily_stats(
    client: TestClient,
    session: Session,
) -> None:
    family = _paired_family(client, "child-my-history")
    today = datetime.now(timezone.utc).date()
    session.add_all(
        [
            _usage_row(
                family["device_id"],
                "com.example.reader",
                today,
                15,
                3,
            ),
            DeviceDailyStat(
                device_id=family["device_id"],
                stat_date=today,
                unlock_count=22,
            ),
        ]
    )
    session.commit()

    app_history = client.get(
        "/usage/my/apps/com.example.reader/history",
        headers=family["child_headers"],
    )
    daily_stats = client.get(
        "/usage/my/daily-stats",
        headers=family["child_headers"],
    )
    assert app_history.status_code == 200, app_history.text
    assert daily_stats.status_code == 200, daily_stats.text
    assert len(app_history.json()["days"]) == 7
    assert len(daily_stats.json()["days"]) == 7
    today_stats = next(day for day in daily_stats.json()["days"] if day["is_today"])
    assert today_stats["unlock_count"] == 22
    assert today_stats["total_mins"] == 15
    assert daily_stats.json()["avg_unlocks_14d"] == 22

    parent_app_history = client.get(
        "/usage/my/apps/com.example.reader/history",
        headers=family["parent_headers"],
    )
    parent_daily_stats = client.get(
        "/usage/my/daily-stats",
        headers=family["parent_headers"],
    )
    assert parent_app_history.status_code == 403
    assert parent_daily_stats.status_code == 403


def test_history_routes_validate_week_and_timezone_offsets(client: TestClient) -> None:
    family = _paired_family(client, "history-bounds")
    invalid_week = client.get(
        "/usage/my/daily-stats",
        headers=family["child_headers"],
        params={"week_offset": 13},
    )
    invalid_timezone = client.get(
        "/usage/my/daily-stats",
        headers=family["child_headers"],
        params={"tz_offset_mins": 841},
    )
    assert invalid_week.status_code == 422
    assert invalid_timezone.status_code == 422


def test_parent_history_and_daily_stats_keep_consent_and_family_gates(
    client: TestClient,
) -> None:
    owner_family = _paired_family(client, "history-owner")
    other_family = _paired_family(client, "history-other")
    app_path = (
        f"/usage/{owner_family['child']['id']}/apps/"
        "com.example.reader/history"
    )
    stats_path = f"/usage/{owner_family['child']['id']}/daily-stats"

    for path in (app_path, stats_path):
        revoked = client.get(path, headers=owner_family["parent_headers"])
        assert revoked.status_code == 403, revoked.text

    _grant_usage(client, owner_family)
    _grant_usage(client, other_family)
    for suffix in (
        f"/apps/com.example.reader/history",
        "/daily-stats",
    ):
        cross_family = client.get(
            f"/usage/{other_family['child']['id']}{suffix}",
            headers=owner_family["parent_headers"],
        )
        assert cross_family.status_code == 404, cross_family.text
