"""Privacy-gated habit insights and consented notification-preview screening."""

import json
import re
import base64
import binascii
from dataclasses import dataclass
from datetime import date, datetime, time, timedelta, timezone
from typing import Any, Literal

import httpx
from fastapi import APIRouter, Depends, HTTPException, Query, Request, status
from pydantic import BaseModel, ConfigDict, Field, ValidationError, model_validator
from sqlmodel import Session, select

from app.core.security import get_current_user, require_roles
from app.core.config import settings
from app.core.rate_limit import limiter
from app.db.models import (
    Alert,
    AlertSeverity,
    AgeGroup,
    AppRestrictionPolicy,
    AuditResult,
    ChildInstalledApp,
    ConsentPermission,
    ConsentStatus,
    Device,
    FlaggedContentLog,
    FlaggedNotificationAlert,
    FlaggedSourceType,
    HabitInsight,
    NotificationSeverity,
    PermissionType,
    ScheduleRule,
    ScheduleType,
    SystemLogAndConfig,
    UsageLog,
    User,
    UserRole,
    utcnow,
)
from app.db.session import get_session
from app.services.ai_engine import (
    _gemini_notification_layer2,
    _gemini_study_chat_text,
    _gemini_study_plan,
    _parent_ai_rule_proposals,
    _parent_ai_rule_fallback,
    _log_gemini_payload,
    _minutes_bucket,
    analyze_habit_summary,
    habit_breakdown,
    habit_summary_date,
    is_ai_engine_enabled,
    screen_and_store_notification,
    short_greeting_reply,
    scrub_pii,
    study_buddy_image_reply,
    study_chat_reply,
)
from app.services.biomarkers import calculate_digital_biomarkers
from app.services.consent_gatekeeper import require_consent
from app.services.audit_service import record_audit_event
from app.services.fcm_service import send_family_notification
from app.services.habit_forecast import DailyUsageAggregate, compute_habit_forecast

router = APIRouter(prefix="/ai", tags=["ai"])


class ParentHabitInsightRead(BaseModel):
    model_config = ConfigDict(from_attributes=True)

    summary_date: date
    study_mins: int
    entertainment_mins: int
    other_mins: int
    focus_score: int
    parent_insight: str
    generated_at: datetime


class ChildHabitInsightRead(BaseModel):
    model_config = ConfigDict(from_attributes=True)

    summary_date: date
    study_mins: int
    entertainment_mins: int
    other_mins: int
    focus_score: int
    coaching_tip: str
    generated_at: datetime


class NotificationScreenWrite(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True)

    source_app: str = Field(min_length=1, max_length=200)
    raw_text: str = Field(min_length=1, max_length=4_000)
    ml_tier: str | None = Field(default=None, pattern="^(gray|high)$")


class NotificationScreenRead(BaseModel):
    status: str
    flagged: bool = False
    alert_id: int | None = None
    severity: NotificationSeverity | None = None
    category: str | None = None
    confidence: float | None = None
    screening_layer: str = "keyword_rules"


class FlaggedNotificationRead(BaseModel):
    model_config = ConfigDict(from_attributes=True)

    id: int
    source_app: str
    scrubbed_excerpt: str
    severity: NotificationSeverity
    category: str
    confidence: float
    parent_ack: bool
    created_at: datetime


class RiskFactorRead(BaseModel):
    factor: str
    contribution: int
    explanation: str


class DigitalBiomarkersRead(BaseModel):
    summary_date: date
    study_mins: int
    entertainment_mins: int
    other_mins: int
    baseline_avg_mins: int
    baseline_study_avg_mins: int
    baseline_entertainment_avg_mins: int
    baseline_other_avg_mins: int
    baseline_days_available: int
    late_night_ratio: float | None
    late_night_data_available: bool
    late_night_data_note: str
    entertainment_spike_ratio: float | None
    digital_fatigue_index: int = Field(ge=0, le=100)
    anomaly_detected: bool
    anomaly_explanation: str
    risk_score: int = Field(ge=0, le=100)
    risk_breakdown: list[RiskFactorRead]
    predicted_next_day_mins: int
    summary_text: str
    recommendation: str
    generated_at: datetime
    detection_method: str = "statistical_baseline"
    anomaly_score: float | None = None
    training_days_used: int = 0


class GlassboxRequestRead(BaseModel):
    created_at: datetime
    payload: dict[str, Any]


class StudyPlanBlockRead(BaseModel):
    block_number: int
    start_time: str
    end_time: str
    focus: str


class StudyPlanRead(BaseModel):
    local_date: date
    age_group: str
    focus_block_mins: int
    break_mins: int
    blocks: list[StudyPlanBlockRead]
    recent_usage_study_mins: int
    recent_usage_entertainment_mins: int
    recent_usage_other_mins: int
    recent_usage_days_available: int
    encouraging_tip: str
    ai_source: str = "rule_fallback"
    coaching_note: str | None = None
    day_mode: str = "weekday_after_school"
    plan_label: str = "Today's plan"
    is_weekend: bool = False


class StudyChatTurn(BaseModel):
    role: Literal["user", "assistant"]
    text: str = Field(min_length=1, max_length=2000)


class StudyChatRequest(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True)

    message: str = Field(min_length=1, max_length=500)
    history: list[StudyChatTurn] = Field(default_factory=list, max_length=6)
    hint_level: int = Field(default=1, ge=1, le=3)


class StudyChatResponse(BaseModel):
    reply: str
    ai_source: str
    safety_flagged: bool = False
    tutor_mode: str = "hint_first"
    next_hint_level: int = 1


class StudyBuddyImageWrite(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True)

    mime_type: Literal["image/jpeg"]
    image_base64: str = Field(min_length=1, max_length=2_800_000)
    prompt: str | None = Field(default=None, max_length=500)


class StudyBuddyImageRead(BaseModel):
    reply: str


@dataclass(frozen=True)
class _StudyPlanSchedule:
    focus_block_mins: int
    break_mins: int
    blocks: list[StudyPlanBlockRead]
    day_mode: str
    plan_label: str
    is_weekend: bool
    encouraging_tip: str


@dataclass(frozen=True)
class _StudyPlanAgeSettings:
    weekday_focus: int
    weekday_break: int
    weekday_blocks: int
    weekday_start: time
    weekday_latest_start: time
    bedtime: time
    weekend_focus: int
    weekend_break: int
    weekend_blocks: int


_STUDY_PLAN_AGE_SETTINGS: dict[AgeGroup, _StudyPlanAgeSettings] = {
    AgeGroup.KIDS_6_10: _StudyPlanAgeSettings(
        weekday_focus=20,
        weekday_break=10,
        weekday_blocks=2,
        weekday_start=time(16, 30),
        weekday_latest_start=time(18, 0),
        bedtime=time(20, 0),
        weekend_focus=20,
        weekend_break=10,
        weekend_blocks=2,
    ),
    AgeGroup.PRETEEN_11_14: _StudyPlanAgeSettings(
        weekday_focus=30,
        weekday_break=8,
        weekday_blocks=2,
        weekday_start=time(17, 0),
        weekday_latest_start=time(19, 30),
        bedtime=time(21, 30),
        weekend_focus=25,
        weekend_break=10,
        weekend_blocks=2,
    ),
    AgeGroup.TEEN_15_17: _StudyPlanAgeSettings(
        weekday_focus=45,
        weekday_break=10,
        weekday_blocks=3,
        weekday_start=time(17, 0),
        weekday_latest_start=time(21, 0),
        bedtime=time(22, 30),
        weekend_focus=35,
        weekend_break=10,
        weekend_blocks=2,
    ),
}


