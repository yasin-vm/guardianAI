from datetime import datetime, timedelta, timezone

from sqlmodel import Session, select

from app.db.models import (
    Alert,
    AlertSeverity,
    AuditLog,
    AuditResult,
    Device,
    Family,
    LocationHistory,
    User,
    UserRole,
)
from app.main import prune_expired_records


def test_retention_pruning_deletes_only_expired_location_and_read_records(
    session: Session,
) -> None:
    now = datetime(2026, 12, 30, tzinfo=timezone.utc)
    family = Family(family_name="Retention Test")
    session.add(family)
    session.commit()
    session.refresh(family)

    parent = User(
        family_id=family.id,
        role=UserRole.PARENT,
        name="Retention Parent",
        email="retention-parent@example.com",
        password_hash="test-hash",
    )
    child = User(
        family_id=family.id,
        role=UserRole.CHILD,
        name="Retention Child",
        email="retention-child@example.com",
        password_hash="test-hash",
    )
    session.add(parent)
    session.add(child)
    session.commit()
    session.refresh(parent)
    session.refresh(child)
    device = Device(child_user_id=child.id, device_name="Retention Device")
    session.add(device)
    session.commit()
    session.refresh(device)

    session.add_all(
        [
            LocationHistory(
                device_id=device.id,
                latitude=1,
                longitude=1,
                recorded_at=now - timedelta(days=31),
            ),
            LocationHistory(
                device_id=device.id,
                latitude=2,
                longitude=2,
                recorded_at=now - timedelta(days=29),
            ),
            Alert(
                family_id=family.id,
                child_user_id=child.id,
                alert_type="EXPIRED_READ",
                severity=AlertSeverity.INFO,
                message="Expired read alert",
                is_read=True,
                created_at=now - timedelta(days=31),
            ),
            Alert(
                family_id=family.id,
                child_user_id=child.id,
                alert_type="RECENT_READ",
                severity=AlertSeverity.INFO,
                message="Keep recent read alert",
                is_read=True,
                created_at=now - timedelta(days=29),
            ),
            Alert(
                family_id=family.id,
                child_user_id=child.id,
                alert_type="SOS",
                severity=AlertSeverity.CRITICAL,
                message="Keep active SOS alert",
                is_read=False,
                created_at=now - timedelta(days=120),
            ),
            AuditLog(
                family_id=family.id,
                actor_user_id=parent.id,
                child_user_id=child.id,
                action="OLD_AUDIT",
                resource="test",
                result=AuditResult.ALLOWED,
                created_at=now - timedelta(days=91),
            ),
            AuditLog(
                family_id=family.id,
                actor_user_id=parent.id,
                child_user_id=child.id,
                action="RECENT_AUDIT",
                resource="test",
                result=AuditResult.ALLOWED,
                created_at=now - timedelta(days=89),
            ),
        ]
    )
    session.commit()

    deleted = prune_expired_records(session, now=now)

    assert deleted == {"location_history": 1, "alerts": 1, "audit_logs": 1}
    assert len(session.exec(select(LocationHistory)).all()) == 1
    remaining_alerts = session.exec(select(Alert)).all()
    assert {alert.alert_type for alert in remaining_alerts} == {"RECENT_READ", "SOS"}
    remaining_audits = session.exec(select(AuditLog)).all()
    assert len(remaining_audits) == 1
    assert remaining_audits[0].action == "RECENT_AUDIT"
