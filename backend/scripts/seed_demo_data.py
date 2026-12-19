"""Seed realistic, repeatable usage history for an existing child account.

Run from the backend directory with:
    python -m scripts.seed_demo_data --email child@example.test
"""

import argparse
from datetime import date, datetime, time, timedelta, timezone

from sqlmodel import Session, func, select

from app.db.models import Device, UsageLog, User, UserRole
from app.db.session import engine


def seed_demo_usage(
    session: Session,
    email: str,
    *,
    today: date | None = None,
) -> int:
    child = session.exec(
        select(User).where(
            func.lower(User.email) == email.strip().casefold(),
            User.role == UserRole.CHILD,
        )
    ).first()
    if child is None or child.id is None:
        raise ValueError("No child account was found for the supplied email.")

    device = session.exec(
        select(Device)
        .where(Device.child_user_id == child.id)
        .order_by(Device.id)
    ).first()
    if device is None or device.id is None:
        raise ValueError("The child account does not have a paired device.")

    end_date = today or datetime.now(timezone.utc).date()
    start_date = end_date - timedelta(days=29)
    existing_rows = session.exec(
        select(UsageLog.usage_date, UsageLog.package_name)
        .join(Device, Device.id == UsageLog.device_id)
        .where(
            Device.child_user_id == child.id,
            UsageLog.usage_date >= start_date,
            UsageLog.usage_date <= end_date,
        )
    ).all()
    existing = set(existing_rows)

    inserted = 0
    for day_index in range(30):
        usage_day = start_date + timedelta(days=day_index)
        entries = [
            (
                "Study & Reading",
                "org.guardianai.demo.study",
                "study",
                35 + (day_index * 13) % 66,
                16,
            ),
            (
                "Video & Music",
                "org.guardianai.demo.video",
                "entertainment",
                20 + (day_index * 17) % 71,
                18,
            ),
        ]
        if day_index % 3 == 1:
            entries.append(
                (
                    "Social",
                    "org.guardianai.demo.social",
                    "social",
                    15 + (day_index * 11) % 51,
                    23 if day_index in {4, 13, 25} else 19,
                )
            )
        if day_index % 5 == 2:
            entries.append(
                (
                    "Puzzle Game",
                    "org.guardianai.demo.game",
                    "gaming",
                    20 + (day_index * 7) % 61,
                    23 if day_index in {7, 22} else 17,
                )
            )

        for app_name, package_name, category, duration_mins, hour in entries:
            key = (usage_day, package_name)
            if key in existing:
                continue
            recorded_at = datetime.combine(
                usage_day,
                time(hour=hour, minute=20, tzinfo=timezone.utc),
            )
            session.add(
                UsageLog(
                    device_id=device.id,
                    app_name=app_name,
                    package_name=package_name,
                    category=category,
                    duration_mins=duration_mins,
                    usage_date=usage_day,
                    recorded_at=recorded_at,
                )
            )
            existing.add(key)
            inserted += 1

    session.commit()
    return inserted


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--email",
        required=True,
        help="Email address of an existing paired child account",
    )
    args = parser.parse_args()
    try:
        with Session(engine) as session:
            inserted = seed_demo_usage(session, args.email)
    except ValueError as exc:
        parser.error(str(exc))
    print(f"Inserted {inserted} demo usage rows.")


if __name__ == "__main__":
    main()