def _quarter_hour_at_or_after(value: datetime) -> datetime:
    rounded = value.replace(second=0, microsecond=0)
    remainder = rounded.minute % 15
    if remainder or value.second or value.microsecond:
        rounded += timedelta(minutes=15 - remainder if remainder else 15)
    return rounded


_WEEKDAY_STUDY_FOCUSES = {
    AgeGroup.KIDS_6_10: (
        "Try one playful homework task or a short reading activity",
        "Finish one small homework task or enjoy shared reading",
    ),
    AgeGroup.PRETEEN_11_14: (
        "Choose one homework task and work through it",
        "Review class notes or practice a few problems",
    ),
    AgeGroup.TEEN_15_17: (
        "Prioritize one assignment or exam topic",
        "Work through focused practice or project tasks",
        "Review key points and plan the next study step",
    ),
}
_WEEKEND_STUDY_FOCUSES = {
    AgeGroup.KIDS_6_10: (
        "Optional light reading or a small creative activity",
        "Optional hobby time or a little relaxed reading",
    ),
    AgeGroup.PRETEEN_11_14: (
        "Optional light review of one topic",
        "Optional hobby project or relaxed practice",
    ),
    AgeGroup.TEEN_15_17: (
        "Optional review of key ideas",
        "Optional progress on a small personal project",
    ),
}


def _build_study_plan_blocks(
    age_group: AgeGroup,
    plan_date: date,
    *,
    is_weekend: bool,
    first_start: datetime,
    focus_mins: int,
    break_mins: int,
    max_blocks: int,
    bedtime: time,
) -> list[StudyPlanBlockRead]:
    focus_texts = (
        _WEEKEND_STUDY_FOCUSES[age_group]
        if is_weekend
        else _WEEKDAY_STUDY_FOCUSES[age_group]
    )
    blocks: list[StudyPlanBlockRead] = []
    block_start = first_start
    for number, focus in enumerate(focus_texts[:max_blocks], start=1):
        block_end = block_start + timedelta(minutes=focus_mins)
        if block_end.date() != plan_date or block_end.time() > bedtime:
            break
        blocks.append(
            StudyPlanBlockRead(
                block_number=number,
                start_time=block_start.strftime("%H:%M"),
                end_time=block_end.strftime("%H:%M"),
                focus=focus,
            )
        )
        block_start = block_end + timedelta(minutes=break_mins)
    return blocks


def _study_plan_schedule(
    age_group: AgeGroup,
    local_now: datetime,
) -> _StudyPlanSchedule:
    """Build age-appropriate blocks within local-day study and bedtime windows."""
    local_now = local_now.replace(tzinfo=None)
    age_settings = _STUDY_PLAN_AGE_SETTINGS[age_group]
    is_weekend = local_now.weekday() in (5, 6)
    rest_tonight = local_now.time() >= age_settings.bedtime
    plan_date = local_now.date() + timedelta(days=1) if rest_tonight else local_now.date()
    plan_is_weekend = plan_date.weekday() in (5, 6)

    def day_settings(weekend: bool) -> tuple[int, int, int, time]:
        if weekend:
            return (
                age_settings.weekend_focus,
                age_settings.weekend_break,
                age_settings.weekend_blocks,
                time(10, 30),
            )
        return (
            age_settings.weekday_focus,
            age_settings.weekday_break,
            age_settings.weekday_blocks,
            age_settings.weekday_start,
        )

    focus_mins, break_mins, max_blocks, default_start = day_settings(plan_is_weekend)
    if plan_is_weekend and not rest_tonight:
        start_slot = time(10, 30) if local_now.time() < time(12, 0) else time(16, 30)
        default_start = start_slot
    first_start = datetime.combine(plan_date, default_start)
    if not rest_tonight:
        if plan_is_weekend and local_now.time() >= default_start:
            first_start = max(first_start, _quarter_hour_at_or_after(local_now))
        elif not plan_is_weekend and local_now.time() >= time(15, 30):
            first_start = max(first_start, _quarter_hour_at_or_after(local_now))
            if first_start.time() > age_settings.weekday_latest_start:
                rest_tonight = True
        if rest_tonight:
            plan_date = local_now.date() + timedelta(days=1)
            plan_is_weekend = plan_date.weekday() in (5, 6)
            focus_mins, break_mins, max_blocks, default_start = day_settings(plan_is_weekend)
            first_start = datetime.combine(plan_date, default_start)

    blocks = _build_study_plan_blocks(
        age_group,
        plan_date,
        is_weekend=plan_is_weekend,
        first_start=first_start,
        focus_mins=focus_mins,
        break_mins=break_mins,
        max_blocks=max_blocks,
        bedtime=age_settings.bedtime,
    )

    if not blocks and not rest_tonight:
        rest_tonight = True
        plan_date = local_now.date() + timedelta(days=1)
        plan_is_weekend = plan_date.weekday() in (5, 6)
        focus_mins, break_mins, max_blocks, default_start = day_settings(plan_is_weekend)
        first_start = datetime.combine(plan_date, default_start)
        blocks = _build_study_plan_blocks(
            age_group,
            plan_date,
            is_weekend=plan_is_weekend,
            first_start=first_start,
            focus_mins=focus_mins,
            break_mins=break_mins,
            max_blocks=max_blocks,
            bedtime=age_settings.bedtime,
        )

    day_mode = "rest_tonight" if rest_tonight else (
        "weekend_light" if plan_is_weekend else "weekday_after_school"
    )
    if rest_tonight:
        plan_label = "Tomorrow's light plan" if plan_is_weekend else "Tomorrow's plan"
        encouraging_tip = "It's time to rest tonight; tomorrow is a fresh chance to try a light plan."
    elif plan_is_weekend:
        plan_label = "Today's light plan"
        encouraging_tip = (
            "Keep study optional and light today; leave plenty of time for rest, outdoor play, "
            "and hobbies."
        )
    else:
        plan_label = "Today's plan"
        encouraging_tip = (
            "Start after school with one manageable task, then take a real break between blocks."
        )
    return _StudyPlanSchedule(
        focus_block_mins=focus_mins,
        break_mins=break_mins,
        blocks=blocks,
        day_mode=day_mode,
        plan_label=plan_label,
        is_weekend=is_weekend,
        encouraging_tip=encouraging_tip,
    )


class RecommendationRead(BaseModel):
    action_type: str
    label: str
    reason: str
    parameters: dict[str, Any]
    requires_parent_confirmation: bool = True


