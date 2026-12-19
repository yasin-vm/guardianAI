"""Add family geofences and Safety Net SOS events.

Revision ID: 0008_geofences_sos
Revises: 0007_milestone_seven_ai
"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


revision: str = "0008_geofences_sos"
down_revision: Union[str, None] = "0007_milestone_seven_ai"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    op.create_table(
        "geofences",
        sa.Column("id", sa.Integer(), nullable=False),
        sa.Column("family_id", sa.Integer(), nullable=False),
        sa.Column("child_user_id", sa.Integer(), nullable=False),
        sa.Column("name", sa.String(length=120), nullable=False),
        sa.Column("latitude", sa.Float(), nullable=False),
        sa.Column("longitude", sa.Float(), nullable=False),
        sa.Column("radius_meters", sa.Integer(), nullable=False),
        sa.Column("notify_on_entry", sa.Boolean(), nullable=False),
        sa.Column("notify_on_exit", sa.Boolean(), nullable=False),
        sa.Column("is_active", sa.Boolean(), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.CheckConstraint(
            "latitude >= -90 AND latitude <= 90", name="ck_geofence_latitude"
        ),
        sa.CheckConstraint(
            "longitude >= -180 AND longitude <= 180", name="ck_geofence_longitude"
        ),
        sa.CheckConstraint(
            "radius_meters >= 100 AND radius_meters <= 1000",
            name="ck_geofence_radius",
        ),
        sa.ForeignKeyConstraint(["family_id"], ["families.id"]),
        sa.ForeignKeyConstraint(["child_user_id"], ["users.id"]),
        sa.PrimaryKeyConstraint("id"),
    )
    op.create_index(op.f("ix_geofences_family_id"), "geofences", ["family_id"])
    op.create_index(op.f("ix_geofences_child_user_id"), "geofences", ["child_user_id"])

    op.create_table(
        "sos_events",
        sa.Column("id", sa.Integer(), nullable=False),
        sa.Column("family_id", sa.Integer(), nullable=False),
        sa.Column("child_user_id", sa.Integer(), nullable=False),
        sa.Column("latitude", sa.Float(), nullable=True),
        sa.Column("longitude", sa.Float(), nullable=True),
        sa.Column("accuracy_meters", sa.Float(), nullable=True),
        sa.Column("note", sa.Text(), nullable=True),
        sa.Column("resolved", sa.Boolean(), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("resolved_at", sa.DateTime(timezone=True), nullable=True),
        sa.CheckConstraint(
            "latitude IS NULL OR (latitude >= -90 AND latitude <= 90)",
            name="ck_sos_event_latitude",
        ),
        sa.CheckConstraint(
            "longitude IS NULL OR (longitude >= -180 AND longitude <= 180)",
            name="ck_sos_event_longitude",
        ),
        sa.CheckConstraint(
            "(latitude IS NULL) = (longitude IS NULL)",
            name="ck_sos_event_coordinate_pair",
        ),
        sa.CheckConstraint(
            "accuracy_meters IS NULL OR accuracy_meters >= 0",
            name="ck_sos_event_accuracy",
        ),
        sa.ForeignKeyConstraint(["family_id"], ["families.id"]),
        sa.ForeignKeyConstraint(["child_user_id"], ["users.id"]),
        sa.PrimaryKeyConstraint("id"),
    )
    op.create_index(op.f("ix_sos_events_family_id"), "sos_events", ["family_id"])
    op.create_index(op.f("ix_sos_events_child_user_id"), "sos_events", ["child_user_id"])
    op.create_index(op.f("ix_sos_events_created_at"), "sos_events", ["created_at"])


def downgrade() -> None:
    op.drop_index(op.f("ix_sos_events_created_at"), table_name="sos_events")
    op.drop_index(op.f("ix_sos_events_child_user_id"), table_name="sos_events")
    op.drop_index(op.f("ix_sos_events_family_id"), table_name="sos_events")
    op.drop_table("sos_events")
    op.drop_index(op.f("ix_geofences_child_user_id"), table_name="geofences")
    op.drop_index(op.f("ix_geofences_family_id"), table_name="geofences")
    op.drop_table("geofences")
