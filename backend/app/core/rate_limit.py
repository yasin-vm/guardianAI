"""Rate limiter and temporary pairing lockout helpers."""

from datetime import datetime, timedelta
from threading import Lock

from fastapi import HTTPException, Request
from slowapi import Limiter
from slowapi.util import get_remote_address

from app.core.config import settings
from app.core.security import decode_token
from app.db.models import utcnow

limiter = Limiter(key_func=get_remote_address)


def get_user_or_ip_key(request: Request) -> str:
    """Rate-limit key scoped by authenticated user ID when available, else client IP."""
    auth_header = request.headers.get("authorization", "")
    if auth_header.lower().startswith("bearer "):
        token = auth_header[7:].strip()
        try:
            claims = decode_token(token, expected_type="access")
            return f"user:{claims['sub']}"
        except HTTPException:
            pass
    return f"ip:{get_remote_address(request)}"


class PairingLockoutTracker:
    """In-memory temporary lockout tracker for repeated wrong pairing codes."""

    def __init__(self) -> None:
        self._lock = Lock()
        self._failures: dict[int, int] = {}
        self._locked_until: dict[int, datetime] = {}

    def check_not_locked(self, user_id: int) -> None:
        now = utcnow()
        with self._lock:
            until = self._locked_until.get(user_id)
            if until is not None:
                if until > now:
                    raise HTTPException(
                        status_code=429,
                        detail="Too many invalid pairing attempts; pairing temporarily locked",
                    )
                self._locked_until.pop(user_id, None)
                self._failures.pop(user_id, None)

    def record_failure(self, user_id: int) -> None:
        now = utcnow()
        with self._lock:
            count = self._failures.get(user_id, 0) + 1
            self._failures[user_id] = count
            if count >= settings.pairing_lockout_max_attempts:
                self._locked_until[user_id] = now + timedelta(
                    minutes=settings.pairing_lockout_minutes
                )

    def clear(self, user_id: int) -> None:
        with self._lock:
            self._failures.pop(user_id, None)
            self._locked_until.pop(user_id, None)

    def reset(self) -> None:
        with self._lock:
            self._failures.clear()
            self._locked_until.clear()


pairing_lockout = PairingLockoutTracker()
