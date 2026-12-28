"""Milestone 10: Aggregate-only Admin Portal API (zero per-child PII)."""

from datetime import datetime, timezone

from fastapi import APIRouter, Depends, Query
from pydantic import BaseModel, ConfigDict
from sqlmodel import Session, func, select

from app.core.security import require_roles
from app.db.models import (
    AuditLog,
    Family,
    SystemConfig,
    SystemLogAndConfig,
    User,
    UserRole,
    utcnow,
)
from app.db.session import get_session
from app.services.ai_engine import is_ai_engine_enabled

router = APIRouter(prefix="/admin", tags=["admin"])


class AdminSummaryRead(BaseModel):
    total_users: int
    parents_count: int
    children_count: int
    admins_count: int
    families_count: int
    ai_calls_today: int
    ai_service_enabled: bool


class AdminLogRead(BaseModel):
    id: int
    action: str
    resource: str
    result: str
    created_at: str


class AdminAiServiceWrite(BaseModel):
    model_config = ConfigDict(extra="forbid")

    enabled: bool


class AdminAiServiceRead(BaseModel):
    ai_service_enabled: bool


def _ensure_utc_iso(value: datetime) -> str:
    if value.tzinfo is None:
        return value.replace(tzinfo=timezone.utc).isoformat()
    return value.astimezone(timezone.utc).isoformat()


@router.get("/summary", response_model=AdminSummaryRead)
def get_admin_summary(
    _admin: User = Depends(require_roles(UserRole.ADMIN)),
    session: Session = Depends(get_session),
) -> AdminSummaryRead:
    total_users = int(session.exec(select(func.count()).select_from(User)).one() or 0)
    parents_count = int(
        session.exec(
            select(func.count()).select_from(User).where(User.role == UserRole.PARENT)
        ).one()
        or 0
    )
    children_count = int(
        session.exec(
            select(func.count()).select_from(User).where(User.role == UserRole.CHILD)
        ).one()
        or 0
    )
    admins_count = int(
        session.exec(
            select(func.count()).select_from(User).where(User.role == UserRole.ADMIN)
        ).one()
        or 0
    )
    families_count = int(
        session.exec(select(func.count()).select_from(Family)).one() or 0
    )
    day_start = utcnow().replace(hour=0, minute=0, second=0, microsecond=0)
    ai_calls_today = int(
        session.exec(
            select(func.count())
            .select_from(SystemLogAndConfig)
            .where(
                SystemLogAndConfig.event_type == "gemini_request",
                SystemLogAndConfig.created_at >= day_start,
            )
        ).one()
        or 0
    )
    return AdminSummaryRead(
        total_users=total_users,
        parents_count=parents_count,
        children_count=children_count,
        admins_count=admins_count,
        families_count=families_count,
        ai_calls_today=ai_calls_today,
        ai_service_enabled=is_ai_engine_enabled(session),
    )


@router.get("/logs", response_model=list[AdminLogRead])
def get_admin_logs(
    limit: int = Query(default=50, ge=1, le=200),
    _admin: User = Depends(require_roles(UserRole.ADMIN)),
    session: Session = Depends(get_session),
) -> list[AdminLogRead]:
    rows = session.exec(
        select(AuditLog)
        .order_by(AuditLog.created_at.desc(), AuditLog.id.desc())
        .limit(limit)
    ).all()
    return [
        AdminLogRead(
            id=row.id or 0,
            action=row.action,
            resource=row.resource,
            result=row.result.value if hasattr(row.result, "value") else str(row.result),
            created_at=_ensure_utc_iso(row.created_at),
        )
        for row in rows
    ]


@router.put("/ai-service", response_model=AdminAiServiceRead)
def set_ai_service_enabled(
    payload: AdminAiServiceWrite,
    _admin: User = Depends(require_roles(UserRole.ADMIN)),
    session: Session = Depends(get_session),
) -> AdminAiServiceRead:
    config = session.get(SystemConfig, "ai_engine_enabled")
    value_str = "true" if payload.enabled else "false"
    if config is None:
        config = SystemConfig(
            key="ai_engine_enabled",
            value=value_str,
            updated_at=utcnow(),
        )
    else:
        config.value = value_str
        config.updated_at = utcnow()
    session.add(config)
    session.add(
        SystemLogAndConfig(
            ai_service_enabled=payload.enabled,
            event_type="admin_ai_toggle",
            details=f"ai_engine_enabled={value_str}",
            created_at=utcnow(),
        )
    )
    session.commit()
    return AdminAiServiceRead(ai_service_enabled=is_ai_engine_enabled(session))
