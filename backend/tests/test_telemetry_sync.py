from datetime import datetime, time, timedelta, timezone
from typing import Any, TypedDict

import pytest
from fastapi.testclient import TestClient
from sqlmodel import Session, select

from app.db.models import (
    ConsentStatus,
    Device,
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
    payload = {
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
    parent, parent_headers = _register_user(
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
    assert paired.status_code == 201
    return {
        "child": child,
        "child_headers": child_headers,
        "parent_headers": parent_headers,
        "device_id": paired.json()["device_id"],
    }


def _grant_consent(
    client: TestClient,
    family: PairedFamily,
    permission: str,
) -> None:
    response = client.put(
        f"/consent/{permission}",
        json={"status": ConsentStatus.GRANTED.value},
        headers=family["child_headers"],
    )
    assert response.status_code == 200


def _usage_payload(device_id: int) -> dict[str, Any]:
    recorded_at = datetime.now(timezone.utc)
    return {
        "device_id": device_id,
        "entries": [
            {
                "app_name": "Study App",
                "package_name": "com.example.study",
                "category": "education",
                "duration_mins": 25,
                "recorded_at": recorded_at.isoformat(),
                "usage_date": recorded_at.date().isoformat(),
            }
        ],
    }


def _location_payload(device_id: int) -> dict[str, Any]:
    return {
        "device_id": device_id,
        "latitude": 12.9716,
        "longitude": 77.5946,
        "battery_level": 82,
    }


def test_child_usage_sync_accepts_batched_entries_when_consented(
    client: TestClient,
    session: Session,
) -> None:
    family = _paired_family(client, "usage")
    _grant_consent(client, family, PermissionType.usage_summary.value)

    response = client.post(
        "/usage/sync",
        json=_usage_payload(family["device_id"]),
        headers=family["child_headers"],
    )

    assert response.status_code == 201, response.text
    assert response.json() == {"device_id": family["device_id"], "accepted_count": 1}
    entries = session.exec(select(UsageLog)).all()
    assert len(entries) == 1
    assert entries[0].device_id == family["device_id"]
    assert entries[0].duration_mins == 25
    assert entries[0].usage_date == datetime.now(timezone.utc).date()


def test_usage_sync_upserts_authoritative_totals_and_keeps_days_separate(
    client: TestClient,
    session: Session,
) -> None:
    family = _paired_family(client, "daily-upsert")
    _grant_consent(client, family, PermissionType.usage_summary.value)
    today = datetime.now(timezone.utc).date()
    yesterday = today - timedelta(days=1)
    recorded_at = datetime.now(timezone.utc).isoformat()

    def sync_total(day: str, duration: int) -> None:
        response = client.post(
            "/usage/sync",
            json={
                "device_id": family["device_id"],
                "entries": [
                    {
                        "app_name": "Study App",
                        "package_name": "com.example.study",
                        "category": "productivity",
                        "duration_mins": duration,
                        "recorded_at": recorded_at,
                        "usage_date": day,
                    }
                ],
            },
            headers=family["child_headers"],
        )
        assert response.status_code == 201, response.text

    sync_total(today.isoformat(), 25)
    sync_total(today.isoformat(), 40)
    sync_total(yesterday.isoformat(), 90)

    saved = session.exec(select(UsageLog).order_by(UsageLog.usage_date)).all()
    assert [(entry.usage_date, entry.duration_mins) for entry in saved] == [
        (yesterday, 90),
        (today, 40),
    ]

    response = client.get(
        f"/usage/{family['child']['id']}",
        params={"tz_offset_mins": 0},
        headers=family["parent_headers"],
    )
    assert response.status_code == 200, response.text
    assert response.json()["total_mins"] == 40


def test_parent_cannot_upload_child_telemetry(client: TestClient) -> None:
    family = _paired_family(client, "parent")
    _grant_consent(client, family, PermissionType.usage_summary.value)
    _grant_consent(client, family, PermissionType.live_location.value)

    usage = client.post(
        "/usage/sync",
        json=_usage_payload(family["device_id"]),
        headers=family["parent_headers"],
    )
    location = client.post(
        "/location/update",
        json=_location_payload(family["device_id"]),
        headers=family["parent_headers"],
    )

    assert usage.status_code == 403
    assert location.status_code == 403


def test_telemetry_sync_rejects_another_familys_device(client: TestClient) -> None:
    first = _paired_family(client, "first")
    second = _paired_family(client, "second")
    _grant_consent(client, first, PermissionType.usage_summary.value)
    _grant_consent(client, first, PermissionType.live_location.value)

    usage = client.post(
        "/usage/sync",
        json=_usage_payload(second["device_id"]),
        headers=first["child_headers"],
    )
    location = client.post(
        "/location/update",
        json=_location_payload(second["device_id"]),
        headers=first["child_headers"],
    )

    assert usage.status_code == 404, usage.text
    assert location.status_code == 404


def test_revoked_consent_blocks_usage_and_location_updates(
    client: TestClient,
    session: Session,
) -> None:
    family = _paired_family(client, "revoked")

    usage = client.post(
        "/usage/sync",
        json=_usage_payload(family["device_id"]),
        headers=family["child_headers"],
    )
    location = client.post(
        "/location/update",
        json=_location_payload(family["device_id"]),
        headers=family["child_headers"],
    )

    assert usage.status_code == 403, usage.text
    assert location.status_code == 403
    assert session.exec(select(UsageLog)).all() == []
    device = session.get(Device, family["device_id"])
    assert device is not None
    assert device.latest_lat is None
    assert device.latest_lng is None


def test_child_location_update_requires_consent_and_updates_owned_device(
    client: TestClient,
    session: Session,
) -> None:
    family = _paired_family(client, "location")
    _grant_consent(client, family, PermissionType.live_location.value)

    response = client.post(
        "/location/update",
        json=_location_payload(family["device_id"]),
        headers=family["child_headers"],
    )

    assert response.status_code == 200
    body = response.json()
    assert body["device_id"] == family["device_id"]
    assert body["latest_lat"] == pytest.approx(12.9716)
    assert body["latest_lng"] == pytest.approx(77.5946)
    assert body["battery_level"] == 82
    assert body["last_seen_at"]
    device = session.get(Device, family["device_id"])
    assert device is not None
    assert device.last_seen_at is not None
    live = client.get(
        f"/location/{family['child']['id']}/live",
        headers=family["parent_headers"],
    )
    assert live.status_code == 200, live.text
    live_device = live.json()["devices"][0]
    assert live_device["device_id"] == family["device_id"]
    assert live_device["latest_lat"] == pytest.approx(12.9716)
    assert live_device["latest_lng"] == pytest.approx(77.5946)
    assert live_device["battery_level"] == 82
    def as_utc(value: str) -> datetime:
        timestamp = datetime.fromisoformat(value.replace("Z", "+00:00"))
        if timestamp.tzinfo is None:
            timestamp = timestamp.replace(tzinfo=timezone.utc)
        return timestamp.astimezone(timezone.utc)

    assert as_utc(live_device["last_seen_at"]) == as_utc(body["last_seen_at"])


@pytest.mark.parametrize("tz_offset_mins", [-300, 330])
def test_parent_usage_is_local_day_and_summed_per_package(
    client: TestClient,
    tz_offset_mins: int,
) -> None:
    family = _paired_family(client, f"localday{tz_offset_mins}")
    _grant_consent(client, family, PermissionType.usage_summary.value)
    local_timezone = timezone(timedelta(minutes=tz_offset_mins))
    now = datetime.now(timezone.utc)
    start_of_local_day = datetime.combine(
        now.astimezone(local_timezone).date(),
        time.min,
        tzinfo=local_timezone,
    ).astimezone(timezone.utc)
    elapsed_today = max(now - start_of_local_day, timedelta(seconds=1))
    first_recorded_at = start_of_local_day + elapsed_today / 3
    latest_recorded_at = start_of_local_day + elapsed_today * 2 / 3
    entries = [
        {
            "app_name": "Study App",
            "package_name": "com.example.study",
            "category": "productivity",
            "duration_mins": 25,
            "recorded_at": first_recorded_at.isoformat(),
            "usage_date": now.astimezone(local_timezone).date().isoformat(),
        },
        {
            "app_name": "Video App",
            "package_name": "com.example.video",
            "category": "entertainment",
            "duration_mins": 20,
            "recorded_at": latest_recorded_at.isoformat(),
            "usage_date": now.astimezone(local_timezone).date().isoformat(),
        },
        {
            "app_name": "Yesterday App",
            "package_name": "com.example.yesterday",
            "category": "productivity",
            "duration_mins": 90,
            "recorded_at": (start_of_local_day - timedelta(seconds=1)).isoformat(),
            "usage_date": (
                now.astimezone(local_timezone).date() - timedelta(days=1)
            ).isoformat(),
        },
    ]
    synced = client.post(
        "/usage/sync",
        json={"device_id": family["device_id"], "entries": entries},
        headers=family["child_headers"],
    )
    assert synced.status_code == 201, synced.text

    response = client.get(
        f"/usage/{family['child']['id']}",
        params={"tz_offset_mins": tz_offset_mins},
        headers=family["parent_headers"],
    )

    assert response.status_code == 200, response.text
    body = response.json()
    assert body["total_mins"] == 45
    assert [
        (entry["package_name"], entry["duration_mins"])
        for entry in body["entries"]
    ] == [
        ("com.example.study", 25),
        ("com.example.video", 20),
    ]


def test_parent_usage_uses_latest_device_and_keeps_sibling_children_separate(
    client: TestClient,
) -> None:
    family = _paired_family(client, "latest-device")
    _grant_consent(client, family, PermissionType.usage_summary.value)

    pairing_code = client.post(
        "/family/pairing-code",
        headers=family["parent_headers"],
    ).json()["pairing_code"]
    second_device = client.post(
        "/family/pair",
        json={"pairing_code": pairing_code, "device_name": "Current device"},
        headers=family["child_headers"],
    )
    assert second_device.status_code == 201, second_device.text

    def sync_total(
        device_id: int,
        duration_mins: int,
        child_headers: dict[str, str],
    ) -> None:
        payload = _usage_payload(device_id)
        payload["entries"][0]["duration_mins"] = duration_mins
        response = client.post(
            "/usage/sync",
            json=payload,
            headers=child_headers,
        )
        assert response.status_code == 201, response.text

    sync_total(family["device_id"], 21, family["child_headers"])
    sync_total(
        second_device.json()["device_id"],
        7,
        family["child_headers"],
    )

    sibling_user, sibling_headers = _register_user(
        client,
        name="Sibling",
        email="sibling_latest_device@example.com",
        role="CHILD",
    )
    sibling_pairing_code = client.post(
        "/family/pairing-code",
        headers=family["parent_headers"],
    ).json()["pairing_code"]
    sibling_device = client.post(
        "/family/pair",
        json={"pairing_code": sibling_pairing_code, "device_name": "Sibling device"},
        headers=sibling_headers,
    )
    assert sibling_device.status_code == 201, sibling_device.text
    sibling = {
        "child": sibling_user,
        "child_headers": sibling_headers,
        "parent_headers": family["parent_headers"],
        "device_id": sibling_device.json()["device_id"],
    }
    _grant_consent(client, sibling, PermissionType.usage_summary.value)
    sync_total(sibling["device_id"], 12, sibling_headers)

    child_usage = client.get(
        f"/usage/{family['child']['id']}",
        params={"tz_offset_mins": 0},
        headers=family["parent_headers"],
    )
    sibling_usage = client.get(
        f"/usage/{sibling_user['id']}",
        params={"tz_offset_mins": 0},
        headers=family["parent_headers"],
    )

    assert child_usage.status_code == 200, child_usage.text
    assert sibling_usage.status_code == 200, sibling_usage.text
    assert child_usage.json()["total_mins"] == 7
    assert sibling_usage.json()["total_mins"] == 12


def test_ist_usage_date_matches_local_today_when_recorded_at_is_utc_yesterday(
    client: TestClient,
) -> None:
    family = _paired_family(client, "ist-local-date")
    _grant_consent(client, family, PermissionType.usage_summary.value)
    ist = timezone(timedelta(minutes=330))
    local_today = datetime.now(timezone.utc).astimezone(ist).date()
    recorded_at = datetime.combine(local_today, time.min, tzinfo=ist).astimezone(
        timezone.utc
    ) + timedelta(minutes=1)
    assert recorded_at.date() < local_today

    synced = client.post(
        "/usage/sync",
        json={
            "device_id": family["device_id"],
            "entries": [
                {
                    "app_name": "Study App",
                    "package_name": "com.example.study",
                    "category": "productivity",
                    "duration_mins": 1,
                    "recorded_at": recorded_at.isoformat(),
                    "usage_date": local_today.isoformat(),
                }
            ],
        },
        headers=family["child_headers"],
    )
    assert synced.status_code == 201, synced.text

    response = client.get(
        f"/usage/{family['child']['id']}",
        params={"tz_offset_mins": 330},
        headers=family["parent_headers"],
    )

    assert response.status_code == 200, response.text
    assert response.json()["total_mins"] == 1


@pytest.mark.parametrize("tz_offset_mins", [-721, 841])
def test_parent_usage_rejects_out_of_range_timezone_offsets(
    client: TestClient,
    tz_offset_mins: int,
) -> None:
    family = _paired_family(client, f"invalidtz{tz_offset_mins}")
    _grant_consent(client, family, PermissionType.usage_summary.value)

    response = client.get(
        f"/usage/{family['child']['id']}",
        params={"tz_offset_mins": tz_offset_mins},
        headers=family["parent_headers"],
    )

    assert response.status_code == 422


def test_live_location_orders_devices_by_latest_non_null_last_seen(
    client: TestClient,
    session: Session,
) -> None:
    family = _paired_family(client, "locationorder")
    _grant_consent(client, family, PermissionType.live_location.value)
    older_time = datetime.now(timezone.utc) - timedelta(hours=2)
    older_device = session.get(Device, family["device_id"])
    assert older_device is not None
    older_device.last_seen_at = older_time
    session.add_all(
        [
            older_device,
            Device(
                child_user_id=family["child"]["id"],
                device_name="Newest device",
                latest_lat=37.0,
                latest_lng=-122.0,
                battery_level=64,
                last_seen_at=datetime.now(timezone.utc),
            ),
            Device(
                child_user_id=family["child"]["id"],
                device_name="Unseen device",
                last_seen_at=None,
            ),
        ]
    )
    session.commit()

    response = client.get(
        f"/location/{family['child']['id']}/live",
        headers=family["parent_headers"],
    )

    assert response.status_code == 200, response.text
    devices = response.json()["devices"]
    assert [device["device_name"] for device in devices] == [
        "Newest device",
        f"Device locationorder",
        "Unseen device",
    ]


def test_telemetry_requests_reject_extra_fields_and_invalid_values(
    client: TestClient,
) -> None:
    family = _paired_family(client, "validation")
    _grant_consent(client, family, PermissionType.usage_summary.value)
    _grant_consent(client, family, PermissionType.live_location.value)
    usage_payload = _usage_payload(family["device_id"])
    usage_payload["entries"][0]["unexpected"] = True
    invalid_location = _location_payload(family["device_id"])
    invalid_location["latitude"] = 91

    usage = client.post(
        "/usage/sync",
        json=usage_payload,
        headers=family["child_headers"],
    )
    location = client.post(
        "/location/update",
        json=invalid_location,
        headers=family["child_headers"],
    )

    assert usage.status_code == 422
    assert location.status_code == 422


def test_usage_sync_with_sync_date_prunes_stale_rows_for_that_day_only(
    client: TestClient,
    session: Session,
) -> None:
    family = _paired_family(client, "prune-day")
    _grant_consent(client, family, PermissionType.usage_summary.value)
    today = datetime.now(timezone.utc).date()
    yesterday = today - timedelta(days=1)
    recorded_at = datetime.now(timezone.utc).isoformat()

    # Sync yesterday's entry + two entries for today
    initial = client.post(
        "/usage/sync",
        json={
            "device_id": family["device_id"],
            "entries": [
                {
                    "app_name": "Yesterday App",
                    "package_name": "com.example.yesterday",
                    "category": "productivity",
                    "duration_mins": 50,
                    "recorded_at": (datetime.now(timezone.utc) - timedelta(days=1)).isoformat(),
                    "usage_date": yesterday.isoformat(),
                },
                {
                    "app_name": "Study App",
                    "package_name": "com.example.study",
                    "category": "productivity",
                    "duration_mins": 15,
                    "recorded_at": recorded_at,
                    "usage_date": today.isoformat(),
                },
                {
                    "app_name": "Stale App",
                    "package_name": "com.example.stale",
                    "category": "other",
                    "duration_mins": 5,
                    "recorded_at": recorded_at,
                    "usage_date": today.isoformat(),
                },
            ],
        },
        headers=family["child_headers"],
    )
    assert initial.status_code == 201, initial.text

    # Re-sync today with sync_date and only Study App -> Stale App is pruned, Yesterday stays
    pruned = client.post(
        "/usage/sync",
        json={
            "device_id": family["device_id"],
            "sync_date": today.isoformat(),
            "entries": [
                {
                    "app_name": "Study App",
                    "package_name": "com.example.study",
                    "category": "productivity",
                    "duration_mins": 18,
                    "recorded_at": recorded_at,
                    "usage_date": today.isoformat(),
                }
            ],
        },
        headers=family["child_headers"],
    )
    assert pruned.status_code == 201, pruned.text

    rows = session.exec(
        select(UsageLog).order_by(UsageLog.usage_date, UsageLog.package_name)
    ).all()
    assert [(r.usage_date, r.package_name, r.duration_mins) for r in rows] == [
        (yesterday, "com.example.yesterday", 50),
        (today, "com.example.study", 18),
    ]

    # Empty today batch with sync_date clears all today rows while preserving yesterday
    cleared = client.post(
        "/usage/sync",
        json={
            "device_id": family["device_id"],
            "sync_date": today.isoformat(),
            "entries": [],
        },
        headers=family["child_headers"],
    )
    assert cleared.status_code == 201, cleared.text

    remaining = session.exec(select(UsageLog)).all()
    assert [(r.usage_date, r.package_name, r.duration_mins) for r in remaining] == [
        (yesterday, "com.example.yesterday", 50),
    ]


def test_parent_usage_ignores_stale_device_active_app_and_normalizes_utc(
    client: TestClient,
) -> None:
    family = _paired_family(client, "stale-active")
    _grant_consent(client, family, PermissionType.usage_summary.value)
    now = datetime.now(timezone.utc)

    # Old device reports an active app
    assert (
        client.post(
            "/usage/sync",
            json={
                "device_id": family["device_id"],
                "entries": [],
                "active_package": "com.example.old",
                "active_app_name": "Old App",
                "active_since": now.isoformat(),
            },
            headers=family["child_headers"],
        ).status_code
        == 201
    )

    # Child re-pairs a newer device which is idle (active_package=None)
    pairing_code = client.post(
        "/family/pairing-code",
        headers=family["parent_headers"],
    ).json()["pairing_code"]
    newer_device = client.post(
        "/family/pair",
        json={"pairing_code": pairing_code, "device_name": "Newer device"},
        headers=family["child_headers"],
    )
    assert newer_device.status_code == 201
    newer_id = newer_device.json()["device_id"]

    assert (
        client.post(
            "/usage/sync",
            json={
                "device_id": newer_id,
                "sync_date": now.date().isoformat(),
                "entries": [
                    {
                        "app_name": "Study App",
                        "package_name": "com.example.study",
                        "category": "productivity",
                        "duration_mins": 10,
                        "recorded_at": now.isoformat(),
                        "usage_date": now.date().isoformat(),
                    }
                ],
                "active_package": None,
                "active_app_name": None,
                "active_since": None,
            },
            headers=family["child_headers"],
        ).status_code
        == 201
    )

    usage = client.get(
        f"/usage/{family['child']['id']}",
        params={"tz_offset_mins": 0},
        headers=family["parent_headers"],
    )
    assert usage.status_code == 200, usage.text
    body = usage.json()
    assert body["total_mins"] == 10
    assert body["active_app"] is None
    assert body["entries"][0]["recorded_at"].endswith("Z") or "+00:00" in body["entries"][0]["recorded_at"]
