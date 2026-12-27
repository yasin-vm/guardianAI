"""Add setup_lock_enabled column to users table."""

from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


revision: str = "0013_setup_lock"
down_revision: Union[str, None] = "0012_m9_contract_goals"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    with op.batch_alter_table("users") as batch:
        batch.add_column(
            sa.Column(
                "setup_lock_enabled",
                sa.Boolean(),
                nullable=False,
                server_default=sa.false(),
            )
        )


def downgrade() -> None:
    with op.batch_alter_table("users") as batch:
        batch.drop_column("setup_lock_enabled")
