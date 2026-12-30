import asyncio
import logging
from contextlib import asynccontextmanager
from datetime import datetime, timedelta, timezone

from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware
from slowapi import _rate_limit_exceeded_handler
from slowapi.errors import RateLimitExceeded
from sqlmodel import Session, delete

from app.core.config import settings
from app.core.rate_limit import limiter
from app.core.security import validate_security_settings
from app.db.models import Alert, AuditLog, LocationHistory
from app.db.session import engine
from app.routers import (
    admin,
    ai,
    alerts,
    auth,
    consent,
    devices,
    family,
    health,
    location,
    payments,
    policies,
    reports,
    requests,
    schedules,
    setup_lock,
    usage,
    wellbeing,
)

logger = logging.getLogger(__name__)
_retention_task: asyncio.Task[None] | None = None


def prune_expired_records(
    session: Session,
    *,
    now: datetime | None = None,
) -> dict[str, int]:
    """Delete only expired location pings and already-read alert/audit rows."""
    current_time = now or datetime.now(timezone.utc)
    location_cutoff = current_time - timedelta(days=30)
    alert_cutoff = current_time - timedelta(days=30)
    audit_cutoff = current_time - timedelta(days=90)
    deleted = {
        "location_history": session.exec(
            delete(LocationHistory).where(
                LocationHistory.recorded_at < location_cutoff
            )
        ).rowcount
        or 0,
        "alerts": session.exec(
            delete(Alert).where(
                Alert.is_read.is_(True),
                Alert.created_at < alert_cutoff,
            )
        ).rowcount
        or 0,
        "audit_logs": session.exec(
            delete(AuditLog).where(AuditLog.created_at < audit_cutoff)
        ).rowcount
        or 0,
    }
    session.commit()
    return deleted


def _prune_expired_records_safely() -> None:
    try:
        with Session(engine) as session:
            deleted = prune_expired_records(session)
        logger.info("Startup retention pruning completed: %s", deleted)
    except Exception:
        logger.exception("Startup retention pruning failed; application startup continues.")


@asynccontextmanager
async def lifespan(_app: FastAPI):
    global _retention_task
    validate_security_settings()
    if settings.environment != "test":
        _retention_task = asyncio.create_task(
            asyncio.to_thread(_prune_expired_records_safely)
        )
    yield


app = FastAPI(
    title="GuardianAI API",
    version="0.2.0",
    description=(
        "Privacy-preserving parental guidance and digital wellbeing backend. "
        "Child-controlled consent; Parent endpoints are guarded by the "
        "zero-bypass ConsentGatekeeper."
    ),
    lifespan=lifespan,
)

app.state.limiter = limiter
app.add_exception_handler(RateLimitExceeded, _rate_limit_exceeded_handler)

app.add_middleware(
    CORSMiddleware,
    allow_origins=settings.cors_origin_list,
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)

app.include_router(health.router)
app.include_router(auth.router)
app.include_router(family.router)
app.include_router(consent.router)
app.include_router(usage.router)
app.include_router(location.router)
app.include_router(policies.router)
app.include_router(schedules.router)
app.include_router(requests.router)
app.include_router(devices.router)
app.include_router(alerts.router)
app.include_router(ai.router)
app.include_router(wellbeing.router)
app.include_router(setup_lock.router)
app.include_router(payments.router)
app.include_router(reports.router)
app.include_router(admin.router)
