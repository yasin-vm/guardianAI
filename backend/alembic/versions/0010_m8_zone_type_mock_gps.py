"""Add geofence zone type and mock-GPS history marker."""

from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


revision: str = "0010_m8_zone_type_mock_gps"
down_revision: Union[str, None] = "0009_usage_opens_unlocks"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    with op.batch_alter_table("geofences") as batch:
        batch.add_column(
            sa.Column(
                "zone_type",
                sa.String(length=20),
                nullable=False,
                server_default="SAFE",
            )
        )
        batch.create_check_constraint(
            "ck_geofence_zone_type",
            "zone_type IN ('SAFE', 'RESTRICTED')",
        )

    with op.batch_alter_table("location_history") as batch:
        batch.add_column(
            sa.Column(
                "is_mock",
                sa.Boolean(),
                nullable=False,
                server_default=sa.false(),
            )
        )


def downgrade() -> None:
    with op.batch_alter_table("location_history") as batch:
        batch.drop_column("is_mock")

    with op.batch_alter_table("geofences") as batch:
        batch.drop_constraint("ck_geofence_zone_type", type_="check")
        batch.drop_column("zone_type")
