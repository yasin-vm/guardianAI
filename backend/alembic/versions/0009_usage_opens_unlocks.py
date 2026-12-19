"""Store app opens and daily device unlock counts."""

from typing import Sequence, Union

import sqlalchemy as sa
from alembic import op


revision: str = "0009_usage_opens_unlocks"
down_revision: Union[str, None] = "0008_geofences_sos"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    with op.batch_alter_table("usage_logs") as batch:
        batch.add_column(sa.Column("launch_count", sa.Integer(), nullable=True))
        batch.create_check_constraint(
            "ck_usage_launch_count",
            "launch_count IS NULL OR launch_count >= 0",
        )

    op.create_table(
        "device_daily_stats",
        sa.Column("id", sa.Integer(), nullable=False),
        sa.Column("device_id", sa.Integer(), nullable=False),
        sa.Column("stat_date", sa.Date(), nullable=False),
        sa.Column("unlock_count", sa.Integer(), nullable=True),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
        sa.CheckConstraint(
            "unlock_count IS NULL OR unlock_count >= 0",
            name="ck_device_daily_stats_unlock_count",
        ),
        sa.ForeignKeyConstraint(["device_id"], ["devices.id"]),
        sa.PrimaryKeyConstraint("id"),
        sa.UniqueConstraint(
            "device_id",
            "stat_date",
            name="uq_device_daily_stats_device_date",
        ),
    )
    op.create_index(
        op.f("ix_device_daily_stats_device_id"),
        "device_daily_stats",
        ["device_id"],
        unique=False,
    )
    op.create_index(
        op.f("ix_device_daily_stats_stat_date"),
        "device_daily_stats",
        ["stat_date"],
        unique=False,
    )


def downgrade() -> None:
    op.drop_index(
        op.f("ix_device_daily_stats_stat_date"),
        table_name="device_daily_stats",
    )
    op.drop_index(
        op.f("ix_device_daily_stats_device_id"),
        table_name="device_daily_stats",
    )
    op.drop_table("device_daily_stats")
    with op.batch_alter_table("usage_logs") as batch:
        batch.drop_constraint("ck_usage_launch_count", type_="check")
        batch.drop_column("launch_count")
