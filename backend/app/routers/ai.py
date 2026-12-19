"""Privacy-gated habit insights and consented notification-preview screening."""

import json
from datetime import date, datetime, timedelta, timezone
from typing import Any

import httpx
from fastapi import APIRouter, Depends, HTTPException, Query, status
from pydantic import BaseModel, ConfigDict, Field
from sqlmodel import Session, select

from app.core.security import get_current_user, require_roles
from app.core.config import settings
from app.db.models import (
    Alert,
    AlertSeverity,
    AuditResult,
    ConsentPermission,
    ConsentStatus,
    Device,
    FlaggedNotificationAlert,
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
    _gemini_study_plan,
    _minutes_bucket,
    analyze_habit_summary,
    habit_breakdown,
    habit_summary_date,
    is_ai_engine_enabled,
    screen_and_store_notification,
)
from app.services.biomarkers import calculate_digital_biomarkers
from app.services.consent_gatekeeper import require_consent
from app.services.audit_service import record_audit_event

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


@router.get("/study-plan/my", response_model=StudyPlanRead)
def get_my_study_plan(
    current_user: User = Depends(require_roles(UserRole.CHILD)),
    tz_offset_mins: int = Query(default=0, ge=-720, le=840),
    session: Session = Depends(get_session),
) -> StudyPlanRead:
    assert current_user.id is not None
    local_date = habit_summary_date(tz_offset_mins)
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

    focus_mins, break_mins = {
        "KIDS_6_10": (20, 5),
        "PRETEEN_11_14": (30, 8),
        "TEEN_15_17": (45, 10),
    }[current_user.age_group.value]
    local_now = datetime.now(timezone.utc) + timedelta(minutes=tz_offset_mins)
    first_start = local_now.replace(second=0, microsecond=0) + timedelta(minutes=30)
    rounded_minute = ((first_start.minute + 14) // 15) * 15
    first_start = first_start.replace(minute=0) + timedelta(minutes=rounded_minute)
    block_focuses = (
        "Start with one small school or study task",
        "Review notes or read a short section",
        "Practice questions or finish one creative task",
    )
    blocks: list[StudyPlanBlockRead] = []
    block_start = first_start
    for number, focus in enumerate(block_focuses, start=1):
        block_end = block_start + timedelta(minutes=focus_mins)
        blocks.append(
            StudyPlanBlockRead(
                block_number=number,
                start_time=block_start.strftime("%H:%M"),
                end_time=block_end.strftime("%H:%M"),
                focus=focus,
            )
        )
        block_start = block_end + timedelta(minutes=break_mins)

    if not recent_usage:
        tip = "Try one short focus block, then decide together what feels manageable."
    elif recent_entertainment > recent_study:
        tip = "A short study block before entertainment can make the day feel more balanced."
    else:
        tip = "You're building a steady routine; keep each block focused on one small goal."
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
            )
            ai_source = "gemini"
        except (httpx.HTTPError, ValueError, KeyError, IndexError, TypeError):
            ai_source = "rule_fallback"
            coaching_note = None
    return StudyPlanRead(
        local_date=local_date,
        age_group=current_user.age_group.value,
        focus_block_mins=focus_mins,
        break_mins=break_mins,
        blocks=blocks,
        recent_usage_study_mins=recent_study,
        recent_usage_entertainment_mins=recent_entertainment,
        recent_usage_other_mins=recent_other,
        recent_usage_days_available=len(recent_usage),
        encouraging_tip=tip,
        ai_source=ai_source,
        coaching_note=coaching_note,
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
    flagged_alert, screening_layer = screen_and_store_notification(
        session,
        current_user,
        payload.source_app,
        payload.raw_text,
        _family_names(session, current_user),
        allow_gemini=is_ai_engine_enabled(session)
        and settings.gemini_api_key.strip() != "",
    )
    if flagged_alert is None:
        return NotificationScreenRead(
            status="screened",
            flagged=False,
            screening_layer=screening_layer,
        )
    parent_alert = Alert(
        family_id=current_user.family_id,
        child_user_id=current_user.id,
        alert_type="FLAGGED_NOTIFICATION",
        severity={
            NotificationSeverity.LOW: AlertSeverity.INFO,
            NotificationSeverity.MEDIUM: AlertSeverity.WARNING,
            NotificationSeverity.HIGH: AlertSeverity.CRITICAL,
        }[flagged_alert.severity],
        message="A safety notification needs review in GuardianAI.",
        created_at=utcnow(),
    )
    session.add(parent_alert)
    session.commit()
    session.refresh(parent_alert)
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
