"""Add consent-gated location history storage.

Revision ID: 0004_location_history
Revises: 0003_usage_daily_totals
"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


revision: str = "0004_location_history"
down_revision: Union[str, None] = "0003_usage_daily_totals"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    op.create_table(
        "location_history",
        sa.Column("id", sa.Integer(), nullable=False),
        sa.Column("device_id", sa.Integer(), nullable=False),
        sa.Column("latitude", sa.Float(), nullable=False),
        sa.Column("longitude", sa.Float(), nullable=False),
        sa.Column("recorded_at", sa.DateTime(timezone=True), nullable=False),
        sa.ForeignKeyConstraint(["device_id"], ["devices.id"]),
        sa.PrimaryKeyConstraint("id"),
    )
    op.create_index(
        op.f("ix_location_history_device_id"),
        "location_history",
        ["device_id"],
        unique=False,
    )
    op.create_index(
        op.f("ix_location_history_recorded_at"),
        "location_history",
        ["recorded_at"],
        unique=False,
    )


def downgrade() -> None:
    op.drop_index(
        op.f("ix_location_history_recorded_at"),
        table_name="location_history",
    )
    op.drop_index(
        op.f("ix_location_history_device_id"),
        table_name="location_history",
    )
    op.drop_table("location_history")
