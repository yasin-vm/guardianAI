from __future__ import annotations

from typing import Any

import pytest
from fastapi.testclient import TestClient
from sqlmodel import Session, select

from app.db.models import (
    Alert,
    AlertSeverity,
    AuditLog,
    AuditResult,
    ConsentPermission,
    ConsentStatus,
    FlaggedNotificationAlert,
    NotificationSeverity,
    SosEvent,
    User,
    UserRole,
)


def _family(client: TestClient, suffix: str) -> dict[str, Any]:
    parent_response = client.post(
        "/auth/register",
        json={
            "name": f"Parent {suffix}",
            "email": f"m8parent_{suffix}@example.com",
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
            "email": f"m8child_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "CHILD",
        },
    )
    assert child_response.status_code == 201, child_response.text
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
        "parent_id": parent["user"]["id"],
        "child_id": child["user"]["id"],
        "device_id": paired.json()["device_id"],
    }


def _location_update(
    client: TestClient,
    family: dict[str, Any],
    latitude: float,
    longitude: float,
) -> Any:
    return client.post(
        "/location/update",
        json={
            "device_id": family["device_id"],
            "latitude": latitude,
            "longitude": longitude,
            "battery_level": 80,
        },
        headers=family["child_headers"],
    )


def _grant_location(client: TestClient, family: dict[str, Any]) -> None:
    response = client.put(
        "/consent/live_location",
        json={"status": "GRANTED"},
        headers=family["child_headers"],
    )
    assert response.status_code == 200, response.text


def test_parent_geofence_crud_is_family_scoped_and_child_filterable(
    client: TestClient,
) -> None:
    family = _family(client, "geofencecrud")
    other_family = _family(client, "geofenceother")
    body = {
        "name": "Home",
        "latitude": 37.4219,
        "longitude": -122.084,
        "radius_meters": 250,
        "notify_on_entry": True,
        "notify_on_exit": False,
    }
    created = client.post(
        f"/location/geofences/{family['child_id']}",
        json=body,
        headers=family["parent_headers"],
    )
    assert created.status_code == 201, created.text
    geofence = created.json()
    assert set(geofence) == {
        "id",
        "family_id",
        "child_user_id",
        "name",
        "latitude",
        "longitude",
        "radius_meters",
        "notify_on_entry",
        "notify_on_exit",
        "is_active",
        "zone_type",
        "polygon_points",
        "created_at",
    }
    assert geofence["child_user_id"] == family["child_id"]
    assert geofence["family_id"] > 0

    listed = client.get(
        f"/location/geofences/{family['child_id']}",
        headers=family["parent_headers"],
    )
    assert listed.status_code == 200
    assert [entry["id"] for entry in listed.json()] == [geofence["id"]]
    assert client.get(
        f"/location/geofences/{other_family['child_id']}",
        headers=other_family["parent_headers"],
    ).json() == []
    assert client.get(
        f"/location/geofences/{other_family['child_id']}",
        headers=family["parent_headers"],
    ).status_code == 404
    assert client.post(
        f"/location/geofences/{other_family['child_id']}",
        json=body,
        headers=family["parent_headers"],
    ).status_code == 404

    updated = client.patch(
        f"/location/geofences/{geofence['id']}",
        json={"is_active": False, "radius_meters": 300},
        headers=family["parent_headers"],
    )
    assert updated.status_code == 200, updated.text
    assert updated.json()["is_active"] is False
    assert updated.json()["radius_meters"] == 300

    assert client.patch(
        f"/location/geofences/{geofence['id']}",
        json={"name": "Not yours"},
        headers=other_family["parent_headers"],
    ).status_code == 404
    assert client.delete(
        f"/location/geofences/{geofence['id']}",
        headers=other_family["parent_headers"],
    ).status_code == 404
    deleted = client.delete(
        f"/location/geofences/{geofence['id']}",
        headers=family["parent_headers"],
    )
    assert deleted.status_code == 204
    assert session_geofences(
        client, family["parent_headers"], family["child_id"]
    ) == []


