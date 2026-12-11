"""CLI to create an ADMIN account interactively via terminal prompts only.

Usage:
    python -m app.scripts.create_admin
"""

import getpass
import sys

from pydantic import EmailStr, TypeAdapter, ValidationError
from sqlmodel import Session, select

from app.core.security import hash_password
from app.db.models import User, UserRole
from app.db.session import engine

_email_adapter = TypeAdapter(EmailStr)
MIN_PASSWORD_LENGTH = 10


def create_admin_interactive(session: Session) -> User:
    """Prompt for admin details in the terminal and create an ADMIN user."""
    name = input("Admin name: ").strip()
    if not name:
        raise ValueError("Admin name cannot be empty")

    raw_email = input("Admin email: ").strip()
    try:
        normalized_email = str(_email_adapter.validate_python(raw_email)).lower()
    except ValidationError as exc:
        raise ValueError("Invalid email address") from exc

    existing = session.exec(select(User).where(User.email == normalized_email)).first()
    if existing is not None:
        raise ValueError("A user with this email already exists")

    password = getpass.getpass(f"Admin password (min {MIN_PASSWORD_LENGTH} chars): ")
    if len(password) < MIN_PASSWORD_LENGTH:
        raise ValueError(f"Password must be at least {MIN_PASSWORD_LENGTH} characters")

    confirm = getpass.getpass("Confirm admin password: ")
    if password != confirm:
        raise ValueError("Passwords do not match")

    user = User(
        family_id=None,
        role=UserRole.ADMIN,
        name=name,
        email=normalized_email,
        password_hash=hash_password(password),
    )
    session.add(user)
    session.commit()
    session.refresh(user)
    return user


def main(argv: list[str] | None = None) -> int:
    args = sys.argv[1:] if argv is None else argv
    if args:
        print(
            "Error: create_admin takes no arguments or credential files; "
            "run 'python -m app.scripts.create_admin' interactively.",
            file=sys.stderr,
        )
        return 2

    try:
        with Session(engine) as session:
            user = create_admin_interactive(session)
    except ValueError as exc:
        print(f"Error: {exc}", file=sys.stderr)
        return 1

    print(f"Created ADMIN user id={user.id} email={user.email}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