def _family_names(session: Session, child: User) -> list[str]:
    if child.family_id is None:
        return [child.name]
    return list(
        session.exec(select(User.name).where(User.family_id == child.family_id)).all()
    )


def _require_ai_enabled(session: Session) -> None:
    if not is_ai_engine_enabled(session):
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="AI disabled",
        )


def _digital_biomarkers(
    session: Session, child: User, tz_offset_mins: int
) -> DigitalBiomarkersRead:
    _require_ai_enabled(session)
    return DigitalBiomarkersRead.model_validate(
        calculate_digital_biomarkers(
            session, child, tz_offset_mins=tz_offset_mins
        )
    )


@router.get("/habits/my", response_model=ChildHabitInsightRead)
def get_my_habit_insight(
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    tz_offset_mins: int = Query(default=0, ge=-720, le=840),
    session: Session = Depends(get_session),
) -> ChildHabitInsightRead:
    _require_ai_enabled(session)
    insight = analyze_habit_summary(
        session,
        current_user,
        summary_date=habit_summary_date(tz_offset_mins),
        family_names=_family_names(session, current_user),
    )
    return ChildHabitInsightRead.model_validate(insight)


@router.get("/habits/{child_user_id}", response_model=ParentHabitInsightRead)
def get_child_habit_insight(
    child: User = Depends(require_consent(PermissionType.usage_summary, "usage")),
    tz_offset_mins: int = Query(default=0, ge=-720, le=840),
    session: Session = Depends(get_session),
) -> ParentHabitInsightRead:
    _require_ai_enabled(session)
    insight = analyze_habit_summary(
        session,
        child,
        summary_date=habit_summary_date(tz_offset_mins),
        family_names=_family_names(session, child),
    )
    return ParentHabitInsightRead.model_validate(insight)


@router.get("/biomarkers/my", response_model=DigitalBiomarkersRead)
def get_my_digital_biomarkers(
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    tz_offset_mins: int = Query(default=0, ge=-720, le=840),
    session: Session = Depends(get_session),
) -> DigitalBiomarkersRead:
    return _digital_biomarkers(session, current_user, tz_offset_mins)


@router.get(
    "/biomarkers/{child_user_id}", response_model=DigitalBiomarkersRead
)
def get_child_digital_biomarkers(
    child: User = Depends(require_consent(PermissionType.usage_summary, "usage")),
    tz_offset_mins: int = Query(default=0, ge=-720, le=840),
    session: Session = Depends(get_session),
) -> DigitalBiomarkersRead:
    return _digital_biomarkers(session, child, tz_offset_mins)


@router.get("/glassbox/my", response_model=list[GlassboxRequestRead])
def get_my_glassbox_requests(
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> list[GlassboxRequestRead]:
    _require_ai_enabled(session)
    assert current_user.id is not None
    scope_marker = f'"child_user_id":{current_user.id},'
    entries = session.exec(
        select(SystemLogAndConfig)
        .where(
            SystemLogAndConfig.event_type == "GEMINI_REQUEST",
            SystemLogAndConfig.details.contains(scope_marker),
        )
        .order_by(SystemLogAndConfig.created_at.desc(), SystemLogAndConfig.id.desc())
        .limit(10)
    ).all()
    result: list[GlassboxRequestRead] = []
    for entry in entries:
        try:
            payload = json.loads(entry.details or "")
        except json.JSONDecodeError as exc:
            raise HTTPException(
                status_code=500, detail="Invalid Gemini request log payload"
            ) from exc
        if (
            not isinstance(payload, dict)
            or payload.get("child_user_id") != current_user.id
            or not isinstance(payload.get("payload"), dict)
        ):
            raise HTTPException(
                status_code=500, detail="Invalid Gemini request log payload"
            )
        result.append(
            GlassboxRequestRead(
                created_at=entry.created_at,
                payload=payload["payload"],
            )
        )
    return result


@router.post("/study-chat/my", response_model=StudyChatResponse)
@limiter.limit("20/minute")
def post_my_study_chat(
    request: Request,
    payload: StudyChatRequest,
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> StudyChatResponse:
    assert current_user.id is not None
    result = study_chat_reply(
        session,
        child_user_id=current_user.id,
        age_group=current_user.age_group,
        message=payload.message,
        history=[(turn.role, turn.text) for turn in payload.history],
        hint_level=payload.hint_level,
        family_names=_family_names(session, current_user),
    )
    return StudyChatResponse(
        reply=result.reply,
        ai_source=result.ai_source,
        safety_flagged=result.safety_flagged,
        tutor_mode=result.tutor_mode,
        next_hint_level=result.next_hint_level,
    )


@router.post("/study-buddy/image", response_model=StudyBuddyImageRead)
@limiter.limit("6/minute")
def post_study_buddy_image(
    request: Request,
    payload: StudyBuddyImageWrite,
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> StudyBuddyImageRead:
    assert current_user.id is not None
    if not is_ai_engine_enabled(session):
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="AI disabled",
        )
    if not settings.gemini_api_key.strip():
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="AI is unavailable",
        )
    try:
        image_bytes = base64.b64decode(payload.image_base64, validate=True)
    except (binascii.Error, ValueError) as error:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail="Image must be valid base64-encoded JPEG data",
        ) from error
    if not image_bytes:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail="Image cannot be empty",
        )
    if len(image_bytes) > 2 * 1024 * 1024:
        raise HTTPException(
            status_code=status.HTTP_413_REQUEST_ENTITY_TOO_LARGE,
            detail="Image must be at most 2 MB",
        )
    if not image_bytes.startswith(b"\xff\xd8\xff"):
        raise HTTPException(
            status_code=status.HTTP_415_UNSUPPORTED_MEDIA_TYPE,
            detail="Image must contain JPEG data",
        )
    try:
        reply = study_buddy_image_reply(
            session,
            child_user_id=current_user.id,
            age_group=current_user.age_group,
            image_bytes=image_bytes,
            mime_type=payload.mime_type,
            prompt=payload.prompt,
            family_names=_family_names(session, current_user),
        )
    except ValueError as error:
        if str(error) == "AI is disabled":
            raise HTTPException(
                status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
                detail="AI disabled",
            ) from error
        raise HTTPException(
            status_code=status.HTTP_502_BAD_GATEWAY,
            detail="Study Buddy could not read that image",
        ) from error
    except httpx.HTTPError as error:
        raise HTTPException(
            status_code=status.HTTP_502_BAD_GATEWAY,
            detail="Study Buddy could not read that image",
        ) from error
    return StudyBuddyImageRead(reply=reply)


