"""Parent-read usage and flagged content endpoints (ConsentGatekeeper-guarded)."""

from datetime import datetime

from fastapi import APIRouter, Depends
from pydantic import BaseModel
from sqlmodel import Session, select

from app.db.models import (
    Device,
    FlaggedContentLog,
    FlaggedSourceType,
    PermissionType,
    UsageLog,
    User,
)
from app.db.session import get_session
from app.services.consent_gatekeeper import require_consent

router = APIRouter(prefix="/usage", tags=["usage"])


class UsageEntryRead(BaseModel):
    id: int
    device_id: int
    app_name: str
    package_name: str
    category: str
    duration_mins: int
    recorded_at: datetime


class UsageSummaryResponse(BaseModel):
    child_user_id: int
    total_mins: int
    entries: list[UsageEntryRead]


class FlaggedEntryRead(BaseModel):
    id: int
    device_id: int
    source_type: FlaggedSourceType
    snippet: str
    risk_label: str
    detected_at: datetime


class FlaggedContentResponse(BaseModel):
    child_user_id: int
    entries: list[FlaggedEntryRead]


@router.get("/{child_user_id}", response_model=UsageSummaryResponse)
def get_child_usage(
    child: User = Depends(require_consent(PermissionType.usage_summary, "usage")),
    session: Session = Depends(get_session),
) -> UsageSummaryResponse:
    assert child.id is not None
    device_ids = list(
        session.exec(select(Device.id).where(Device.child_user_id == child.id)).all()
    )
    entries: list[UsageLog] = []
    if device_ids:
        entries = list(
            session.exec(
                select(UsageLog)
                .where(UsageLog.device_id.in_(device_ids))  # type: ignore[attr-defined]
                .order_by(UsageLog.recorded_at.desc())  # type: ignore[union-attr]
            ).all()
        )
    return UsageSummaryResponse(
        child_user_id=child.id,
        total_mins=sum(e.duration_mins for e in entries),
        entries=[
            UsageEntryRead(
                id=e.id,
                device_id=e.device_id,
                app_name=e.app_name,
                package_name=e.package_name,
                category=e.category,
                duration_mins=e.duration_mins,
                recorded_at=e.recorded_at,
            )
            for e in entries
            if e.id is not None
        ],
    )


@router.get("/{child_user_id}/flagged", response_model=FlaggedContentResponse)
def get_child_flagged_content(
    child: User = Depends(
        require_consent(PermissionType.flagged_searches, "flagged_content")
    ),
    session: Session = Depends(get_session),
) -> FlaggedContentResponse:
    assert child.id is not None
    device_ids = list(
        session.exec(select(Device.id).where(Device.child_user_id == child.id)).all()
    )
    entries: list[FlaggedContentLog] = []
    if device_ids:
        entries = list(
            session.exec(
                select(FlaggedContentLog)
                .where(FlaggedContentLog.device_id.in_(device_ids))  # type: ignore[attr-defined]
                .order_by(FlaggedContentLog.detected_at.desc())  # type: ignore[union-attr]
            ).all()
        )
    return FlaggedContentResponse(
        child_user_id=child.id,
        entries=[
            FlaggedEntryRead(
                id=e.id,
                device_id=e.device_id,
                source_type=e.source_type,
                snippet=e.snippet,
                risk_label=e.risk_label,
                detected_at=e.detected_at,
            )
            for e in entries
            if e.id is not None
        ],
    )
