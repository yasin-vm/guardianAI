"""Store one authoritative usage total per device, app, and local day."""

from typing import Sequence, Union

import sqlalchemy as sa
from alembic import op


revision: str = "0003_usage_daily_totals"
down_revision: Union[str, None] = "0002"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    op.add_column(
        "usage_logs",
        sa.Column("usage_date", sa.Date(), nullable=True),
    )
    usage_logs = sa.table(
        "usage_logs",
        sa.column("id", sa.Integer()),
        sa.column("device_id", sa.Integer()),
        sa.column("app_name", sa.String(length=200)),
        sa.column("package_name", sa.String(length=255)),
        sa.column("category", sa.String(length=50)),
        sa.column("duration_mins", sa.Integer()),
        sa.column("recorded_at", sa.DateTime(timezone=True)),
        sa.column("usage_date", sa.Date()),
    )
    connection = op.get_bind()
    connection.execute(
        sa.update(usage_logs).values(usage_date=sa.func.date(usage_logs.c.recorded_at))
    )

    rows = connection.execute(
        sa.select(
            usage_logs.c.id,
            usage_logs.c.device_id,
            usage_logs.c.usage_date,
            usage_logs.c.package_name,
            usage_logs.c.duration_mins,
        ).order_by(usage_logs.c.id)
    ).mappings()
    grouped_rows: dict[tuple[int, object, str], list[dict[str, object]]] = {}
    for row in rows:
        key = (row["device_id"], row["usage_date"], row["package_name"])
        grouped_rows.setdefault(key, []).append(dict(row))

    for grouped in grouped_rows.values():
        if len(grouped) < 2:
            continue
        retained = grouped[-1]
        connection.execute(
            sa.update(usage_logs)
            .where(usage_logs.c.id == retained["id"])
            .values(duration_mins=sum(int(row["duration_mins"]) for row in grouped))
        )
        duplicate_ids = [row["id"] for row in grouped[:-1]]
        connection.execute(
            sa.delete(usage_logs).where(usage_logs.c.id.in_(duplicate_ids))
        )

    with op.batch_alter_table("usage_logs") as batch:
        batch.alter_column(
            "usage_date",
            existing_type=sa.Date(),
            nullable=False,
        )
        batch.create_unique_constraint(
            "uq_usage_device_date_package",
            ["device_id", "usage_date", "package_name"],
        )

    op.create_index(
        op.f("ix_usage_logs_usage_date"),
        "usage_logs",
        ["usage_date"],
        unique=False,
    )


def downgrade() -> None:
    op.drop_index(op.f("ix_usage_logs_usage_date"), table_name="usage_logs")
    with op.batch_alter_table("usage_logs") as batch:
        batch.drop_constraint("uq_usage_device_date_package", type_="unique")
        batch.drop_column("usage_date")
