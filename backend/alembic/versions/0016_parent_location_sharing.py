"""Add opt-in parent location sharing fields.

Revision ID: 0016_parent_location_sharing
Revises: 0015_payment_limits
"""

from alembic import op
import sqlalchemy as sa


revision = "0016_parent_location_sharing"
down_revision = "0015_payment_limits"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column(
        "users",
        sa.Column(
            "parent_share_location",
            sa.Boolean(),
            nullable=False,
            server_default=sa.false(),
        ),
    )
    op.add_column("users", sa.Column("parent_last_lat", sa.Float(), nullable=True))
    op.add_column("users", sa.Column("parent_last_lng", sa.Float(), nullable=True))
    op.add_column(
        "users",
        sa.Column(
            "parent_location_updated_at",
            sa.DateTime(timezone=True),
            nullable=True,
        ),
    )


def downgrade() -> None:
    op.drop_column("users", "parent_location_updated_at")
    op.drop_column("users", "parent_last_lng")
    op.drop_column("users", "parent_last_lat")
    op.drop_column("users", "parent_share_location")