def test_child_map_read_is_limited_to_own_location_and_active_zones(
    client: TestClient,
) -> None:
    family = _family(client, "childmap")
    other_family = _family(client, "childmapother")
    child_id = family["child_id"]
    created = client.post(
        f"/location/geofences/{child_id}",
        json={
            "name": "Home",
            "latitude": 37.4,
            "longitude": -122.1,
            "radius_meters": 250,
        },
        headers=family["parent_headers"],
    )
    assert created.status_code == 201, created.text
    inactive = client.patch(
        f"/location/geofences/{created.json()['id']}",
        json={"is_active": False},
        headers=family["parent_headers"],
    )
    assert inactive.status_code == 200
    active = client.post(
        f"/location/geofences/{child_id}",
        json={
            "name": "School",
            "latitude": 37.5,
            "longitude": -122.2,
            "radius_meters": 300,
            "zone_type": "SAFE",
        },
        headers=family["parent_headers"],
    )
    assert active.status_code == 201, active.text
    _grant_location(client, family)
    assert _location_update(client, family, 37.4, -122.1).status_code == 200

    own_map = client.get(
        f"/location/{child_id}/map",
        headers=family["child_headers"],
    )
    assert own_map.status_code == 200, own_map.text
    assert own_map.json()["child_user_id"] == child_id
    assert own_map.json()["devices"][0]["latest_lat"] == 37.4
    assert [zone["name"] for zone in own_map.json()["geofences"]] == ["School"]

    assert client.get(
        f"/location/{child_id}/map",
        headers=other_family["child_headers"],
    ).status_code == 403
    assert client.get(
        f"/location/{other_family['child_id']}/map",
        headers=family["child_headers"],
    ).status_code == 403
    assert client.get(
        f"/location/{child_id}/map",
        headers=family["parent_headers"],
    ).status_code == 403
    assert client.post(
        f"/location/geofences/{child_id}",
        json={
            "name": "Child write",
            "latitude": 0,
            "longitude": 0,
            "radius_meters": 100,
        },
        headers=family["child_headers"],
    ).status_code == 403


def test_parent_location_sharing_is_opt_in_and_family_scoped(
    client: TestClient,
) -> None:
    family = _family(client, "parentshare")
    other_family = _family(client, "parentshareother")
    own_map_url = f"/location/{family['child_id']}/map"

    sharing = client.get(
        "/location/parent/sharing",
        headers=family["parent_headers"],
    )
    assert sharing.status_code == 200
    assert sharing.json() == {"enabled": False}
    assert client.get(
        own_map_url,
        headers=family["child_headers"],
    ).json()["parent_location"] is None
    assert client.post(
        "/location/parent/report",
        json={"lat": 37.4, "lng": -122.1},
        headers=family["parent_headers"],
    ).status_code == 403

    assert client.put(
        "/location/parent/sharing",
        json={"enabled": True},
        headers=family["parent_headers"],
    ).json() == {"enabled": True}
    report = client.post(
        "/location/parent/report",
        json={"lat": 37.4, "lng": -122.1},
        headers=family["parent_headers"],
    )
    assert report.status_code == 200, report.text

    own_map = client.get(own_map_url, headers=family["child_headers"])
    assert own_map.status_code == 200, own_map.text
    assert own_map.json()["parent_location"]["display_name"] == "Parent parentshare"
    assert own_map.json()["parent_location"]["lat"] == 37.4
    assert own_map.json()["parent_location"]["lng"] == -122.1
    other_map = client.get(
        f"/location/{other_family['child_id']}/map",
        headers=other_family["child_headers"],
    )
    assert other_map.status_code == 200, other_map.text
    assert other_map.json()["parent_location"] is None

    assert client.put(
        "/location/parent/sharing",
        json={"enabled": False},
        headers=family["parent_headers"],
    ).json() == {"enabled": False}
    assert client.get(
        own_map_url,
        headers=family["child_headers"],
    ).json()["parent_location"] is None
    assert client.put(
        "/location/parent/sharing",
        json={"enabled": True},
        headers=family["child_headers"],
    ).status_code == 403
    assert client.post(
        "/location/parent/report",
        json={"lat": 37.4, "lng": -122.1},
        headers=family["child_headers"],
    ).status_code == 403


