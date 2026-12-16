"""Add Milestone 7 privacy-bounded AI tables and notification consent.

Revision ID: 0007_milestone_seven_ai
Revises: 0006_custom_extra_time_grants
"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


revision: str = "0007_milestone_seven_ai"
down_revision: Union[str, None] = "0006_custom_extra_time_grants"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    op.create_table(
        "habit_insights",
        sa.Column("id", sa.Integer(), nullable=False),
        sa.Column("child_user_id", sa.Integer(), nullable=False),
        sa.Column("summary_date", sa.Date(), nullable=False),
        sa.Column("study_mins", sa.Integer(), nullable=False),
        sa.Column("entertainment_mins", sa.Integer(), nullable=False),
        sa.Column("other_mins", sa.Integer(), nullable=False),
        sa.Column("focus_score", sa.Integer(), nullable=False),
        sa.Column("coaching_tip", sa.Text(), nullable=False),
        sa.Column("parent_insight", sa.Text(), nullable=False),
        sa.Column("generated_at", sa.DateTime(timezone=True), nullable=False),
        sa.CheckConstraint("study_mins >= 0", name="ck_habit_study_mins"),
        sa.CheckConstraint(
            "entertainment_mins >= 0", name="ck_habit_entertainment_mins"
        ),
        sa.CheckConstraint("other_mins >= 0", name="ck_habit_other_mins"),
        sa.CheckConstraint(
            "focus_score >= 0 AND focus_score <= 100", name="ck_habit_focus_score"
        ),
        sa.ForeignKeyConstraint(["child_user_id"], ["users.id"]),
        sa.PrimaryKeyConstraint("id"),
        sa.UniqueConstraint(
            "child_user_id", "summary_date", name="uq_habit_child_summary_date"
        ),
    )
    op.create_index(
        op.f("ix_habit_insights_child_user_id"),
        "habit_insights",
        ["child_user_id"],
        unique=False,
    )
    op.create_index(
        op.f("ix_habit_insights_summary_date"),
        "habit_insights",
        ["summary_date"],
        unique=False,
    )

    op.create_table(
        "flagged_notification_alerts",
        sa.Column("id", sa.Integer(), nullable=False),
        sa.Column("child_user_id", sa.Integer(), nullable=False),
        sa.Column("source_app", sa.String(length=120), nullable=False),
        sa.Column("scrubbed_excerpt", sa.Text(), nullable=False),
        sa.Column(
            "severity",
            sa.Enum("LOW", "MEDIUM", "HIGH", native_enum=False, length=16),
            nullable=False,
        ),
        sa.Column("category", sa.String(length=50), nullable=False),
        sa.Column("confidence", sa.Float(), nullable=False),
        sa.Column("parent_ack", sa.Boolean(), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.CheckConstraint(
            "confidence >= 0 AND confidence <= 1", name="ck_notification_confidence"
        ),
        sa.ForeignKeyConstraint(["child_user_id"], ["users.id"]),
        sa.PrimaryKeyConstraint("id"),
    )
    op.create_index(
        op.f("ix_flagged_notification_alerts_child_user_id"),
        "flagged_notification_alerts",
        ["child_user_id"],
        unique=False,
    )

    op.create_table(
        "system_config",
        sa.Column("key", sa.String(length=100), nullable=False),
        sa.Column("value", sa.Text(), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
        sa.PrimaryKeyConstraint("key"),
    )
    op.execute(
        "INSERT INTO system_config (key, value, updated_at) "
        "VALUES ('ai_engine_enabled', 'true', CURRENT_TIMESTAMP)"
    )

    op.execute(
        "INSERT INTO consent_permissions "
        "(child_user_id, permission_type, status, updated_at) "
        "SELECT users.id, 'notification_content', 'REVOKED', CURRENT_TIMESTAMP "
        "FROM users WHERE users.role = 'CHILD' "
        "AND NOT EXISTS (SELECT 1 FROM consent_permissions "
        "WHERE consent_permissions.child_user_id = users.id "
        "AND consent_permissions.permission_type = 'notification_content')"
    )


def downgrade() -> None:
    op.execute(
        "DELETE FROM consent_history WHERE permission_type = 'notification_content'"
    )
    op.execute(
        "DELETE FROM consent_permissions WHERE permission_type = 'notification_content'"
    )
    op.drop_index(
        op.f("ix_flagged_notification_alerts_child_user_id"),
        table_name="flagged_notification_alerts",
    )
    op.drop_table("flagged_notification_alerts")
    op.drop_index(
        op.f("ix_habit_insights_summary_date"), table_name="habit_insights"
    )
    op.drop_index(
        op.f("ix_habit_insights_child_user_id"), table_name="habit_insights"
    )
    op.drop_table("habit_insights")
    op.drop_table("system_config")
