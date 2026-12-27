"""Add nullable polygon_points_json column to geofences table."""

from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


revision: str = "0014_polygon_geofences"
down_revision: Union[str, None] = "0013_setup_lock"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    with op.batch_alter_table("geofences") as batch:
        batch.add_column(
            sa.Column("polygon_points_json", sa.Text(), nullable=True)
        )


def downgrade() -> None:
    with op.batch_alter_table("geofences") as batch:
        batch.drop_column("polygon_points_json")