def session_geofences(
    client: TestClient, headers: dict[str, str], child_user_id: int
) -> list[Any]:
    response = client.get(
        f"/location/geofences/{child_user_id}", headers=headers
    )
    assert response.status_code == 200
    return response.json()


@pytest.mark.parametrize(
    "body",
    [
        {
            "name": "Bad latitude",
            "latitude": 91,
            "longitude": 0,
            "radius_meters": 100,
        },
        {
            "name": "Bad longitude",
            "latitude": 0,
            "longitude": 181,
            "radius_meters": 100,
        },
        {
            "name": "Too small",
            "latitude": 0,
            "longitude": 0,
            "radius_meters": 99,
        },
        {
            "name": "Too large",
            "latitude": 0,
            "longitude": 0,
            "radius_meters": 1001,
        },
    ],
)
def test_geofence_validation_and_role_denial(
    client: TestClient, body: dict[str, Any]
) -> None:
    family = _family(client, f"geofencevalidation{body['name'].replace(' ', '')}")
    assert client.post(
        f"/location/geofences/{family['child_id']}",
        json=body,
        headers=family["parent_headers"],
    ).status_code == 422
    assert client.post(
        f"/location/geofences/{family['child_id']}",
        json={
            "name": "Valid",
            "latitude": 0,
            "longitude": 0,
            "radius_meters": 100,
        },
        headers=family["child_headers"],
    ).status_code == 403
    assert client.get(
        f"/location/geofences/{family['child_id']}", headers=family["child_headers"]
    ).status_code == 403