@router.get("/study-plan/my", response_model=StudyPlanRead)
def get_my_study_plan(
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    tz_offset_mins: int = Query(default=0, ge=-720, le=840),
    session: Session = Depends(get_session),
) -> StudyPlanRead:
    assert current_user.id is not None
    local_now = (
        datetime.now(timezone.utc) + timedelta(minutes=tz_offset_mins)
    ).replace(tzinfo=None)
    local_date = local_now.date()
    schedule = _study_plan_schedule(current_user.age_group, local_now)
    recent_start = local_date - timedelta(days=7)
    rows = session.exec(
        select(UsageLog)
        .join(Device, Device.id == UsageLog.device_id)
        .where(
            Device.child_user_id == current_user.id,
            UsageLog.usage_date >= recent_start,
            UsageLog.usage_date <= local_date,
        )
    ).all()
    daily_totals: dict[date, list[tuple[str, int]]] = {}
    for row in rows:
        daily_totals.setdefault(row.usage_date, []).append(
            (row.category, row.duration_mins)
        )
    recent_usage = [
        habit_breakdown(day_rows)[:3] for day_rows in daily_totals.values()
    ]
    recent_study = sum(day[0] for day in recent_usage)
    recent_entertainment = sum(day[1] for day in recent_usage)
    recent_other = sum(day[2] for day in recent_usage)

    tip = schedule.encouraging_tip
    focus_score = round(recent_study * 100 / (recent_study + recent_entertainment + recent_other)) if (
        recent_study + recent_entertainment + recent_other
    ) else 0
    fatigue_level = (
        "high"
        if recent_entertainment >= max(180, recent_study * 2)
        else "medium"
        if recent_entertainment >= recent_study
        else "low"
    )
    ai_source = "rule_fallback"
    coaching_note: str | None = None
    if is_ai_engine_enabled(session) and settings.gemini_api_key.strip():
        try:
            coaching_note = _gemini_study_plan(
                session,
                child_user_id=current_user.id,
                local_date=local_date,
                age_group=current_user.age_group,
                focus_score=focus_score,
                study_bucket=_minutes_bucket(recent_study),
                entertainment_bucket=_minutes_bucket(recent_entertainment),
                other_bucket=_minutes_bucket(recent_other),
                fatigue_level=fatigue_level,
                day_mode=schedule.day_mode,
                is_weekend=schedule.is_weekend,
            )
            ai_source = "gemini"
        except (httpx.HTTPError, ValueError, KeyError, IndexError, TypeError):
            ai_source = "rule_fallback"
            coaching_note = None
    return StudyPlanRead(
        local_date=local_date,
        age_group=current_user.age_group.value,
        focus_block_mins=schedule.focus_block_mins,
        break_mins=schedule.break_mins,
        blocks=schedule.blocks,
        recent_usage_study_mins=recent_study,
        recent_usage_entertainment_mins=recent_entertainment,
        recent_usage_other_mins=recent_other,
        recent_usage_days_available=len(recent_usage),
        encouraging_tip=tip,
        ai_source=ai_source,
        coaching_note=coaching_note,
        day_mode=schedule.day_mode,
        plan_label=schedule.plan_label,
        is_weekend=schedule.is_weekend,
    )


@router.get(
    "/recommendations/{child_user_id}",
    response_model=list[RecommendationRead],
)
def get_child_ai_recommendations(
    child: User = Depends(require_consent(PermissionType.usage_summary, "usage")),
    session: Session = Depends(get_session),
) -> list[RecommendationRead]:
    _require_ai_enabled(session)
    assert child.id is not None and child.family_id is not None
    today = habit_summary_date()
    rows = session.exec(
        select(UsageLog)
        .join(Device, Device.id == UsageLog.device_id)
        .where(
            Device.child_user_id == child.id,
            UsageLog.usage_date >= today - timedelta(days=14),
            UsageLog.usage_date <= today,
        )
        .order_by(UsageLog.usage_date.desc())
    ).all()
    entertainment_by_app: dict[str, dict[str, Any]] = {}
    for row in rows:
        if row.category.strip().casefold() not in {
            "entertainment",
            "social",
            "game",
            "games",
            "gaming",
            "video",
            "music",
            "streaming",
        }:
            continue
        app = entertainment_by_app.setdefault(
            row.package_name,
            {"app_name": row.app_name, "minutes": 0, "days": set()},
        )
        app["minutes"] += max(0, row.duration_mins)
        app["days"].add(row.usage_date)

    recommendations: list[RecommendationRead] = []
    if entertainment_by_app:
        package_name, app = max(
            entertainment_by_app.items(), key=lambda item: item[1]["minutes"]
        )
        average_mins = round(app["minutes"] / len(app["days"]))
        suggested_limit = max(30, min(120, round(average_mins / 15) * 15))
        recommendations.append(
            RecommendationRead(
                action_type="SET_TIME_LIMIT",
                label=f"Review a daily limit for {app['app_name']}",
                reason=(
                    f"This app averaged about {average_mins} minutes across "
                    f"{len(app['days'])} recent usage days."
                ),
                parameters={
                    "method": "PUT",
                    "path": f"/policies/{child.id}",
                    "body": {
                        "package_name": package_name,
                        "app_name": app["app_name"],
                        "time_limit_mins": suggested_limit,
                        "is_blocked": False,
                    },
                },
            )
        )

    existing_bedtime = session.exec(
        select(ScheduleRule).where(
            ScheduleRule.child_user_id == child.id,
            ScheduleRule.schedule_type == ScheduleType.BEDTIME,
            ScheduleRule.enabled.is_(True),
        )
    ).first()
    if existing_bedtime is None and len(recommendations) < 3:
        bedtime_start = {
            "KIDS_6_10": "20:30:00",
            "PRETEEN_11_14": "21:00:00",
            "TEEN_15_17": "22:00:00",
        }[child.age_group.value]
        recommendations.append(
            RecommendationRead(
                action_type="CREATE_BEDTIME",
                label="Consider a consistent bedtime window",
                reason=(
                    "A predictable wind-down window can support rest. Review the "
                    "suggested times with your child before applying."
                ),
                parameters={
                    "method": "POST",
                    "path": f"/policies/schedules/{child.id}",
                    "body": {
                        "schedule_type": "BEDTIME",
                        "days_of_week": [0, 1, 2, 3, 4, 5, 6],
                        "start_time": bedtime_start,
                        "end_time": "07:00:00",
                        "enabled": True,
                        "allowed_packages": [],
                    },
                },
            )
        )
    return recommendations


