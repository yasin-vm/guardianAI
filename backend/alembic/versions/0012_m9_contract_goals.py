"""Add Milestone 9 Part 2 family agreement rules and weekly goals tables."""

from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


revision: str = "0012_m9_contract_goals"
down_revision: Union[str, None] = "0011_m9_focus_rewards"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    op.create_table(
        "family_agreement_rules",
        sa.Column("id", sa.Integer(), primary_key=True, nullable=False),
        sa.Column("family_id", sa.Integer(), sa.ForeignKey("families.id"), nullable=False),
        sa.Column("child_user_id", sa.Integer(), sa.ForeignKey("users.id"), nullable=True),
        sa.Column("title", sa.String(length=120), nullable=False),
        sa.Column("category", sa.String(length=40), nullable=False, server_default="GENERAL"),
        sa.Column("description", sa.String(length=400), nullable=True),
        sa.Column("is_active", sa.Boolean(), nullable=False, server_default=sa.true()),
        sa.Column("created_by", sa.Integer(), sa.ForeignKey("users.id"), nullable=True),
        sa.Column("parent_approved_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("agreed_by_child", sa.Boolean(), nullable=False, server_default=sa.false()),
        sa.Column("child_acknowledged_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
    )
    op.create_index(
        "ix_family_agreement_rules_family_id",
        "family_agreement_rules",
        ["family_id"],
    )
    op.create_index(
        "ix_family_agreement_rules_child_user_id",
        "family_agreement_rules",
        ["child_user_id"],
    )
    op.create_index(
        "ix_family_agreement_rules_created_at",
        "family_agreement_rules",
        ["created_at"],
    )

    op.create_table(
        "weekly_goals",
        sa.Column("id", sa.Integer(), primary_key=True, nullable=False),
        sa.Column("family_id", sa.Integer(), sa.ForeignKey("families.id"), nullable=False),
        sa.Column("child_user_id", sa.Integer(), sa.ForeignKey("users.id"), nullable=False),
        sa.Column("week_start", sa.Date(), nullable=False),
        sa.Column("goal_type", sa.String(length=32), nullable=False),
        sa.Column("target_value", sa.Integer(), nullable=False),
        sa.Column("created_by", sa.Integer(), sa.ForeignKey("users.id"), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
        sa.CheckConstraint(
            "target_value >= 1 AND target_value <= 5000",
            name="ck_weekly_goal_target_value",
        ),
    )
    op.create_index("ix_weekly_goals_family_id", "weekly_goals", ["family_id"])
    op.create_index("ix_weekly_goals_child_user_id", "weekly_goals", ["child_user_id"])
    op.create_index("ix_weekly_goals_week_start", "weekly_goals", ["week_start"])


def downgrade() -> None:
    op.drop_index("ix_weekly_goals_week_start", table_name="weekly_goals")
    op.drop_index("ix_weekly_goals_child_user_id", table_name="weekly_goals")
    op.drop_index("ix_weekly_goals_family_id", table_name="weekly_goals")
    op.drop_table("weekly_goals")

    op.drop_index(
        "ix_family_agreement_rules_created_at", table_name="family_agreement_rules"
    )
    op.drop_index(
        "ix_family_agreement_rules_child_user_id", table_name="family_agreement_rules"
    )
    op.drop_index(
        "ix_family_agreement_rules_family_id", table_name="family_agreement_rules"
    )
    op.drop_table("family_agreement_rules")