def test_geofence_transitions_alert_once_and_require_live_location_consent(
    client: TestClient, session: Session, monkeypatch: pytest.MonkeyPatch
) -> None:
    family = _family(client, "geofencetransitions")
    notifications: list[tuple[int, str, str, str]] = []
    child_notifications: list[tuple[int, str, str, str]] = []

    def capture_notification(
        _session: Session,
        family_id: int,
        *,
        title: str,
        body: str,
        data_type: str,
    ) -> None:
        notifications.append((family_id, data_type, title, body))

    monkeypatch.setattr(
        "app.routers.location.send_family_notification",
        capture_notification,
    )

    def capture_child_notification(
        _session: Session,
        child_user_id: int,
        *,
        title: str,
        body: str,
        data_type: str,
    ) -> None:
        child_notifications.append((child_user_id, data_type, title, body))

    monkeypatch.setattr(
        "app.routers.location.send_child_notification",
        capture_child_notification,
    )
    created = client.post(
        f"/location/geofences/{family['child_id']}",
        json={
            "name": "School",
            "latitude": 0,
            "longitude": 0,
            "radius_meters": 100,
            "notify_on_entry": True,
            "notify_on_exit": True,
        },
        headers=family["parent_headers"],
    )
    assert created.status_code == 201, created.text

    assert _location_update(client, family, 0, 0.003).status_code == 403
    _grant_location(client, family)
    assert _location_update(client, family, 0, 0.003).status_code == 200
    assert _location_update(client, family, 0, 0).status_code == 200
    assert _location_update(client, family, 0, 0).status_code == 200
    assert _location_update(client, family, 0, 0.003).status_code == 200
    restricted = client.post(
        f"/location/geofences/{family['child_id']}",
        json={
            "name": "No-go",
            "latitude": 0,
            "longitude": 0.006,
            "radius_meters": 100,
            "notify_on_entry": True,
            "notify_on_exit": False,
            "zone_type": "RESTRICTED",
        },
        headers=family["parent_headers"],
    )
    assert restricted.status_code == 201, restricted.text
    assert _location_update(client, family, 0, 0.006).status_code == 200

    # Assert by child/type rather than depending on unrelated family alerts.
    transitions = session.exec(
        select(Alert).where(
            Alert.child_user_id == family["child_id"],
            Alert.alert_type.in_(
                ["GEOFENCE_ENTRY", "GEOFENCE_EXIT", "RESTRICTED_ZONE_ENTRY"]
            ),
        )
        .order_by(Alert.id)
    ).all()
    assert [alert.alert_type for alert in transitions] == [
        "GEOFENCE_ENTRY",
        "GEOFENCE_EXIT",
        "RESTRICTED_ZONE_ENTRY",
    ]
    assert [alert.severity for alert in transitions] == [
        AlertSeverity.WARNING,
        AlertSeverity.CRITICAL,
        AlertSeverity.CRITICAL,
    ]
    assert [(item[1], item[2], item[3]) for item in notifications] == [
        ("GEOFENCE_ENTRY", "Safe zone entered", "School"),
        ("GEOFENCE_EXIT", "Stay-in zone alert", "Left School (Stay-in zone)."),
        (
            "RESTRICTED_ZONE_ENTRY",
            "Restricted zone alert",
            "Entered restricted area (No-go).",
        ),
    ]
    assert [(item[1], item[2], item[3]) for item in child_notifications] == [
        (
            "GEOFENCE_EXIT",
            "Stay-in zone alert",
            "You left School — please return to a safe zone.",
        ),
        (
            "RESTRICTED_ZONE_ENTRY",
            "Restricted zone alert",
            "You entered a restricted area (No-go) — "
            "please leave and head to a safe zone.",
        ),
    ]

    revoked = client.put(
        "/consent/live_location",
        json={"status": "REVOKED"},
        headers=family["child_headers"],
    )
    assert revoked.status_code == 200
    denied = _location_update(client, family, 0, 0)
    assert denied.status_code == 403
    assert len(
        session.exec(
            select(Alert).where(
                Alert.child_user_id == family["child_id"],
                Alert.alert_type.in_(
                    ["GEOFENCE_ENTRY", "GEOFENCE_EXIT", "RESTRICTED_ZONE_ENTRY"]
                ),
            )
        ).all()
    ) == 3


