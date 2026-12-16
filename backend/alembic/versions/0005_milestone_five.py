"""Add Milestone 5 schedules, requests, device status, and age tiers.

Revision ID: 0005_milestone_five
Revises: 0004_location_history
"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


revision: str = "0005_milestone_five"
down_revision: Union[str, None] = "0004_location_history"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    age_group_type = sa.Enum(
        "KIDS_6_10",
        "PRETEEN_11_14",
        "TEEN_15_17",
        native_enum=False,
        length=32,
    )
    with op.batch_alter_table("users") as batch_op:
        batch_op.add_column(sa.Column("age_group", age_group_type, nullable=True))
        batch_op.add_column(sa.Column("instant_locked", sa.Boolean(), nullable=True))
        batch_op.add_column(sa.Column("fcm_token", sa.String(length=4096), nullable=True))
    op.execute(
        "UPDATE users SET age_group = 'PRETEEN_11_14', instant_locked = false"
    )
    with op.batch_alter_table("users") as batch_op:
        batch_op.alter_column(
            "age_group", existing_type=age_group_type, nullable=False
        )
        batch_op.alter_column(
            "instant_locked", existing_type=sa.Boolean(), nullable=False
        )

    with op.batch_alter_table("devices") as batch_op:
        batch_op.add_column(
            sa.Column("active_package", sa.String(length=255), nullable=True)
        )
        batch_op.add_column(
            sa.Column("active_app_name", sa.String(length=200), nullable=True)
        )
        batch_op.add_column(
            sa.Column("active_since", sa.DateTime(timezone=True), nullable=True)
        )

    op.create_table(
        "schedule_rules",
        sa.Column("id", sa.Integer(), nullable=False),
        sa.Column("family_id", sa.Integer(), nullable=False),
        sa.Column("child_user_id", sa.Integer(), nullable=False),
        sa.Column(
            "schedule_type",
            sa.Enum("BEDTIME", "SCHOOL", native_enum=False, length=32),
            nullable=False,
        ),
        sa.Column("days_of_week", sa.JSON(), nullable=False),
        sa.Column("start_time", sa.Time(), nullable=False),
        sa.Column("end_time", sa.Time(), nullable=False),
        sa.Column("enabled", sa.Boolean(), nullable=False),
        sa.Column("allowed_packages", sa.JSON(), nullable=False),
        sa.ForeignKeyConstraint(["family_id"], ["families.id"]),
        sa.ForeignKeyConstraint(["child_user_id"], ["users.id"]),
        sa.PrimaryKeyConstraint("id"),
    )
    op.create_index(
        op.f("ix_schedule_rules_family_id"),
        "schedule_rules",
        ["family_id"],
        unique=False,
    )
    op.create_index(
        op.f("ix_schedule_rules_child_user_id"),
        "schedule_rules",
        ["child_user_id"],
        unique=False,
    )

    op.create_table(
        "time_extension_requests",
        sa.Column("id", sa.Integer(), nullable=False),
        sa.Column("child_user_id", sa.Integer(), nullable=False),
        sa.Column("app_name", sa.String(length=200), nullable=False),
        sa.Column("package_name", sa.String(length=255), nullable=False),
        sa.Column("requested_mins", sa.Integer(), nullable=False),
        sa.Column("granted_mins", sa.Integer(), nullable=True),
        sa.Column("reason", sa.String(length=200), nullable=True),
        sa.Column(
            "status",
            sa.Enum(
                "PENDING", "APPROVED", "DENIED", native_enum=False, length=32
            ),
            nullable=False,
        ),
        sa.Column("decided_by", sa.Integer(), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("expires_at", sa.DateTime(timezone=True), nullable=True),
        sa.CheckConstraint(
            "requested_mins IN (15, 30)", name="ck_extension_minutes"
        ),
        sa.CheckConstraint(
            "granted_mins IS NULL OR granted_mins IN (15, 30)",
            name="ck_extension_granted_minutes",
        ),
        sa.ForeignKeyConstraint(["child_user_id"], ["users.id"]),
        sa.ForeignKeyConstraint(["decided_by"], ["users.id"]),
        sa.PrimaryKeyConstraint("id"),
    )
    op.create_index(
        op.f("ix_time_extension_requests_child_user_id"),
        "time_extension_requests",
        ["child_user_id"],
        unique=False,
    )
    op.create_index(
        op.f("ix_time_extension_requests_status"),
        "time_extension_requests",
        ["status"],
        unique=False,
    )
    op.create_index(
        op.f("ix_time_extension_requests_expires_at"),
        "time_extension_requests",
        ["expires_at"],
        unique=False,
    )


def downgrade() -> None:
    op.drop_index(
        op.f("ix_time_extension_requests_expires_at"),
        table_name="time_extension_requests",
    )
    op.drop_index(
        op.f("ix_time_extension_requests_status"),
        table_name="time_extension_requests",
    )
    op.drop_index(
        op.f("ix_time_extension_requests_child_user_id"),
        table_name="time_extension_requests",
    )
    op.drop_table("time_extension_requests")
    op.drop_index(
        op.f("ix_schedule_rules_child_user_id"), table_name="schedule_rules"
    )
    op.drop_index(
        op.f("ix_schedule_rules_family_id"), table_name="schedule_rules"
    )
    op.drop_table("schedule_rules")
    with op.batch_alter_table("devices") as batch_op:
        batch_op.drop_column("active_since")
        batch_op.drop_column("active_app_name")
        batch_op.drop_column("active_package")
    with op.batch_alter_table("users") as batch_op:
        batch_op.drop_column("fcm_token")
        batch_op.drop_column("instant_locked")
        batch_op.drop_column("age_group")
