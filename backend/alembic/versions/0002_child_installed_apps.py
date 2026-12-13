"""Add child-installed app catalog.

Revision ID: 0002
Revises: 0001
"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa
import sqlmodel


revision: str = "0002"
down_revision: Union[str, None] = "0001"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    op.create_table(
        "child_installed_apps",
        sa.Column("id", sa.Integer(), nullable=False),
        sa.Column(
            "family_id", sa.Integer(), nullable=False
        ),
        sa.Column(
            "child_user_id", sa.Integer(), nullable=False
        ),
        sa.Column(
            "package_name", sqlmodel.sql.sqltypes.AutoString(length=255), nullable=False
        ),
        sa.Column(
            "app_name", sqlmodel.sql.sqltypes.AutoString(length=200), nullable=False
        ),
        sa.Column(
            "category", sqlmodel.sql.sqltypes.AutoString(length=50), nullable=False
        ),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
        sa.ForeignKeyConstraint(["family_id"], ["families.id"]),
        sa.ForeignKeyConstraint(["child_user_id"], ["users.id"]),
        sa.PrimaryKeyConstraint("id"),
        sa.UniqueConstraint(
            "child_user_id", "package_name", name="uq_installed_app_child_package"
        ),
    )
    op.create_index(
        op.f("ix_child_installed_apps_family_id"),
        "child_installed_apps",
        ["family_id"],
        unique=False,
    )
    op.create_index(
        op.f("ix_child_installed_apps_child_user_id"),
        "child_installed_apps",
        ["child_user_id"],
        unique=False,
    )


def downgrade() -> None:
    op.drop_index(
        op.f("ix_child_installed_apps_child_user_id"),
        table_name="child_installed_apps",
    )
    op.drop_index(
        op.f("ix_child_installed_apps_family_id"),
        table_name="child_installed_apps",
    )
    op.drop_table("child_installed_apps")