def test_sos_works_without_location_consent_and_is_auditable(
    client: TestClient, session: Session, monkeypatch: pytest.MonkeyPatch
) -> None:
    family = _family(client, "sos")
    notifications: list[tuple[int, str, str, str]] = []

    def capture_notification(
        _session: Session,
        family_id: int,
        *,
        title: str,
        body: str,
        data_type: str,
    ) -> None:
        notifications.append((family_id, data_type, title, body))

    monkeypatch.setattr(
        "app.routers.location.send_family_notification",
        capture_notification,
    )
    created = client.post(
        "/location/sos",
        json={
            "latitude": 51.5,
            "longitude": -0.12,
            "accuracy_meters": 8.5,
            "note": "Please call me",
        },
        headers=family["child_headers"],
    )
    assert created.status_code == 201, created.text
    event = created.json()
    assert set(event) == {
        "id",
        "family_id",
        "child_user_id",
        "latitude",
        "longitude",
        "accuracy_meters",
        "note",
        "resolved",
        "created_at",
        "resolved_at",
    }
    assert event["child_user_id"] == family["child_id"]
    assert event["resolved"] is False
    assert len(notifications) == 1
    assert notifications[0][1:] == (
        "SOS_EMERGENCY",
        "Emergency SOS",
        "A child has sent an emergency SOS.",
    )
    assert session.exec(
        select(ConsentPermission).where(
            ConsentPermission.child_user_id == family["child_id"],
            ConsentPermission.permission_type == "live_location",
        )
    ).one().status == ConsentStatus.REVOKED
    alert = session.exec(
        select(Alert).where(
            Alert.child_user_id == family["child_id"],
            Alert.alert_type == "SOS",
        )
    ).one()
    assert alert.severity == AlertSeverity.CRITICAL
    assert "51.500000, -0.120000" in alert.message
    assert "Please call me" not in alert.message

    created_audit = session.exec(
        select(AuditLog).where(
            AuditLog.child_user_id == family["child_id"],
            AuditLog.action == "SOS_TRIGGERED",
            AuditLog.resource == "emergency_sos",
        )
    ).one()
    assert created_audit.result == AuditResult.ALLOWED
    assert created_audit.actor_user_id == family["child_id"]

    parent = session.get(User, family["parent_id"])
    assert parent is not None and parent.family_id is not None
    sibling = User(
        family_id=parent.family_id,
        role=UserRole.CHILD,
        name="Sibling",
        email="m8sos-sibling@example.com",
        password_hash="not-used",
    )
    session.add(sibling)
    session.commit()
    session.refresh(sibling)
    assert sibling.id is not None
    sibling_event = SosEvent(
        family_id=parent.family_id,
        child_user_id=sibling.id,
        note="Sibling SOS",
    )
    session.add(sibling_event)
    session.commit()
    session.refresh(sibling_event)
    assert sibling_event.id is not None

    listed = client.get(
        f"/location/sos/{family['child_id']}",
        headers=family["parent_headers"],
    )
    assert listed.status_code == 200
    assert listed.json() == [event]
    read_audits = session.exec(
        select(AuditLog).where(AuditLog.action == "READ:emergency_sos")
    ).all()
    assert len(read_audits) == 1
    assert read_audits[0].actor_user_id == family["parent_id"]
    assert read_audits[0].child_user_id == family["child_id"]
    child_audit = client.get(
        "/consent/audit-log", headers=family["child_headers"]
    )
    assert child_audit.status_code == 200
    assert any(
        row["action"] == "READ:emergency_sos"
        and row["resource"] == "emergency_sos"
        and row["result"] == "ALLOWED"
        and row["actor_user_id"] == family["parent_id"]
        and row["actor_role"] == "PARENT"
        for row in child_audit.json()
    )

    resolved = client.post(
        f"/location/sos/{event['id']}/resolve",
        headers=family["parent_headers"],
    )
    assert resolved.status_code == 200, resolved.text
    assert resolved.json()["resolved"] is True
    assert resolved.json()["resolved_at"] is not None
    stored = session.get(SosEvent, event["id"])
    assert stored is not None and stored.resolved is True
    resolution_audit = session.exec(
        select(AuditLog).where(
            AuditLog.child_user_id == family["child_id"],
            AuditLog.action == "RESOLVE:emergency_sos",
            AuditLog.result == AuditResult.ALLOWED,
        )
    ).one()
    assert resolution_audit.actor_user_id == family["parent_id"]
    assert resolution_audit.resource == "emergency_sos"
    session.refresh(alert)
    assert alert.is_read is True


