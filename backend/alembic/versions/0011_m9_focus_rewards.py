"""Add Milestone 9 focus sessions and rewards tables."""

from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


revision: str = "0011_m9_focus_rewards"
down_revision: Union[str, None] = "0010_m8_zone_type_mock_gps"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    op.create_table(
        "focus_sessions",
        sa.Column("id", sa.Integer(), primary_key=True, nullable=False),
        sa.Column("family_id", sa.Integer(), sa.ForeignKey("families.id"), nullable=False),
        sa.Column("child_user_id", sa.Integer(), sa.ForeignKey("users.id"), nullable=False),
        sa.Column("duration_mins", sa.Integer(), nullable=False),
        sa.Column("blocked_packages_json", sa.Text(), nullable=False, server_default="[]"),
        sa.Column("status", sa.String(length=32), nullable=False, server_default="ACTIVE"),
        sa.Column("points_earned", sa.Integer(), nullable=False, server_default="0"),
        sa.Column("started_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("ended_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("completed", sa.Boolean(), nullable=False, server_default=sa.false()),
        sa.CheckConstraint(
            "duration_mins >= 5 AND duration_mins <= 180",
            name="ck_focus_session_duration_mins",
        ),
        sa.CheckConstraint(
            "points_earned >= 0",
            name="ck_focus_session_points_earned",
        ),
    )
    op.create_index("ix_focus_sessions_family_id", "focus_sessions", ["family_id"])
    op.create_index("ix_focus_sessions_child_user_id", "focus_sessions", ["child_user_id"])
    op.create_index("ix_focus_sessions_started_at", "focus_sessions", ["started_at"])

    op.create_table(
        "rewards",
        sa.Column("id", sa.Integer(), primary_key=True, nullable=False),
        sa.Column("family_id", sa.Integer(), sa.ForeignKey("families.id"), nullable=False),
        sa.Column("child_user_id", sa.Integer(), sa.ForeignKey("users.id"), nullable=False),
        sa.Column("title", sa.String(length=120), nullable=False),
        sa.Column("reason", sa.String(length=240), nullable=True),
        sa.Column("bonus_mins", sa.Integer(), nullable=False, server_default="0"),
        sa.Column("points_cost", sa.Integer(), nullable=False, server_default="0"),
        sa.Column("status", sa.String(length=32), nullable=False, server_default="PENDING"),
        sa.Column("granted_by", sa.Integer(), sa.ForeignKey("users.id"), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("approved_at", sa.DateTime(timezone=True), nullable=True),
        sa.CheckConstraint(
            "bonus_mins >= 0 AND bonus_mins <= 240",
            name="ck_reward_bonus_mins",
        ),
        sa.CheckConstraint(
            "points_cost >= 0",
            name="ck_reward_points_cost",
        ),
    )
    op.create_index("ix_rewards_family_id", "rewards", ["family_id"])
    op.create_index("ix_rewards_child_user_id", "rewards", ["child_user_id"])
    op.create_index("ix_rewards_created_at", "rewards", ["created_at"])


def downgrade() -> None:
    op.drop_index("ix_rewards_created_at", table_name="rewards")
    op.drop_index("ix_rewards_child_user_id", table_name="rewards")
    op.drop_index("ix_rewards_family_id", table_name="rewards")
    op.drop_table("rewards")

    op.drop_index("ix_focus_sessions_started_at", table_name="focus_sessions")
    op.drop_index("ix_focus_sessions_child_user_id", table_name="focus_sessions")
    op.drop_index("ix_focus_sessions_family_id", table_name="focus_sessions")
    op.drop_table("focus_sessions")
