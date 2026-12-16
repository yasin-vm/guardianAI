"""Parent-read usage and flagged content endpoints (ConsentGatekeeper-guarded)."""

from datetime import date, datetime, timedelta, timezone

from fastapi import APIRouter, Depends
from fastapi import Query
from pydantic import (
    AwareDatetime,
    BaseModel,
    ConfigDict,
    Field,
    field_validator,
    model_validator,
)
from sqlalchemy import delete
from sqlalchemy.dialects.postgresql import insert as postgresql_insert
from sqlalchemy.dialects.sqlite import insert as sqlite_insert
from sqlmodel import Session, select

from app.core.security import ensure_utc, require_roles
from app.db.models import (
    ConsentPermission,
    ConsentStatus,
    Device,
    FlaggedContentLog,
    FlaggedSourceType,
    PermissionType,
    UsageLog,
    User,
    UserRole,
    utcnow,
)
from app.db.session import get_session
from app.services.device_telemetry import get_owned_device, require_child_consent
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


class ActiveAppRead(BaseModel):
    package_name: str
    app_name: str
    started_at: datetime


class UsageSummaryResponse(BaseModel):
    child_user_id: int
    total_mins: int
    entries: list[UsageEntryRead]
    active_app: ActiveAppRead | None = None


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


def _parse_iso_date(value: object, field_name: str) -> object:
    if isinstance(value, str):
        try:
            return date.fromisoformat(value)
        except ValueError as exc:
            raise ValueError(f"{field_name} must be an ISO 8601 date") from exc
    return value


class UsageSyncEntry(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True, str_strip_whitespace=True)

    app_name: str = Field(min_length=1, max_length=200)
    package_name: str = Field(min_length=1, max_length=255)
    category: str = Field(min_length=1, max_length=50)
    duration_mins: int = Field(ge=0)
    recorded_at: AwareDatetime
    usage_date: date | None = None

    @field_validator("recorded_at", mode="before")
    @classmethod
    def parse_recorded_at(cls, value: object) -> object:
        if isinstance(value, str):
            try:
                return datetime.fromisoformat(value.replace("Z", "+00:00"))
            except ValueError as exc:
                raise ValueError("recorded_at must be an ISO 8601 timestamp") from exc
        return value

    @field_validator("usage_date", mode="before")
    @classmethod
    def parse_usage_date(cls, value: object) -> object:
        return _parse_iso_date(value, "usage_date")

    @model_validator(mode="after")
    def derive_usage_date(self) -> "UsageSyncEntry":
        if self.usage_date is None:
            self.usage_date = self.recorded_at.date()
        return self


class UsageSyncRequest(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)

    device_id: int = Field(gt=0)
    entries: list[UsageSyncEntry] = Field(default_factory=list, max_length=500)
    sync_date: date | None = None
    active_package: str | None = Field(default=None, min_length=1, max_length=255)
    active_app_name: str | None = Field(default=None, min_length=1, max_length=200)
    active_since: AwareDatetime | None = None

    @field_validator("sync_date", mode="before")
    @classmethod
    def parse_sync_date(cls, value: object) -> object:
        return _parse_iso_date(value, "sync_date")

    @field_validator("active_since", mode="before")
    @classmethod
    def parse_active_since(cls, value: object) -> object:
        if isinstance(value, str):
            try:
                return datetime.fromisoformat(value.replace("Z", "+00:00"))
            except ValueError as exc:
                raise ValueError("active_since must be an ISO 8601 timestamp") from exc
        return value

    @model_validator(mode="after")
    def validate_active_app(self) -> "UsageSyncRequest":
        active_fields = {"active_package", "active_app_name", "active_since"}
        supplied = active_fields.intersection(self.model_fields_set)
        if supplied and supplied != active_fields:
            raise ValueError("active app fields must be supplied together")
        active_values = (
            self.active_package,
            self.active_app_name,
            self.active_since,
        )
        if supplied and any(value is None for value in active_values) and any(
            value is not None for value in active_values
        ):
            raise ValueError("active app fields must be all set or all cleared")
        return self


class UsageSyncResponse(BaseModel):
    device_id: int
    accepted_count: int