def test_sos_succeeds_when_fcm_is_unconfigured(
    client: TestClient,
    session: Session,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    family = _family(client, "sosnofcm")
    parent = session.get(User, family["parent_id"])
    assert parent is not None
    parent.fcm_token = "test-parent-token"
    session.add(parent)
    session.commit()

    calls = 0
    from app.services import fcm_service
    from app.routers import location as location_router

    original_send_family_notification = location_router.send_family_notification

    def observe_notification(
        db_session: Session,
        family_id: int,
        *,
        title: str,
        body: str,
        data_type: str,
    ) -> None:
        nonlocal calls
        calls += 1
        original_send_family_notification(
            db_session,
            family_id,
            title=title,
            body=body,
            data_type=data_type,
        )

    monkeypatch.setattr(location_router, "send_family_notification", observe_notification)
    monkeypatch.setattr(fcm_service, "_get_firebase_app", lambda: None)

    response = client.post(
        "/location/sos",
        json={"note": "The user-supplied note must not be sent as push content."},
        headers=family["child_headers"],
    )

    assert response.status_code == 201, response.text
    assert calls == 1


def test_sos_validation_family_scope_and_role_denial(
    client: TestClient, session: Session
) -> None:
    family = _family(client, "sosaccess")
    other_family = _family(client, "sosother")
    assert client.post(
        "/location/sos",
        json={"latitude": 10},
        headers=family["child_headers"],
    ).status_code == 422
    assert client.post(
        "/location/sos",
        json={"latitude": 91, "longitude": 0},
        headers=family["child_headers"],
    ).status_code == 422
    assert client.post(
        "/location/sos",
        json={"latitude": 10, "longitude": 20, "accuracy_meters": -1},
        headers=family["child_headers"],
    ).status_code == 422
    assert client.post(
        "/location/sos",
        json={},
        headers=family["parent_headers"],
    ).status_code == 403

    created = client.post(
        "/location/sos",
        json={"note": "Need help"},
        headers=family["child_headers"],
    )
    assert created.status_code == 201, created.text
    event_id = created.json()["id"]
    alert = session.exec(
        select(Alert).where(
            Alert.child_user_id == family["child_id"],
            Alert.alert_type == "SOS",
        )
    ).one()
    assert alert.severity == AlertSeverity.CRITICAL
    assert "Location unavailable" in alert.message
    assert "Need help" not in alert.message
    assert client.get(
        f"/location/sos/{family['child_id']}",
        headers=family["child_headers"],
    ).status_code == 403
    assert client.get(
        f"/location/sos/{other_family['child_id']}",
        headers=other_family["parent_headers"],
    ).json() == []
    assert client.get(
        f"/location/sos/{family['child_id']}",
        headers=other_family["parent_headers"],
    ).status_code == 404
    assert client.post(
        f"/location/sos/{event_id}/resolve",
        headers=other_family["parent_headers"],
    ).status_code == 404
    assert session.get(SosEvent, event_id).resolved is False
    assert client.post(
        "/location/sos/999999/resolve",
        headers=family["parent_headers"],
    ).status_code == 404


def test_flagged_notification_ack_requires_family_and_consent(
    client: TestClient, session: Session
) -> None:
    family = _family(client, "ack")
    other_family = _family(client, "ackother")
    alert = FlaggedNotificationAlert(
        child_user_id=family["child_id"],
        source_app="Chat",
        scrubbed_excerpt="A safe excerpt",
        severity=NotificationSeverity.MEDIUM,
        category="harassment",
        confidence=0.8,
    )
    session.add(alert)
    session.commit()
    session.refresh(alert)
    assert alert.id is not None

    denied = client.post(
        f"/ai/flagged/{alert.id}/ack",
        headers=family["parent_headers"],
    )
    assert denied.status_code == 403
    assert session.get(FlaggedNotificationAlert, alert.id).parent_ack is False

    granted = client.put(
        "/consent/notification_content",
        json={"status": "GRANTED"},
        headers=family["child_headers"],
    )
    assert granted.status_code == 200
    acknowledged = client.post(
        f"/ai/flagged/{alert.id}/ack",
        headers=family["parent_headers"],
    )
    assert acknowledged.status_code == 200, acknowledged.text
    assert acknowledged.json()["parent_ack"] is True
    assert acknowledged.json()["id"] == alert.id

    assert client.post(
        f"/ai/flagged/{alert.id}/ack",
        headers=other_family["parent_headers"],
    ).status_code == 404
    assert client.post(
        f"/ai/flagged/{alert.id}/ack",
        headers=family["child_headers"],
    ).status_code == 403
    audit = session.exec(
        select(AuditLog).where(
            AuditLog.child_user_id == family["child_id"],
            AuditLog.action == "ACK:notification_content",
        )
    ).all()
    assert [entry.result for entry in audit] == [
        AuditResult.DENIED,
        AuditResult.ALLOWED,
    ]
