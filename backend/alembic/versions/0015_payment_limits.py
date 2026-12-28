"""Add payment_limit_rules and payment_events tables for age-tiered payment limits."""

from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


revision: str = "0015_payment_limits"
down_revision: Union[str, None] = "0014_polygon_geofences"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    op.create_table(
        "payment_limit_rules",
        sa.Column("id", sa.Integer(), nullable=False),
        sa.Column("family_id", sa.Integer(), nullable=False),
        sa.Column("child_user_id", sa.Integer(), nullable=False),
        sa.Column(
            "mode",
            sa.Enum(
                "BLOCKED",
                "APPROVAL_REQUIRED",
                "ALLOWANCE_LIMITED",
                name="paymentmode",
                native_enum=False,
                length=32,
            ),
            nullable=False,
        ),
        sa.Column("daily_limit_inr", sa.Integer(), nullable=False),
        sa.Column("monthly_limit_inr", sa.Integer(), nullable=False),
        sa.Column("currency", sa.String(length=8), nullable=False),
        sa.Column("block_game_packs", sa.Boolean(), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
        sa.CheckConstraint(
            "daily_limit_inr >= 0 AND daily_limit_inr <= 100000",
            name="ck_payment_daily_limit",
        ),
        sa.CheckConstraint(
            "monthly_limit_inr >= 0 AND monthly_limit_inr <= 500000",
            name="ck_payment_monthly_limit",
        ),
        sa.ForeignKeyConstraint(["child_user_id"], ["users.id"]),
        sa.ForeignKeyConstraint(["family_id"], ["families.id"]),
        sa.PrimaryKeyConstraint("id"),
        sa.UniqueConstraint("child_user_id", name="uq_payment_limit_rule_child"),
    )
    op.create_index(
        op.f("ix_payment_limit_rules_child_user_id"),
        "payment_limit_rules",
        ["child_user_id"],
        unique=False,
    )
    op.create_index(
        op.f("ix_payment_limit_rules_family_id"),
        "payment_limit_rules",
        ["family_id"],
        unique=False,
    )

    op.create_table(
        "payment_events",
        sa.Column("id", sa.Integer(), nullable=False),
        sa.Column("family_id", sa.Integer(), nullable=False),
        sa.Column("child_user_id", sa.Integer(), nullable=False),
        sa.Column("source_app", sa.String(length=80), nullable=False),
        sa.Column(
            "event_type",
            sa.Enum(
                "PURCHASE_ATTEMPT",
                "SPEND_LOGGED",
                "LIMIT_REACHED",
                name="paymenteventtype",
                native_enum=False,
                length=32,
            ),
            nullable=False,
        ),
        sa.Column("amount_inr", sa.Integer(), nullable=True),
        sa.Column("note", sa.String(length=160), nullable=True),
        sa.Column(
            "status",
            sa.Enum(
                "ALERTED",
                "APPROVED",
                "DENIED",
                "LOGGED",
                name="paymenteventstatus",
                native_enum=False,
                length=32,
            ),
            nullable=False,
        ),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.CheckConstraint(
            "amount_inr IS NULL OR (amount_inr >= 1 AND amount_inr <= 100000)",
            name="ck_payment_event_amount",
        ),
        sa.ForeignKeyConstraint(["child_user_id"], ["users.id"]),
        sa.ForeignKeyConstraint(["family_id"], ["families.id"]),
        sa.PrimaryKeyConstraint("id"),
    )
    op.create_index(
        op.f("ix_payment_events_child_user_id"),
        "payment_events",
        ["child_user_id"],
        unique=False,
    )
    op.create_index(
        op.f("ix_payment_events_created_at"),
        "payment_events",
        ["created_at"],
        unique=False,
    )
    op.create_index(
        op.f("ix_payment_events_family_id"),
        "payment_events",
        ["family_id"],
        unique=False,
    )


def downgrade() -> None:
    op.drop_index(op.f("ix_payment_events_family_id"), table_name="payment_events")
    op.drop_index(op.f("ix_payment_events_created_at"), table_name="payment_events")
    op.drop_index(op.f("ix_payment_events_child_user_id"), table_name="payment_events")
    op.drop_table("payment_events")

    op.drop_index(
        op.f("ix_payment_limit_rules_family_id"),
        table_name="payment_limit_rules",
    )
    op.drop_index(
        op.f("ix_payment_limit_rules_child_user_id"),
        table_name="payment_limit_rules",
    )
    op.drop_table("payment_limit_rules")
