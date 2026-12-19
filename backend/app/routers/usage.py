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
from sqlalchemy import delete, func
from sqlalchemy.dialects.postgresql import insert as postgresql_insert
from sqlalchemy.dialects.sqlite import insert as sqlite_insert
from sqlmodel import Session, select

from app.core.security import ensure_utc, require_roles
from app.db.models import (
    ConsentPermission,
    ConsentStatus,
    Device,
    DeviceDailyStat,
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
    launch_count: int | None = None


class ActiveAppRead(BaseModel):
    package_name: str
    app_name: str
    started_at: datetime


class UsageSummaryResponse(BaseModel):
    child_user_id: int
    total_mins: int
    entries: list[UsageEntryRead]
    active_app: ActiveAppRead | None = None
    unlock_count_today: int | None = None
    unlock_count_avg_14d: float | None = None
    checkin_signal: str | None = None


class AppUsageDayRead(BaseModel):
    date: date
    label: str
    duration_mins: int
    launch_count: int | None
    is_today: bool


class AppUsageHistoryResponse(BaseModel):
    package_name: str
    app_name: str
    category: str
    week_start: date
    week_end: date
    week_offset: int
    total_mins: int
    avg_daily_mins_14d: float
    today_mins: int
    today_launch_count: int | None
    avg_session_mins: float | None
    peak_day_date: date | None
    peak_day_mins: int
    days: list[AppUsageDayRead]
    has_older_data: bool
    has_newer_data: bool


class DailyStatsDayRead(BaseModel):
    date: date
    label: str
    total_mins: int
    unlock_count: int | None
    is_today: bool


class DailyStatsWeekResponse(BaseModel):
    week_start: date
    week_end: date
    week_offset: int
    avg_unlocks_14d: float | None
    days: list[DailyStatsDayRead]
    has_older_data: bool
    has_newer_data: bool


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


_WEEKDAY_LABELS = ("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")


def _latest_device_id(session: Session, child_user_id: int) -> int | None:
    return session.exec(
        select(Device.id)
        .where(Device.child_user_id == child_user_id)
        .order_by(Device.last_seen_at.desc().nullslast(), Device.id.desc())
        .limit(1)
    ).first()


def _local_today(tz_offset_mins: int) -> date:
    local_timezone = timezone(timedelta(minutes=tz_offset_mins))
    return datetime.now(timezone.utc).astimezone(local_timezone).date()


def _week_bounds(local_today: date, week_offset: int) -> tuple[date, date]:
    week_start = local_today - timedelta(days=local_today.weekday() + 7 * week_offset)
    return week_start, week_start + timedelta(days=6)


def _average_known_counts(stats: list[DeviceDailyStat]) -> float | None:
    counts = [
        stat.unlock_count
        for stat in stats
        if stat.unlock_count is not None
    ]
    return sum(counts) / len(counts) if counts else None


def _sum_launch_counts(entries: list[UsageLog]) -> int | None:
    counts = [
        entry.launch_count
        for entry in entries
        if entry.launch_count is not None
    ]
    return sum(counts) if counts else None


class UsageSyncEntry(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True, str_strip_whitespace=True)

    app_name: str = Field(min_length=1, max_length=200)
    package_name: str = Field(min_length=1, max_length=255)
    category: str = Field(min_length=1, max_length=50)
    duration_mins: int = Field(ge=0)
    launch_count: int | None = Field(default=None, ge=0)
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
    unlock_count: int | None = Field(default=None, ge=0)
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
            "launch_count": entry.launch_count,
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
                    "launch_count": func.coalesce(
                        excluded.launch_count,
                        UsageLog.launch_count,
                    ),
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
    if payload.unlock_count is not None:
        stat_date = payload.sync_date
        if stat_date is None:
            latest_entry = max(
                payload.entries,
                key=lambda entry: entry.recorded_at.astimezone(timezone.utc),
                default=None,
            )
            stat_date = (
                latest_entry.recorded_at.astimezone(timezone.utc).date()
                if latest_entry is not None
                else datetime.now(timezone.utc).date()
            )
        dialect = session.get_bind().dialect.name
        stat_values = {
            "device_id": payload.device_id,
            "stat_date": stat_date,
            "unlock_count": payload.unlock_count,
            "updated_at": utcnow(),
        }
        if dialect == "postgresql":
            stat_statement = postgresql_insert(DeviceDailyStat).values(stat_values)
        elif dialect == "sqlite":
            stat_statement = sqlite_insert(DeviceDailyStat).values(stat_values)
        else:
            raise RuntimeError(
                f"Usage sync does not support database dialect {dialect!r}."
            )
        session.execute(
            stat_statement.on_conflict_do_update(
                index_elements=["device_id", "stat_date"],
                set_={
                    "unlock_count": stat_statement.excluded.unlock_count,
                    "updated_at": stat_statement.excluded.updated_at,
                },
            )
        )
    session.commit()
    return UsageSyncResponse(
        device_id=payload.device_id,
        accepted_count=len(payload.entries),
    )


def _build_app_usage_history(
    session: Session,
    child_user_id: int,
    package_name: str,
    week_offset: int,
    tz_offset_mins: int,
) -> AppUsageHistoryResponse:
    local_today = _local_today(tz_offset_mins)
    week_start, week_end = _week_bounds(local_today, week_offset)
    latest_device_id = _latest_device_id(session, child_user_id)
    week_rows: list[UsageLog] = []
    today_rows: list[UsageLog] = []
    baseline_rows: list[UsageLog] = []
    app_details: UsageLog | None = None
    has_older_data = False

    if latest_device_id is not None:
        week_rows = list(
            session.exec(
                select(UsageLog).where(
                    UsageLog.device_id == latest_device_id,
                    UsageLog.package_name == package_name,
                    UsageLog.usage_date >= week_start,
                    UsageLog.usage_date <= week_end,
                )
            ).all()
        )
        today_rows = list(
            session.exec(
                select(UsageLog).where(
                    UsageLog.device_id == latest_device_id,
                    UsageLog.package_name == package_name,
                    UsageLog.usage_date == local_today,
                )
            ).all()
        )
        baseline_rows = list(
            session.exec(
                select(UsageLog).where(
                    UsageLog.device_id == latest_device_id,
                    UsageLog.package_name == package_name,
                    UsageLog.usage_date >= local_today - timedelta(days=13),
                    UsageLog.usage_date <= local_today,
                )
            ).all()
        )
        app_details = session.exec(
            select(UsageLog)
            .where(
                UsageLog.device_id == latest_device_id,
                UsageLog.package_name == package_name,
            )
            .order_by(
                UsageLog.usage_date.desc(),
                UsageLog.recorded_at.desc(),
                UsageLog.id.desc(),
            )
            .limit(1)
        ).first()
        has_older_data = (
            session.exec(
                select(UsageLog.id)
                .where(
                    UsageLog.device_id == latest_device_id,
                    UsageLog.package_name == package_name,
                    UsageLog.usage_date < week_start,
                )
                .limit(1)
            ).first()
            is not None
        )

    rows_by_date: dict[date, list[UsageLog]] = {}
    for row in week_rows:
        rows_by_date.setdefault(row.usage_date, []).append(row)

    days = [
        AppUsageDayRead(
            date=week_start + timedelta(days=day_index),
            label=_WEEKDAY_LABELS[day_index],
            duration_mins=sum(
                row.duration_mins
                for row in rows_by_date.get(week_start + timedelta(days=day_index), [])
            ),
            launch_count=_sum_launch_counts(
                rows_by_date.get(week_start + timedelta(days=day_index), [])
            ),
            is_today=week_start + timedelta(days=day_index) == local_today,
        )
        for day_index in range(7)
    ]
    today_mins = sum(row.duration_mins for row in today_rows)
    today_launch_count = _sum_launch_counts(today_rows)
    avg_session_mins = (
        today_mins / today_launch_count
        if today_launch_count is not None and today_launch_count > 0
        else None
    )
    peak_day = max(days, key=lambda day: day.duration_mins, default=None)
    peak_day_date = (
        peak_day.date if peak_day is not None and peak_day.duration_mins > 0 else None
    )
    return AppUsageHistoryResponse(
        package_name=package_name,
        app_name=app_details.app_name if app_details is not None else package_name,
        category=app_details.category if app_details is not None else "other",
        week_start=week_start,
        week_end=week_end,
        week_offset=week_offset,
        total_mins=sum(row.duration_mins for row in week_rows),
        avg_daily_mins_14d=sum(row.duration_mins for row in baseline_rows) / 14,
        today_mins=today_mins,
        today_launch_count=today_launch_count,
        avg_session_mins=avg_session_mins,
        peak_day_date=peak_day_date,
        peak_day_mins=peak_day.duration_mins if peak_day_date is not None else 0,
        days=days,
        has_older_data=has_older_data,
        has_newer_data=week_offset > 0,
    )


def _build_daily_stats_week(
    session: Session,
    child_user_id: int,
    week_offset: int,
    tz_offset_mins: int,
) -> DailyStatsWeekResponse:
    local_today = _local_today(tz_offset_mins)
    week_start, week_end = _week_bounds(local_today, week_offset)
    latest_device_id = _latest_device_id(session, child_user_id)
    usage_rows: list[UsageLog] = []
    stats_rows: list[DeviceDailyStat] = []
    baseline_stats: list[DeviceDailyStat] = []
    has_older_data = False

    if latest_device_id is not None:
        usage_rows = list(
            session.exec(
                select(UsageLog).where(
                    UsageLog.device_id == latest_device_id,
                    UsageLog.usage_date >= week_start,
                    UsageLog.usage_date <= week_end,
                )
            ).all()
        )
        stats_rows = list(
            session.exec(
                select(DeviceDailyStat).where(
                    DeviceDailyStat.device_id == latest_device_id,
                    DeviceDailyStat.stat_date >= week_start,
                    DeviceDailyStat.stat_date <= week_end,
                )
            ).all()
        )
        baseline_stats = list(
            session.exec(
                select(DeviceDailyStat).where(
                    DeviceDailyStat.device_id == latest_device_id,
                    DeviceDailyStat.stat_date >= local_today - timedelta(days=13),
                    DeviceDailyStat.stat_date <= local_today,
                )
            ).all()
        )
        older_usage = session.exec(
            select(UsageLog.id)
            .where(
                UsageLog.device_id == latest_device_id,
                UsageLog.usage_date < week_start,
            )
            .limit(1)
        ).first()
        older_stats = session.exec(
            select(DeviceDailyStat.id)
            .where(
                DeviceDailyStat.device_id == latest_device_id,
                DeviceDailyStat.stat_date < week_start,
            )
            .limit(1)
        ).first()
        has_older_data = older_usage is not None or older_stats is not None

    minutes_by_date: dict[date, int] = {}
    for row in usage_rows:
        minutes_by_date[row.usage_date] = (
            minutes_by_date.get(row.usage_date, 0) + row.duration_mins
        )
    unlocks_by_date = {row.stat_date: row.unlock_count for row in stats_rows}
    days = [
        DailyStatsDayRead(
            date=week_start + timedelta(days=day_index),
            label=_WEEKDAY_LABELS[day_index],
            total_mins=minutes_by_date.get(week_start + timedelta(days=day_index), 0),
            unlock_count=unlocks_by_date.get(week_start + timedelta(days=day_index)),
            is_today=week_start + timedelta(days=day_index) == local_today,
        )
        for day_index in range(7)
    ]
    return DailyStatsWeekResponse(
        week_start=week_start,
        week_end=week_end,
        week_offset=week_offset,
        avg_unlocks_14d=_average_known_counts(baseline_stats),
        days=days,
        has_older_data=has_older_data,
        has_newer_data=week_offset > 0,
    )


@router.get("/my/apps/{package_name}/history", response_model=AppUsageHistoryResponse)
def get_my_app_usage_history(
    package_name: str,
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
    week_offset: int = Query(default=0, ge=0, le=12),
    tz_offset_mins: int = Query(default=0, ge=-720, le=840),
) -> AppUsageHistoryResponse:
    assert current_user.id is not None
    return _build_app_usage_history(
        session,
        current_user.id,
        package_name,
        week_offset,
        tz_offset_mins,
    )


@router.get("/my/daily-stats", response_model=DailyStatsWeekResponse)
def get_my_daily_stats(
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
    week_offset: int = Query(default=0, ge=0, le=12),
    tz_offset_mins: int = Query(default=0, ge=-720, le=840),
) -> DailyStatsWeekResponse:
    assert current_user.id is not None
    return _build_daily_stats_week(
        session,
        current_user.id,
        week_offset,
        tz_offset_mins,
    )


@router.get(
    "/{child_user_id}/apps/{package_name}/history",
    response_model=AppUsageHistoryResponse,
)
def get_child_app_usage_history(
    package_name: str,
    child: User = Depends(require_consent(PermissionType.usage_summary, "usage")),
    session: Session = Depends(get_session),
    week_offset: int = Query(default=0, ge=0, le=12),
    tz_offset_mins: int = Query(default=0, ge=-720, le=840),
) -> AppUsageHistoryResponse:
    assert child.id is not None
    return _build_app_usage_history(
        session,
        child.id,
        package_name,
        week_offset,
        tz_offset_mins,
    )


@router.get(
    "/{child_user_id}/daily-stats",
    response_model=DailyStatsWeekResponse,
)
def get_child_daily_stats(
    child: User = Depends(require_consent(PermissionType.usage_summary, "usage")),
    session: Session = Depends(get_session),
    week_offset: int = Query(default=0, ge=0, le=12),
    tz_offset_mins: int = Query(default=0, ge=-720, le=840),
) -> DailyStatsWeekResponse:
    assert child.id is not None
    return _build_daily_stats_week(
        session,
        child.id,
        week_offset,
        tz_offset_mins,
    )


@router.get("/{child_user_id}", response_model=UsageSummaryResponse)
def get_child_usage(
    child: User = Depends(require_consent(PermissionType.usage_summary, "usage")),
    session: Session = Depends(get_session),
    tz_offset_mins: int = Query(default=0, ge=-720, le=840),
) -> UsageSummaryResponse:
    assert child.id is not None
    local_today = _local_today(tz_offset_mins)
    latest_device_id = _latest_device_id(session, child.id)
    device_ids = [latest_device_id] if latest_device_id is not None else []
    entries: list[UsageLog] = []
    if device_ids:
        entries = list(
            session.exec(
                select(UsageLog)
                .where(
                    UsageLog.device_id.in_(device_ids),  # type: ignore[attr-defined]
                    UsageLog.usage_date == local_today,
                )
                .order_by(UsageLog.recorded_at.desc(), UsageLog.id.desc())  # type: ignore[union-attr]
            ).all()
        )

    totals_by_package: dict[str, tuple[UsageLog, int, int | None]] = {}
    for entry in entries:
        latest, total, launch_count = totals_by_package.get(
            entry.package_name,
            (entry, 0, None),
        )
        if entry.launch_count is not None:
            launch_count = (launch_count or 0) + entry.launch_count
        totals_by_package[entry.package_name] = (
            latest,
            total + entry.duration_mins,
            launch_count,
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
            launch_count=launch_count,
        )
        for latest, total, launch_count in totals_by_package.values()
        if latest.id is not None
    ]
    summary_entries.sort(
        key=lambda entry: (
            -entry.duration_mins,
            entry.app_name.casefold(),
            entry.package_name,
        )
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
    daily_stats: list[DeviceDailyStat] = []
    unlock_count_today: int | None = None
    unlock_count_avg_14d: float | None = None
    if latest_device_id is not None:
        daily_stats = list(
            session.exec(
                select(DeviceDailyStat).where(
                    DeviceDailyStat.device_id == latest_device_id,
                    DeviceDailyStat.stat_date >= local_today - timedelta(days=13),
                    DeviceDailyStat.stat_date <= local_today,
                )
            ).all()
        )
        unlock_count_today = next(
            (
                stat.unlock_count
                for stat in daily_stats
                if stat.stat_date == local_today
            ),
            None,
        )
        unlock_count_avg_14d = _average_known_counts(daily_stats)
    total_minutes_today = sum(entry.duration_mins for entry in summary_entries)
    avg_minutes_per_unlock = (
        total_minutes_today / unlock_count_today
        if unlock_count_today is not None and unlock_count_today > 0
        else None
    )
    checkin_signal = (
        "frequent"
        if unlock_count_today is not None
        and unlock_count_today >= 50
        and unlock_count_avg_14d is not None
        and unlock_count_today >= 1.3 * unlock_count_avg_14d
        and avg_minutes_per_unlock is not None
        and avg_minutes_per_unlock <= 4.0
        else None
    )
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
        unlock_count_today=unlock_count_today,
        unlock_count_avg_14d=unlock_count_avg_14d,
        checkin_signal=checkin_signal,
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