@router.post("/notifications/screen", response_model=NotificationScreenRead)
def screen_child_notification(
    payload: NotificationScreenWrite,
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> NotificationScreenRead:
    assert current_user.id is not None
    consent = session.exec(
        select(ConsentPermission.status).where(
            ConsentPermission.child_user_id == current_user.id,
            ConsentPermission.permission_type == PermissionType.notification_content,
        )
    ).first()
    if consent != ConsentStatus.GRANTED:
        # Do not scrub, classify, log, or persist notification text without consent.
        return NotificationScreenRead(status="ignored")
    if current_user.family_id is None:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="Child must belong to a family to send safety alerts",
        )
    flagged_alert, screening_layer, created = screen_and_store_notification(
        session,
        current_user,
        payload.source_app,
        payload.raw_text,
        _family_names(session, current_user),
        allow_gemini=is_ai_engine_enabled(session)
        and settings.gemini_api_key.strip() != "",
        ml_tier=payload.ml_tier,
    )
    if flagged_alert is None:
        return NotificationScreenRead(
            status="screened",
            flagged=False,
            screening_layer=screening_layer,
        )
    if not created:
        return NotificationScreenRead(
            status="screened",
            flagged=True,
            alert_id=flagged_alert.id,
            severity=flagged_alert.severity,
            category=flagged_alert.category,
            confidence=flagged_alert.confidence,
            screening_layer=screening_layer,
        )
    if flagged_alert.severity in {
        NotificationSeverity.MEDIUM,
        NotificationSeverity.HIGH,
    }:
        parent_alert = Alert(
            family_id=current_user.family_id,
            child_user_id=current_user.id,
            alert_type="FLAGGED_NOTIFICATION",
            severity={
                NotificationSeverity.MEDIUM: AlertSeverity.WARNING,
                NotificationSeverity.HIGH: AlertSeverity.CRITICAL,
            }[flagged_alert.severity],
            message="A safety notification needs review in GuardianAI.",
            created_at=utcnow(),
        )
        session.add(parent_alert)
        session.commit()
        session.refresh(parent_alert)
        category_label = flagged_alert.category.replace("_", " ").title()
        send_family_notification(
            session,
            current_user.family_id,
            title=f"Safety Alert: {category_label}",
            body=f"Flagged content in {flagged_alert.source_app}. Tap to review.",
            data_type="FLAGGED_NOTIFICATION",
            extra_data={
                "child_id": str(current_user.id),
                "alert_id": str(flagged_alert.id),
                "severity": flagged_alert.severity.value,
                "category": flagged_alert.category,
            },
            notification_tag=f"guardian-flagged-{flagged_alert.id}",
        )
    return NotificationScreenRead(
        status="screened",
        flagged=True,
        alert_id=flagged_alert.id,
        severity=flagged_alert.severity,
        category=flagged_alert.category,
        confidence=flagged_alert.confidence,
        screening_layer=screening_layer,
    )


@router.get(
    "/flagged/{child_user_id}",
    response_model=list[FlaggedNotificationRead],
)
def get_child_flagged_notifications(
    child: User = Depends(
        require_consent(PermissionType.notification_content, "flagged_content")
    ),
    limit: int = Query(default=50, ge=1, le=200),
    session: Session = Depends(get_session),
) -> list[FlaggedNotificationRead]:
    _require_ai_enabled(session)
    assert child.id is not None
    alerts = session.exec(
        select(FlaggedNotificationAlert)
        .where(FlaggedNotificationAlert.child_user_id == child.id)
        .order_by(
            FlaggedNotificationAlert.created_at.desc(),
            FlaggedNotificationAlert.id.desc(),
        )
        .limit(limit)
    ).all()
    return [FlaggedNotificationRead.model_validate(alert) for alert in alerts]


@router.post(
    "/flagged/{alert_id}/ack",
    response_model=FlaggedNotificationRead,
)
def acknowledge_flagged_notification(
    alert_id: int,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> FlaggedNotificationRead:
    if current_user.family_id is None or current_user.id is None:
        raise HTTPException(status_code=404, detail="Family not found")

    flagged_alert = session.get(FlaggedNotificationAlert, alert_id)
    child = (
        session.get(User, flagged_alert.child_user_id)
        if flagged_alert is not None
        else None
    )
    if (
        flagged_alert is None
        or child is None
        or child.role != UserRole.CHILD
        or child.family_id != current_user.family_id
    ):
        record_audit_event(
            session,
            family_id=current_user.family_id,
            actor_user_id=current_user.id,
            child_user_id=None,
            action="ACK:notification_content",
            resource="flagged_content",
            result=AuditResult.DENIED,
        )
        raise HTTPException(status_code=404, detail="Flagged notification not found")

    consent = session.exec(
        select(ConsentPermission.status).where(
            ConsentPermission.child_user_id == child.id,
            ConsentPermission.permission_type == PermissionType.notification_content,
        )
    ).first()
    if consent != ConsentStatus.GRANTED:
        record_audit_event(
            session,
            family_id=current_user.family_id,
            actor_user_id=current_user.id,
            child_user_id=child.id,
            action="ACK:notification_content",
            resource="flagged_content",
            result=AuditResult.DENIED,
        )
        raise HTTPException(
            status_code=403,
            detail="Access paused by child consent (notification_content)",
        )

    flagged_alert.parent_ack = True
    session.add(flagged_alert)
    record_audit_event(
        session,
        family_id=current_user.family_id,
        actor_user_id=current_user.id,
        child_user_id=child.id,
        action="ACK:notification_content",
        resource="flagged_content",
        result=AuditResult.ALLOWED,
    )
    session.refresh(flagged_alert)
    return FlaggedNotificationRead.model_validate(flagged_alert)


# --------------------------------------------------------------------------
# Feature B: Consented Search & YouTube Safety Screening
# --------------------------------------------------------------------------


class SearchScreenRequest(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True)

    source_app: str = Field(min_length=1, max_length=120)
    raw_query: str = Field(min_length=1, max_length=500)


class SearchScreenRead(BaseModel):
    flagged: bool
    risk_label: str | None = None
    severity: NotificationSeverity | None = None
    screening_layer: str = "keyword_rules"


_SEARCH_RISK_RULES: tuple[tuple[str, NotificationSeverity, tuple[str, ...]], ...] = (
    (
        "self_harm",
        NotificationSeverity.HIGH,
        (
            "kill myself",
            "hurt myself",
            "end my life",
            "self-harm",
            "self harm",
            "suicide",
            "want to die",
        ),
    ),
    (
        "adult_nsfw",
        NotificationSeverity.HIGH,
        (
            "porn",
            "pornography",
            "xxx",
            "nsfw",
            "nude video",
            "explicit sex",
            "hentai",
        ),
    ),
    (
        "violence",
        NotificationSeverity.HIGH,
        (
            "murder",
            "how to make a bomb",
            "buy a gun",
            "kill someone",
            "gore video",
            "beheading",
            "stab someone",
        ),
    ),
    (
        "illegal_drugs",
        NotificationSeverity.MEDIUM,
        (
            "buy weed",
            "buy cocaine",
            "how to make meth",
            "buy drugs online",
            "heroin",
            "fentanyl",
        ),
    ),
    (
        "gambling",
        NotificationSeverity.MEDIUM,
        (
            "online casino",
            "real money betting",
            "sports betting",
            "poker real money",
            "betting app",
        ),
    ),
)

_SEARCH_RISK_PATTERNS = tuple(
    (
        category,
        severity,
        tuple(re.compile(rf"\b{re.escape(phrase)}\b", re.IGNORECASE) for phrase in phrases),
    )
    for category, severity, phrases in _SEARCH_RISK_RULES
)


def _match_search_risk(query: str) -> tuple[str, NotificationSeverity] | None:
    for category, severity, patterns in _SEARCH_RISK_PATTERNS:
        if any(pattern.search(query) for pattern in patterns):
            return (category, severity)
    return None


@router.post("/searches/screen", response_model=SearchScreenRead)
def screen_search_query(
    payload: SearchScreenRequest,
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    session: Session = Depends(get_session),
) -> SearchScreenRead:
    if current_user.id is None or current_user.family_id is None:
        raise HTTPException(status_code=400, detail="Child must belong to a family")

    consent = session.exec(
        select(ConsentPermission.status).where(
            ConsentPermission.child_user_id == current_user.id,
            ConsentPermission.permission_type == PermissionType.flagged_searches,
        )
    ).first()
    if consent != ConsentStatus.GRANTED:
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="Search safety screening is paused until flagged_searches consent is granted.",
        )

    scrubbed = scrub_pii(payload.raw_query, names=(current_user.name,))
    matched = _match_search_risk(scrubbed)
    screening_layer = "keyword_rules"

    if (
        matched is None
        and is_ai_engine_enabled(session)
        and settings.gemini_api_key.strip()
    ):
        layer2 = _gemini_notification_layer2(
            session,
            child_user_id=current_user.id,
            scrubbed_preview=scrubbed,
        )
        if layer2 is not None:
            severity, label, _confidence = layer2
            if label.strip().lower() not in {"safe", "clean", "benign", "none"}:
                matched = (label[:80], severity)
                screening_layer = "gemini_layer2"

    if matched is None:
        return SearchScreenRead(flagged=False, screening_layer=screening_layer)

    device = session.exec(
        select(Device)
        .where(Device.child_user_id == current_user.id)
        .order_by(Device.id.desc())
    ).first()
    if device is None or device.id is None:
        raise HTTPException(status_code=400, detail="Child device not registered")

    risk_label, severity = matched
    safe_label = risk_label.strip()[:80] or "risky_search"
    scrubbed_query_preview = " ".join(scrubbed.split())[:180]
    log_entry = FlaggedContentLog(
        device_id=device.id,
        source_type=FlaggedSourceType.search,
        snippet=scrubbed[:280],
        risk_label=safe_label,
        detected_at=utcnow(),
    )
    session.add(log_entry)
    alert = Alert(
        family_id=current_user.family_id,
        child_user_id=current_user.id,
        alert_type="FLAGGED_SEARCH",
        severity=(
            AlertSeverity.CRITICAL
            if severity == NotificationSeverity.HIGH
            else AlertSeverity.WARNING
        ),
        message=f'Flagged search: "{scrubbed_query_preview}"',
        is_read=False,
        created_at=utcnow(),
    )
    session.add(alert)
    session.commit()

    send_family_notification(
        session,
        current_user.family_id,
        title="Search Safety Alert",
        body=f"Flagged search ({safe_label}) detected in {payload.source_app}.",
        data_type="FLAGGED_SEARCH",
    )
    return SearchScreenRead(
        flagged=True,
        risk_label=safe_label,
        severity=severity,
        screening_layer=screening_layer,
    )


