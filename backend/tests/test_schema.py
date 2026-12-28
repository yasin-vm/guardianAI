from pathlib import Path

import pytest
from alembic import command
from alembic.autogenerate import compare_metadata
from alembic.config import Config
from alembic.migration import MigrationContext
from sqlalchemy import create_engine, inspect
from sqlalchemy.exc import IntegrityError
from sqlmodel import SQLModel

from app.db.models import (
    AIInsight,
    ConsentPermission,
    ConsentStatus,
    Family,
    PermissionType,
    User,
    UserRole,
)

EXPECTED_TABLES = {
    "families",
    "users",
    "devices",
    "consent_permissions",
    "consent_history",
    "usage_logs",
    "device_daily_stats",
    "habit_insights",
    "flagged_notification_alerts",
    "system_config",
    "location_history",
    "app_restriction_policies",
    "child_installed_apps",
    "schedule_rules",
    "time_extension_requests",
    "flagged_content_logs",
    "ai_insights",
    "safe_zones",
    "geofences",
    "emergency_sos",
    "sos_events",
    "alerts",
    "system_logs_and_config",
    "refresh_tokens",
    "audit_log",
    "focus_sessions",
    "rewards",
    "family_agreement_rules",
    "weekly_goals",
    "payment_limit_rules",
    "payment_events",
}

ALEMBIC_INI = Path(__file__).resolve().parents[1] / "alembic.ini"


def _alembic_config(db_url: str) -> Config:
    cfg = Config(str(ALEMBIC_INI))
    cfg.set_main_option("sqlalchemy.url", db_url)
    return cfg


def test_models_define_all_expected_tables():
    assert set(SQLModel.metadata.tables) == EXPECTED_TABLES


def test_migration_applies_on_empty_database(tmp_path):
    url = f"sqlite:///{tmp_path / 'migrated.db'}"
    command.upgrade(_alembic_config(url), "head")
    inspector = inspect(create_engine(url))
    tables = set(inspector.get_table_names())
    assert EXPECTED_TABLES <= tables
    schedule_columns = {column["name"] for column in inspector.get_columns("schedule_rules")}
    request_columns = {
        column["name"] for column in inspector.get_columns("time_extension_requests")
    }
    assert "days_of_week" in schedule_columns
    assert "days" not in schedule_columns
    assert {"app_name", "requested_mins"} <= request_columns
    assert "minutes_requested" not in request_columns


def test_milestone5_models_use_requested_column_names():
    schedule_columns = set(SQLModel.metadata.tables["schedule_rules"].columns.keys())
    request_columns = set(
        SQLModel.metadata.tables["time_extension_requests"].columns.keys()
    )
    assert "days_of_week" in schedule_columns
    assert "days" not in schedule_columns
    assert {"app_name", "requested_mins"} <= request_columns
    assert "minutes_requested" not in request_columns


def test_migration_matches_models_no_drift(tmp_path):
    """If someone edits models.py without a new migration, this fails."""
    url = f"sqlite:///{tmp_path / 'drift.db'}"
    command.upgrade(_alembic_config(url), "head")
    engine = create_engine(url)
    with engine.connect() as conn:
        ctx = MigrationContext.configure(conn, opts={"compare_type": True})
        diff = compare_metadata(ctx, SQLModel.metadata)
    assert diff == []


def test_migration_downgrade_removes_everything(tmp_path):
    url = f"sqlite:///{tmp_path / 'down.db'}"
    cfg = _alembic_config(url)
    command.upgrade(cfg, "head")
    command.downgrade(cfg, "base")
    tables = set(inspect(create_engine(url)).get_table_names())
    assert tables <= {"alembic_version"}


def test_consent_defaults_to_revoked(session):
    """Privacy by default: nothing is shared until the child grants it."""
    family = Family(family_name="Test")
    session.add(family)
    session.commit()
    child = User(
        family_id=family.id,
        role=UserRole.CHILD,
        name="Kid",
        email="kid@example.com",
        password_hash="x",
    )
    session.add(child)
    session.commit()
    perm = ConsentPermission(
        child_user_id=child.id, permission_type=PermissionType.live_location
    )
    session.add(perm)
    session.commit()
    session.refresh(perm)
    assert perm.status == ConsentStatus.REVOKED


def test_duplicate_consent_row_rejected(session):
    family = Family(family_name="Test")
    session.add(family)
    session.commit()
    child = User(
        family_id=family.id,
        role=UserRole.CHILD,
        name="Kid",
        email="kid2@example.com",
        password_hash="x",
    )
    session.add(child)
    session.commit()
    session.add(
        ConsentPermission(
            child_user_id=child.id, permission_type=PermissionType.usage_summary
        )
    )
    session.commit()
    session.add(
        ConsentPermission(
            child_user_id=child.id, permission_type=PermissionType.usage_summary
        )
    )
    with pytest.raises(IntegrityError):
        session.commit()
    session.rollback()


def test_email_must_be_unique(session):
    for _ in range(2):
        session.add(
            User(role=UserRole.PARENT, name="P", email="same@example.com", password_hash="x")
        )
    with pytest.raises(IntegrityError):
        session.commit()
    session.rollback()


def test_risk_score_must_be_0_to_100(session):
    family = Family(family_name="Test")
    session.add(family)
    session.commit()
    child = User(
        family_id=family.id,
        role=UserRole.CHILD,
        name="Kid",
        email="kid3@example.com",
        password_hash="x",
    )
    session.add(child)
    session.commit()
    session.add(
        AIInsight(
            child_user_id=child.id, risk_score=150, summary_text="s", recommendation="r"
        )
    )
    with pytest.raises(IntegrityError):
        session.commit()
    session.rollback()
