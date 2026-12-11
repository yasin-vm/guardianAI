"""Password hashing, JWT creation/verification, and auth dependencies."""

import hashlib
import secrets
from collections.abc import Callable
from datetime import datetime, timedelta, timezone
from typing import Any

import jwt
from fastapi import Depends, HTTPException, status
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from pwdlib import PasswordHash
from sqlmodel import Session

from app.core.config import settings
from app.db.models import User, UserRole, utcnow
from app.db.session import get_session

ALGORITHM = "HS256"

_password_hash = PasswordHash.recommended()
_bearer_scheme = HTTPBearer(auto_error=False)


def ensure_utc(dt: datetime) -> datetime:
    """Normalize naive datetimes (e.g. from SQLite) to UTC-aware datetimes."""
    if dt.tzinfo is None:
        return dt.replace(tzinfo=timezone.utc)
    return dt.astimezone(timezone.utc)


def validate_security_settings() -> None:
    """Refuse insecure SECRET_KEY outside development/test environments."""
    env = settings.environment.strip().lower()
    if env not in {"development", "test"} and (
        settings.secret_key == "change-me" or len(settings.secret_key) < 32
    ):
        raise RuntimeError(
            "SECRET_KEY must not be 'change-me' and must be at least 32 characters "
            "outside development/test environments"
        )


def _get_signing_key() -> str:
    validate_security_settings()
    return settings.secret_key


def hash_password(password: str) -> str:
    return _password_hash.hash(password)


def verify_password(plain_password: str, password_hash: str) -> bool:
    return _password_hash.verify(plain_password, password_hash)


def hash_token(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def create_access_token(
    *, user_id: int, role: UserRole, family_id: int | None
) -> str:
    now = utcnow()
    payload: dict[str, Any] = {
        "sub": str(user_id),
        "role": role.value,
        "family_id": family_id,
        "type": "access",
        "jti": secrets.token_urlsafe(12),
        "iat": now,
        "exp": now + timedelta(minutes=settings.access_token_expire_minutes),
    }
    return jwt.encode(payload, _get_signing_key(), algorithm=ALGORITHM)


def create_refresh_token(*, user_id: int) -> tuple[str, str, datetime]:
    now = utcnow()
    expires_at = now + timedelta(days=settings.refresh_token_expire_days)
    payload: dict[str, Any] = {
        "sub": str(user_id),
        "type": "refresh",
        "jti": secrets.token_urlsafe(16),
        "iat": now,
        "exp": expires_at,
    }
    raw_token = jwt.encode(payload, _get_signing_key(), algorithm=ALGORITHM)
    return raw_token, hash_token(raw_token), expires_at


def decode_token(token: str, *, expected_type: str) -> dict[str, Any]:
    credentials_exc = HTTPException(
        status_code=status.HTTP_401_UNAUTHORIZED,
        detail="Invalid or expired token",
        headers={"WWW-Authenticate": "Bearer"},
    )
    try:
        payload = jwt.decode(token, _get_signing_key(), algorithms=[ALGORITHM])
    except jwt.PyJWTError as exc:
        raise credentials_exc from exc

    if payload.get("type") != expected_type:
        raise credentials_exc
    sub = payload.get("sub")
    if not isinstance(sub, str) or not sub.isdigit():
        raise credentials_exc
    return payload


def get_current_user(
    credentials: HTTPAuthorizationCredentials | None = Depends(_bearer_scheme),
    session: Session = Depends(get_session),
) -> User:
    if credentials is None or credentials.scheme.lower() != "bearer":
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Not authenticated",
            headers={"WWW-Authenticate": "Bearer"},
        )
    payload = decode_token(credentials.credentials, expected_type="access")
    user = session.get(User, int(payload["sub"]))
    if user is None:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="User not found",
            headers={"WWW-Authenticate": "Bearer"},
        )
    return user


def require_roles(*allowed_roles: UserRole) -> Callable[..., User]:
    """Dependency factory enforcing that the authenticated user has an allowed role."""

    def _check_role(current_user: User = Depends(get_current_user)) -> User:
        if current_user.role not in allowed_roles:
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail="Insufficient role permissions",
            )
        return current_user

    return _check_role
