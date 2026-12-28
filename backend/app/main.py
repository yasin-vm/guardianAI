from contextlib import asynccontextmanager

from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware
from slowapi import _rate_limit_exceeded_handler
from slowapi.errors import RateLimitExceeded

from app.core.config import settings
from app.core.rate_limit import limiter
from app.core.security import validate_security_settings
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


@asynccontextmanager
async def lifespan(_app: FastAPI):
    validate_security_settings()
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