# --------------------------------------------------------------------------
# Interactive Parent AI Q&A
# --------------------------------------------------------------------------


class ParentAiAskRequest(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True)

    child_user_id: int
    question: str = Field(default="", max_length=400)
    mode: Literal["HABIT_INSIGHT", "BIOMARKERS", "SUGGESTIONS", "CUSTOM"] = "CUSTOM"


class ParentAiAskResponse(BaseModel):
    answer: str
    mode: str
    source: Literal["gemini", "fallback"]
    generated_at: str
    proposed_rules: list["ParentProposedRule"] = Field(default_factory=list)


class ParentProposedRule(BaseModel):
    model_config = ConfigDict(extra="forbid")

    action: Literal["BLOCK_APP", "ALLOW_APP", "SET_DAILY_LIMIT", "ADD_SCHEDULE"]
    label: str = Field(min_length=1, max_length=100)
    reason: str = Field(min_length=1, max_length=200)
    package_name: str | None = None
    app_name: str | None = None
    time_limit_mins: int | None = Field(default=None, ge=0, le=1440)
    name: str | None = Field(default=None, max_length=80)
    schedule_type: Literal["BEDTIME", "SCHOOL", "CUSTOM"] | None = None
    start_time: str | None = None
    end_time: str | None = None
    days_of_week: list[int] | None = Field(default=None, min_length=1, max_length=7)

    @model_validator(mode="after")
    def validate_action_fields(self) -> "ParentProposedRule":
        if self.action in {"BLOCK_APP", "ALLOW_APP", "SET_DAILY_LIMIT"}:
            if not self.package_name or not self.app_name:
                raise ValueError("app actions require package_name and app_name")
        if self.action == "SET_DAILY_LIMIT" and self.time_limit_mins is None:
            raise ValueError("daily limit action requires time_limit_mins")
        if self.action == "ADD_SCHEDULE":
            if not all(
                (
                    self.name,
                    self.schedule_type,
                    self.start_time,
                    self.end_time,
                    self.days_of_week,
                )
            ):
                raise ValueError("schedule action requires its schedule fields")
            try:
                start = time.fromisoformat(self.start_time or "")
                end = time.fromisoformat(self.end_time or "")
            except ValueError as error:
                raise ValueError("schedule times must be valid") from error
            if start == end:
                raise ValueError("schedule start and end times must differ")
            days = self.days_of_week or []
            if any(day < 0 or day > 6 for day in days) or len(set(days)) != len(days):
                raise ValueError("schedule days must be unique weekdays from 0 to 6")
        return self


def _has_child_consent(
    session: Session,
    child_user_id: int,
    permission_type: PermissionType,
) -> bool:
    status_val = session.exec(
        select(ConsentPermission.status).where(
            ConsentPermission.child_user_id == child_user_id,
            ConsentPermission.permission_type == permission_type,
        )
    ).first()
    return status_val == ConsentStatus.GRANTED


def _parent_ai_fallback(
    mode: str,
    summary: dict[str, Any],
) -> str:
    usage_ok = summary["usage_consent_granted"]
    if not usage_ok and mode in {"HABIT_INSIGHT", "BIOMARKERS", "SUGGESTIONS"}:
        return (
            "Usage summary sharing is currently paused by your child. "
            "You can still discuss healthy sleep, study breaks, and evening screen habits together."
        )
    study = summary.get("study_mins", 0)
    ent = summary.get("entertainment_mins", 0)
    other = summary.get("other_mins", 0)
    total = study + ent + other
    if mode == "HABIT_INSIGHT":
        return (
            f"Today's shared screen time is {total} min "
            f"({study} min study, {ent} min entertainment, {other} min other). "
            "Try celebrating focused study blocks and setting a gentle wind-down before bedtime."
        )
    if mode == "BIOMARKERS":
        risk = summary.get("risk_score", 0)
        fatigue = summary.get("digital_fatigue_index", 0)
        return (
            f"Wellbeing snapshot: risk score {risk}/100 and digital fatigue {fatigue}/100 "
            f"over {summary.get('baseline_days_available', 0)} tracked days. "
            "Keep an eye on sudden evening spikes and encourage short offline breaks."
        )
    if mode == "SUGGESTIONS":
        if ent > study and ent >= 30:
            return (
                "Entertainment time is higher than study time today. "
                "Consider a short Focus Mode block (25 min) after school and a bedtime schedule."
            )
        return (
            "Balance looks steady today. Keep using agreed weekly goals and "
            "check in briefly about which apps help vs. distract during study time."
        )
    if usage_ok:
        return (
            f"Based on today's shared summary ({total} min total: {study} min study, "
            f"{ent} min entertainment), try one small predictable routine around homework and bedtime."
        )
    return (
        "Live AI is temporarily unavailable and usage sharing is paused. "
        "Try asking again in a moment, or focus on agreed family screen-time routines."
    )


