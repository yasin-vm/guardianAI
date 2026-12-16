"""Allow custom parent-approved time extensions.

Revision ID: 0006_custom_extra_time_grants
Revises: 0005_milestone_five
"""
from typing import Sequence, Union

from alembic import op


revision: str = "0006_custom_extra_time_grants"
down_revision: Union[str, None] = "0005_milestone_five"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    with op.batch_alter_table("time_extension_requests") as batch_op:
        batch_op.drop_constraint("ck_extension_granted_minutes", type_="check")
        batch_op.create_check_constraint(
            "ck_extension_granted_minutes",
            "granted_mins IS NULL OR (granted_mins >= 1 AND granted_mins <= 1440)",
        )


def downgrade() -> None:
    op.execute(
        "UPDATE time_extension_requests "
        "SET granted_mins = CASE WHEN granted_mins <= 15 THEN 15 ELSE 30 END "
        "WHERE granted_mins IS NOT NULL"
    )
    with op.batch_alter_table("time_extension_requests") as batch_op:
        batch_op.drop_constraint("ck_extension_granted_minutes", type_="check")
        batch_op.create_check_constraint(
            "ck_extension_granted_minutes",
            "granted_mins IS NULL OR granted_mins IN (15, 30)",
        )