@router.post("/sync", response_model=UsageSyncResponse, status_code=201)
def sync_child_usage(
    payload: UsageSyncRequest,
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> UsageSyncResponse:
    device = get_owned_device(session, current_user, payload.device_id)
    consent = session.exec(
        select(ConsentPermission.status).where(
            ConsentPermission.child_user_id == current_user.id,
            ConsentPermission.permission_type == PermissionType.usage_summary,
        )
    ).first()
    if consent != ConsentStatus.GRANTED:
        device.active_package = None
        device.active_app_name = None
        device.active_since = None
        session.add(device)
        session.commit()
    require_child_consent(session, current_user, PermissionType.usage_summary)

    if "active_package" in payload.model_fields_set:
        device.active_package = payload.active_package
        device.active_app_name = payload.active_app_name
        device.active_since = payload.active_since
    device.last_seen_at = utcnow()
    session.add(device)

    latest_by_package_and_day = {
        (entry.usage_date, entry.package_name): {
            "device_id": payload.device_id,
            "usage_date": entry.usage_date or entry.recorded_at.date(),
            "package_name": entry.package_name,
            "app_name": entry.app_name,
            "category": entry.category,
            "duration_mins": entry.duration_mins,
            "recorded_at": entry.recorded_at,
        }
        for entry in payload.entries
    }
    values = list(latest_by_package_and_day.values())
    if values:
        dialect = session.get_bind().dialect.name
        if dialect == "postgresql":
            statement = postgresql_insert(UsageLog).values(values)
        elif dialect == "sqlite":
            statement = sqlite_insert(UsageLog).values(values)
        else:
            raise RuntimeError(
                f"Usage sync does not support database dialect {dialect!r}."
            )
        excluded = statement.excluded
        session.execute(
            statement.on_conflict_do_update(
                index_elements=["device_id", "usage_date", "package_name"],
                set_={
                    "app_name": excluded.app_name,
                    "category": excluded.category,
                    "duration_mins": excluded.duration_mins,
                    "recorded_at": excluded.recorded_at,
                },
            )
        )
    if payload.sync_date is not None:
        synced_packages = {
            entry.package_name
            for entry in payload.entries
            if (entry.usage_date or entry.recorded_at.date()) == payload.sync_date
        }
        prune_stmt = delete(UsageLog).where(
            UsageLog.device_id == payload.device_id,
            UsageLog.usage_date == payload.sync_date,
        )
        if synced_packages:
            prune_stmt = prune_stmt.where(
                UsageLog.package_name.notin_(synced_packages)  # type: ignore[attr-defined]
            )
        session.execute(prune_stmt)
    session.commit()
    return UsageSyncResponse(
        device_id=payload.device_id,
        accepted_count=len(payload.entries),
    )


@router.get("/{child_user_id}", response_model=UsageSummaryResponse)
def get_child_usage(
    child: User = Depends(require_consent(PermissionType.usage_summary, "usage")),
    session: Session = Depends(get_session),
    tz_offset_mins: int = Query(default=0, ge=-720, le=840),
) -> UsageSummaryResponse:
    assert child.id is not None
    local_timezone = timezone(timedelta(minutes=tz_offset_mins))
    local_today = datetime.now(timezone.utc).astimezone(local_timezone).date()
    latest_device_id = session.exec(
        select(Device.id)
        .where(Device.child_user_id == child.id)
        .order_by(Device.last_seen_at.desc().nullslast(), Device.id.desc())
        .limit(1)
    ).first()
    device_ids = [latest_device_id] if latest_device_id is not None else []
    entries: list[UsageLog] = []
    if device_ids:
        entries = list(
            session.exec(
                select(UsageLog)
                .where(
                    UsageLog.device_id.in_(device_ids),  # type: ignore[attr-defined]
                    UsageLog.usage_date == local_today,
                    UsageLog.duration_mins > 0,
                )
                .order_by(UsageLog.recorded_at.desc(), UsageLog.id.desc())  # type: ignore[union-attr]
            ).all()
        )

    totals_by_package: dict[str, tuple[UsageLog, int]] = {}
    for entry in entries:
        latest, total = totals_by_package.get(
            entry.package_name,
            (entry, 0),
        )
        totals_by_package[entry.package_name] = (
            latest,
            total + entry.duration_mins,
        )

    summary_entries = [
        UsageEntryRead(
            id=latest.id,
            device_id=latest.device_id,
            app_name=latest.app_name,
            package_name=latest.package_name,
            category=latest.category,
            duration_mins=total,
            recorded_at=ensure_utc(latest.recorded_at),
        )
        for latest, total in totals_by_package.values()
        if latest.id is not None
    ]
    summary_entries.sort(
        key=lambda entry: (-entry.duration_mins, entry.app_name.casefold(), entry.package_name)
    )
    active_device = None
    if latest_device_id is not None:
        active_device = session.exec(
            select(Device).where(
                Device.id == latest_device_id,
                Device.active_package.is_not(None),
                Device.active_app_name.is_not(None),
                Device.active_since.is_not(None),
            )
        ).first()
    return UsageSummaryResponse(
        child_user_id=child.id,
        total_mins=sum(entry.duration_mins for entry in summary_entries),
        entries=summary_entries,
        active_app=(
            ActiveAppRead(
                package_name=active_device.active_package,
                app_name=active_device.active_app_name,
                started_at=ensure_utc(active_device.active_since),
            )
            if active_device is not None
            and active_device.active_package is not None
            and active_device.active_app_name is not None
            and active_device.active_since is not None
            else None
        ),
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