def _validated_parent_proposals(
    raw_proposals: list[Any],
    app_catalog: list[dict[str, Any]],
    family_names: tuple[str, ...] = (),
) -> list[ParentProposedRule]:
    apps_by_package = {
        app["package_name"]: app
        for app in app_catalog
        if isinstance(app.get("package_name"), str)
    }
    validated: list[ParentProposedRule] = []
    for raw in raw_proposals:
        try:
            proposal = ParentProposedRule.model_validate(raw)
        except ValidationError:
            continue
        if proposal.action != "ADD_SCHEDULE":
            app = apps_by_package.get(proposal.package_name or "")
            if app is None:
                continue
            updates = {"app_name": app["app_name"]}
        else:
            updates = {}
        for field_name in ("label", "reason", "name"):
            field_value = getattr(proposal, field_name)
            if field_value:
                updates[field_name] = scrub_pii(field_value, names=family_names)
        proposal = proposal.model_copy(update=updates)
        validated.append(proposal)
        if len(validated) >= 12:
            break
    return validated


@router.post("/parent/ask", response_model=ParentAiAskResponse)
def ask_parent_ai(
    payload: ParentAiAskRequest,
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> ParentAiAskResponse:
    if current_user.id is None or current_user.family_id is None:
        raise HTTPException(status_code=404, detail="Family not found")

    child = session.get(User, payload.child_user_id)
    if (
        child is None
        or child.role != UserRole.CHILD
        or child.family_id != current_user.family_id
        or child.id is None
    ):
        record_audit_event(
            session,
            family_id=current_user.family_id,
            actor_user_id=current_user.id,
            child_user_id=None,
            action="PARENT_AI_ASK",
            resource="ai",
            result=AuditResult.DENIED,
        )
        raise HTTPException(status_code=404, detail="Child not found")

    greeting = short_greeting_reply(payload.question)
    if greeting is not None:
        record_audit_event(
            session,
            family_id=current_user.family_id,
            actor_user_id=current_user.id,
            child_user_id=child.id,
            action="PARENT_AI_ASK",
            resource="ai",
            result=AuditResult.ALLOWED,
        )
        return ParentAiAskResponse(
            answer=greeting,
            mode=payload.mode,
            source="fallback",
            generated_at=utcnow().isoformat(),
        )

    usage_ok = _has_child_consent(session, child.id, PermissionType.usage_summary)
    searches_ok = _has_child_consent(session, child.id, PermissionType.flagged_searches)
    notif_ok = _has_child_consent(session, child.id, PermissionType.notification_content)

    age_tier = child.age_group.value if isinstance(child.age_group, AgeGroup) else str(child.age_group)
    summary: dict[str, Any] = {
        "age_group": age_tier,
        "usage_consent_granted": usage_ok,
        "flagged_searches_consent_granted": searches_ok,
        "flagged_notifications_consent_granted": notif_ok,
    }

    installed_apps = session.exec(
        select(ChildInstalledApp).where(
            ChildInstalledApp.family_id == current_user.family_id,
            ChildInstalledApp.child_user_id == child.id,
        )
    ).all()
    app_policies = session.exec(
        select(AppRestrictionPolicy).where(
            AppRestrictionPolicy.family_id == current_user.family_id,
            AppRestrictionPolicy.child_user_id == child.id,
        )
    ).all()
    policies_by_package = {policy.package_name: policy for policy in app_policies}
    app_minutes_today: dict[str, int] = {}

    if usage_ok:
        today = habit_summary_date(0)
        device_ids = session.exec(
            select(Device.id).where(Device.child_user_id == child.id)
        ).all()
        valid_device_ids = [d for d in device_ids if d is not None]
        if valid_device_ids:
            day_start = datetime(today.year, today.month, today.day, tzinfo=timezone.utc)
            day_end = day_start + timedelta(days=1)
            usage_rows = session.exec(
                select(
                    UsageLog.package_name,
                    UsageLog.category,
                    UsageLog.duration_mins,
                )
                .where(
                    UsageLog.device_id.in_(valid_device_ids),  # type: ignore[attr-defined]
                    UsageLog.recorded_at >= day_start,
                    UsageLog.recorded_at < day_end,
                )
            ).all()
            study, ent, other, focus_score = habit_breakdown(
                [(row.category, row.duration_mins) for row in usage_rows]
            )
            for row in usage_rows:
                app_minutes_today[row.package_name] = (
                    app_minutes_today.get(row.package_name, 0) + row.duration_mins
                )
            summary.update(
                {
                    "study_mins": study,
                    "entertainment_mins": ent,
                    "other_mins": other,
                    "focus_score": focus_score,
                }
            )
            bio = calculate_digital_biomarkers(session, child, tz_offset_mins=0)
            summary.update(
                {
                    "risk_score": bio.get("risk_score", 0),
                    "digital_fatigue_index": bio.get("digital_fatigue_index", 0),
                    "baseline_avg_mins": bio.get("baseline_avg_mins", 0),
                    "baseline_days_available": bio.get("baseline_days_available", 0),
                    "anomaly_detected": bool(bio.get("anomaly_detected", False)),
                }
            )

    app_catalog: list[dict[str, Any]] = []
    for app in sorted(
        installed_apps,
        key=lambda item: (item.app_name.casefold(), item.package_name),
    )[:100]:
        policy = policies_by_package.get(app.package_name)
        app_summary: dict[str, Any] = {
            "package_name": app.package_name,
            "app_name": app.app_name,
            "category": app.category,
            "is_blocked": policy.is_blocked if policy is not None else False,
            "time_limit_mins": (
                policy.time_limit_mins if policy is not None else None
            ),
        }
        if usage_ok:
            app_summary["usage_today_mins"] = app_minutes_today.get(
                app.package_name, 0
            )
        app_catalog.append(app_summary)
    summary["tracked_apps"] = app_catalog

    if notif_ok:
        unacked_count = len(
            session.exec(
                select(FlaggedNotificationAlert.id).where(
                    FlaggedNotificationAlert.child_user_id == child.id,
                    FlaggedNotificationAlert.parent_ack == False,  # noqa: E712
                )
            ).all()
        )
        summary["unreviewed_flagged_notifications"] = unacked_count

    if searches_ok:
        cutoff = utcnow() - timedelta(days=7)
        search_alert_count = len(
            session.exec(
                select(Alert.id).where(
                    Alert.child_user_id == child.id,
                    Alert.alert_type == "FLAGGED_SEARCH",
                    Alert.created_at >= cutoff,
                )
            ).all()
        )
        summary["flagged_search_alerts_7d"] = search_alert_count

    scrubbed_question = scrub_pii(payload.question, names=(child.name, current_user.name))
    default_prompts = {
        "HABIT_INSIGHT": "Summarize today's screen habits and give one encouraging tip for a parent.",
        "BIOMARKERS": "Explain the digital wellbeing and fatigue indicators in plain language.",
        "SUGGESTIONS": "Give 2 to 3 practical, non-punitive suggestions for healthier screen balance.",
        "CUSTOM": scrubbed_question or "Give a brief, supportive digital wellbeing check-in.",
    }
    prompt_text = (
        scrubbed_question
        if payload.mode == "CUSTOM" and scrubbed_question
        else default_prompts[payload.mode]
    )

    generated_at = utcnow().isoformat()
    if is_ai_engine_enabled(session) and settings.gemini_api_key.strip():
        generated = _parent_ai_rule_proposals(
            session,
            question=prompt_text,
            app_catalog=app_catalog,
            context_summary=summary,
            child_user_id=child.id,
        )
        if generated is not None:
            answer = scrub_pii(
                generated["answer"],
                names=(child.name, current_user.name),
            )
            proposals = _validated_parent_proposals(
                generated["proposed_rules"],
                app_catalog,
                (child.name, current_user.name),
            )
            record_audit_event(
                session,
                family_id=current_user.family_id,
                actor_user_id=current_user.id,
                child_user_id=child.id,
                action="PARENT_AI_ASK",
                resource="ai",
                result=AuditResult.ALLOWED,
            )
            return ParentAiAskResponse(
                answer=answer,
                mode=payload.mode,
                source="gemini",
                generated_at=generated_at,
                proposed_rules=proposals,
            )

    generated_fallback = _parent_ai_rule_fallback(prompt_text, app_catalog)
    proposals = _validated_parent_proposals(
        generated_fallback["proposed_rules"],
        app_catalog,
        (child.name, current_user.name),
    )
    fallback = (
        generated_fallback["answer"]
        if proposals or payload.mode == "CUSTOM"
        else _parent_ai_fallback(payload.mode, summary)
    )
    return ParentAiAskResponse(
        answer=fallback,
        mode=payload.mode,
        source="fallback",
        generated_at=generated_at,
        proposed_rules=proposals,
    )


# --------------------------------------------------------------------------
# Feature D: 7-Day AI Habit Forecast
# --------------------------------------------------------------------------


class ForecastPointRead(BaseModel):
    day_offset: int
    predicted_minutes: int
    is_weekend: bool


class HabitForecastRead(BaseModel):
    trend: Literal["IMPROVING", "STEADY", "RISING_RISK"]
    predicted_daily_avg_mins: int
    predicted_focus_score: int
    slope_mins_per_day: float
    points: list[ForecastPointRead]
    summary: str
    ai_source: Literal["gemini", "trend_model"]
    history_days: int


@router.get("/forecast/{child_user_id}", response_model=HabitForecastRead)
def get_child_habit_forecast(
    tz_offset_mins: int = Query(default=0, ge=-840, le=840),
    child: User = Depends(require_consent(PermissionType.usage_summary, "usage")),
    session: Session = Depends(get_session),
) -> HabitForecastRead:
    _require_ai_enabled(session)
    assert child.id is not None

    today = habit_summary_date(tz_offset_mins)
    window_start = utcnow() - timedelta(days=14)
    device_ids = [
        d
        for d in session.exec(
            select(Device.id).where(Device.child_user_id == child.id)
        ).all()
        if d is not None
    ]

    by_day: dict[date, list[tuple[str, int]]] = {}
    if device_ids:
        logs = session.exec(
            select(UsageLog.category, UsageLog.duration_mins, UsageLog.recorded_at).where(
                UsageLog.device_id.in_(device_ids),  # type: ignore[attr-defined]
                UsageLog.recorded_at >= window_start,
            )
        ).all()
        for category, duration_mins, recorded_at in logs:
            day = habit_summary_date(tz_offset_mins, now=recorded_at)
            by_day.setdefault(day, []).append((category, duration_mins))

    daily_history: list[DailyUsageAggregate] = []
    for day, rows in sorted(by_day.items()):
        study, ent, other, _score = habit_breakdown(rows)
        daily_history.append(
            DailyUsageAggregate(
                day=day,
                total_minutes=study + ent + other,
                study_minutes=study,
                entertainment_minutes=ent,
            )
        )

    forecast = compute_habit_forecast(daily_history, today=today)
    fallback_summary = (
        f"Projected daily screen time is {forecast.predicted_daily_avg_mins} min "
        f"(trend: {forecast.trend.replace('_', ' ').lower()}) with a focus score around "
        f"{forecast.predicted_focus_score}/100. "
        "Keep supporting predictable study blocks and calm evening wind-downs."
    )
    summary_text = fallback_summary
    ai_source: Literal["gemini", "trend_model"] = "trend_model"

    if settings.gemini_api_key.strip():
        anon_payload = {
            "trend": forecast.trend,
            "predicted_daily_avg_mins": forecast.predicted_daily_avg_mins,
            "predicted_focus_score": forecast.predicted_focus_score,
            "slope_mins_per_day": forecast.slope_mins_per_day,
            "history_days": forecast.history_days,
        }
        _log_gemini_payload(
            session,
            {
                "task": "habit_forecast_summary",
                "pii_scrubbed": True,
                "model": settings.gemini_model,
            },
            child_user_id=child.id,
        )
        url = (
            "https://generativelanguage.googleapis.com/v1beta/models/"
            f"{settings.gemini_model}:generateContent"
        )
        try:
            with httpx.Client(timeout=12.0) as client:
                response = client.post(
                    url,
                    headers={"x-goog-api-key": settings.gemini_api_key},
                    json={
                        "contents": [
                            {
                                "parts": [
                                    {
                                        "text": (
                                            "Write a calm 2-sentence parent takeaway for this "
                                            "anonymized 7-day screen-habit forecast. No names or PII.\n"
                                            f"Forecast: {json.dumps(anon_payload)}"
                                        )
                                    }
                                ]
                            }
                        ],
                        "generationConfig": {"maxOutputTokens": 140, "temperature": 0.3},
                    },
                )
                response.raise_for_status()
                text = _gemini_study_chat_text(response.json()).strip()
                if text:
                    summary_text = text
                    ai_source = "gemini"
        except Exception:
            pass

    return HabitForecastRead(
        trend=forecast.trend,  # type: ignore[arg-type]
        predicted_daily_avg_mins=forecast.predicted_daily_avg_mins,
        predicted_focus_score=forecast.predicted_focus_score,
        slope_mins_per_day=forecast.slope_mins_per_day,
        points=[
            ForecastPointRead(
                day_offset=p.day_offset,
                predicted_minutes=p.predicted_minutes,
                is_weekend=p.is_weekend,
            )
            for p in forecast.points
        ],
        summary=summary_text,
        ai_source=ai_source,
        history_days=forecast.history_days,
    )
