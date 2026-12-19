"""Consent-bounded habit summaries and notification-preview screening."""

import json
import re
from collections.abc import Iterable
from datetime import date, datetime, timedelta, timezone
from typing import Any

import httpx
from sqlmodel import Session, select

from app.core.config import settings
from app.db.models import (
    AgeGroup,
    Device,
    FlaggedNotificationAlert,
    HabitInsight,
    NotificationSeverity,
    SystemConfig,
    SystemLogAndConfig,
    UsageLog,
    User,
    utcnow,
)


EMAIL_PATTERN = re.compile(r"(?<![\w.+-])[\w.+-]+@[\w-]+(?:\.[\w-]+)+(?![\w.-])", re.I)
URL_PATTERN = re.compile(r"\b(?:https?://|www\.)\S+", re.I)
PHONE_PATTERN = re.compile(r"(?<!\w)\+?\d[\d\s().-]{6,}\d(?!\w)")
HANDLE_PATTERN = re.compile(r"(?<![\w.])@[A-Za-z0-9_]{2,}")

STUDY_CATEGORIES = {"study", "education", "educational", "productivity", "books", "book"}
HABIT_INSIGHT_TTL = timedelta(minutes=10)
STUDY_PLAN_CACHE_TTL = timedelta(minutes=10)
_STUDY_PLAN_CACHE: dict[tuple[object, ...], tuple[datetime, str]] = {}
ENTERTAINMENT_CATEGORIES = {
    "entertainment",
    "social",
    "game",
    "games",
    "gaming",
    "video",
    "music",
    "streaming",
}


def habit_summary_date(
    tz_offset_mins: int = 0,
    now: datetime | None = None,
) -> date:
    """Return the date at the caller's UTC offset."""
    current = now or datetime.now(timezone.utc)
    if current.tzinfo is None:
        current = current.replace(tzinfo=timezone.utc)
    return (current.astimezone(timezone.utc) + timedelta(minutes=tz_offset_mins)).date()


def scrub_pii(text: str, names: Iterable[str] = ()) -> str:
    """Remove common contact identifiers and explicitly supplied family names."""
    scrubbed = EMAIL_PATTERN.sub("[email]", text)
    scrubbed = URL_PATTERN.sub("[url]", scrubbed)
    scrubbed = PHONE_PATTERN.sub("[phone]", scrubbed)
    scrubbed = HANDLE_PATTERN.sub("[handle]", scrubbed)
    for name in sorted({name.strip() for name in names if name and name.strip()}, key=len, reverse=True):
        scrubbed = re.sub(
            rf"(?<!\w){re.escape(name)}(?!\w)",
            "[name]",
            scrubbed,
            flags=re.IGNORECASE,
        )
    return re.sub(r"\s+", " ", scrubbed).strip()


def screen_notification_preview(
    source_app: str,
    raw_text: str,
    names: Iterable[str] = (),
) -> tuple[bool, NotificationSeverity | None, str | None, float, str]:
    """Classify a consented notification preview after scrubbing all text PII."""
    scrubbed_excerpt = scrub_pii(raw_text, names)[:500]
    normalized = scrubbed_excerpt.casefold()
    checks: tuple[tuple[str, NotificationSeverity, float, tuple[str, ...]], ...] = (
        (
            "self_harm_risk",
            NotificationSeverity.HIGH,
            0.96,
            ("kill yourself", "kill myself", "end your life", "hurt yourself", "hurt myself", "self-harm", "suicide", "want to die"),
        ),
        (
            "explicit_solicitation",
            NotificationSeverity.HIGH,
            0.97,
            ("send nudes", "send nude", "naked picture", "explicit photo", "send explicit"),
        ),
        (
            "harassment",
            NotificationSeverity.MEDIUM,
            0.82,
            ("i will hurt you", "i will find you", "threaten you", "nobody likes you", "you are worthless"),
        ),
        (
            "cyberbullying",
            NotificationSeverity.LOW,
            0.70,
            ("loser", "ugly", "shut up", "everyone hates you", "made fun of you"),
        ),
    )
    for category, severity, confidence, phrases in checks:
        if any(phrase in normalized for phrase in phrases):
            return True, severity, category, confidence, scrubbed_excerpt
    return False, None, None, 0.0, scrubbed_excerpt


def is_ai_engine_enabled(session: Session) -> bool:
    config = session.get(SystemConfig, "ai_engine_enabled")
    config_enabled = config is None or config.value.strip().casefold() in {"true", "1", "yes", "on"}
    legacy_enabled = session.exec(
        select(SystemLogAndConfig.ai_service_enabled)
        .order_by(SystemLogAndConfig.created_at.desc(), SystemLogAndConfig.id.desc())
        .limit(1)
    ).first()
    return config_enabled and legacy_enabled is not False


def habit_breakdown(
    usage_rows: Iterable[tuple[str, int]],
) -> tuple[int, int, int, int]:
    study = 0
    entertainment = 0
    other = 0
    for category, duration in usage_rows:
        minutes = max(0, int(duration))
        normalized = category.strip().casefold()
        if normalized in STUDY_CATEGORIES:
            study += minutes
        elif normalized in ENTERTAINMENT_CATEGORIES:
            entertainment += minutes
        else:
            other += minutes
    total = study + entertainment + other
    focus_score = round(study * 100 / total) if total else 0
    return study, entertainment, other, focus_score


def _coaching_tip(age_group: AgeGroup, study: int, entertainment: int) -> str:
    if age_group == AgeGroup.KIDS_6_10:
        return "Great job checking in on your app time. Try a short stretch or play break between activities."
    if age_group == AgeGroup.TEEN_15_17:
        return (
            f"You logged {study} study minutes and {entertainment} entertainment minutes. "
            "Choose one small goal for your next focused session."
        )
    return (
        f"You spent {study} minutes on study apps. Try balancing your next session "
        "with a planned screen break."
    )


def _parent_fallback(study: int, entertainment: int, other: int, focus: int) -> str:
    if study + entertainment + other == 0:
        return "There is no app-time summary for today yet."
    balance = "study-led" if study > entertainment else "entertainment-led" if entertainment > study else "balanced"
    return (
        f"Today's tracked app time was {study} study minutes, {entertainment} entertainment minutes, "
        f"and {other} other minutes. The observed pattern was {balance}; focus score: {focus}/100."
    )


def _minutes_bucket(minutes: int) -> str:
    lower = (max(0, minutes) // 30) * 30
    return f"{lower}-{lower + 29}" if minutes else "0"


def _log_gemini_payload(
    session: Session,
    payload: dict[str, Any],
    *,
    child_user_id: int,
) -> None:
    session.add(
        SystemLogAndConfig(
            ai_service_enabled=True,
            event_type="GEMINI_REQUEST",
            details=json.dumps(
                {"child_user_id": child_user_id, "payload": payload},
                sort_keys=True,
                separators=(",", ":"),
            ),
            created_at=utcnow(),
        )
    )
    session.commit()


def _gemini_study_plan(
    session: Session,
    *,
    child_user_id: int,
    local_date: date,
    age_group: AgeGroup,
    focus_score: int,
    study_bucket: str,
    entertainment_bucket: str,
    other_bucket: str,
    fatigue_level: str,
    day_mode: str,
    is_weekend: bool,
) -> str:
    aggregate = {
        "task": "study_plan",
        "age_group": age_group.value,
        "day_mode": day_mode,
        "is_weekend": is_weekend,
        "focus_score": max(0, min(100, focus_score)),
        "study_bucket": study_bucket,
        "entertainment_bucket": entertainment_bucket,
        "other_bucket": other_bucket,
        "fatigue_level": fatigue_level,
    }
    cache_key = (
        child_user_id,
        local_date,
        age_group.value,
        focus_score,
        study_bucket,
        entertainment_bucket,
        other_bucket,
        fatigue_level,
        day_mode,
        is_weekend,
    )
    cached = _STUDY_PLAN_CACHE.get(cache_key)
    if cached is not None:
        cached_at, cached_text = cached
        if utcnow() - cached_at < STUDY_PLAN_CACHE_TTL:
            return cached_text

    payload: dict[str, Any] = {
        "contents": [
            {
                "parts": [
                    {
                        "text": (
                            "Create a concise, encouraging study-plan coaching note "
                            "for an anonymized child, suitable for the supplied day mode "
                            "and weekend flag. If day_mode is rest_tonight, calmly encourage "
                            "rest tonight and do not suggest studying now. Use only this "
                            "aggregate JSON and do not infer identity or invent personal details: "
                            f"{json.dumps(aggregate, sort_keys=True)}"
                        )
                    }
                ]
            }
        ],
        "generationConfig": {"maxOutputTokens": 120, "temperature": 0.2},
    }
    _log_gemini_payload(session, payload, child_user_id=child_user_id)
    url = (
        "https://generativelanguage.googleapis.com/v1beta/models/"
        f"{settings.gemini_model}:generateContent"
    )
    with httpx.Client(timeout=12.0) as client:
        response = client.post(
            url,
            headers={"x-goog-api-key": settings.gemini_api_key},
            json=payload,
        )
        response.raise_for_status()
        body = response.json()
    parts = body.get("candidates", [{}])[0].get("content", {}).get("parts", [])
    generated = " ".join(str(part.get("text", "")) for part in parts).strip()
    if not generated:
        raise ValueError("Gemini returned no study-plan text")
    cleaned = scrub_pii(generated)[:500]
    if not cleaned:
        raise ValueError("Gemini returned no usable study-plan text")
    _STUDY_PLAN_CACHE[cache_key] = (utcnow(), cleaned)
    return cleaned


def _gemini_parent_insight(
    session: Session,
    study: int,
    entertainment: int,
    other: int,
    focus: int,
    *,
    child_user_id: int,
) -> str:
    aggregate = {
        "study_minutes": _minutes_bucket(study),
        "entertainment_minutes": _minutes_bucket(entertainment),
        "other_minutes": _minutes_bucket(other),
        "focus_score_band": "high" if focus >= 70 else "medium" if focus >= 35 else "low",
    }
    payload: dict[str, Any] = {
        "contents": [
            {
                "parts": [
                    {
                        "text": (
                            "Give one concise, nonjudgmental parent insight about this "
                            "anonymized daily wellbeing aggregate. Do not infer identity. "
                            f"Aggregate: {json.dumps(aggregate, sort_keys=True)}"
                        )
                    }
                ]
            }
        ],
        "generationConfig": {"maxOutputTokens": 100, "temperature": 0.2},
    }
    _log_gemini_payload(session, payload, child_user_id=child_user_id)
    url = (
        "https://generativelanguage.googleapis.com/v1beta/models/"
        f"{settings.gemini_model}:generateContent"
    )
    with httpx.Client(timeout=12.0) as client:
        response = client.post(
            url,
            headers={"x-goog-api-key": settings.gemini_api_key},
            json=payload,
        )
        response.raise_for_status()
        body = response.json()
    parts = body.get("candidates", [{}])[0].get("content", {}).get("parts", [])
    generated = " ".join(str(part.get("text", "")) for part in parts).strip()
    if not generated:
        raise ValueError("Gemini returned no insight text")
    return scrub_pii(generated)[:500]


def _habit_insight_is_fresh(insight: HabitInsight, now: datetime) -> bool:
    generated_at = insight.generated_at
    if generated_at.tzinfo is None:
        generated_at = generated_at.replace(tzinfo=timezone.utc)
    age = now - generated_at.astimezone(timezone.utc)
    return timedelta(0) <= age < HABIT_INSIGHT_TTL


def analyze_habit_summary(
    session: Session,
    child: User,
    summary_date: date | None = None,
    family_names: Iterable[str] = (),
) -> HabitInsight:
    """Create or refresh one daily aggregate, using Gemini only for bucketed data."""
    if child.id is None:
        raise ValueError("Child must be persisted before analysis")
    day = summary_date or datetime.now(timezone.utc).date()
    usage_rows = session.exec(
        select(UsageLog.category, UsageLog.duration_mins)
        .join(Device, Device.id == UsageLog.device_id)
        .where(Device.child_user_id == child.id, UsageLog.usage_date == day)
    ).all()
    study, entertainment, other, focus = habit_breakdown(usage_rows)
    existing = session.exec(
        select(HabitInsight).where(
            HabitInsight.child_user_id == child.id,
            HabitInsight.summary_date == day,
        )
    ).first()
    now = utcnow()
    if (
        existing is not None
        and (existing.study_mins, existing.entertainment_mins, existing.other_mins)
        == (study, entertainment, other)
        and _habit_insight_is_fresh(existing, now)
    ):
        return existing

    parent_insight = _parent_fallback(study, entertainment, other, focus)
    if is_ai_engine_enabled(session) and settings.gemini_api_key.strip():
        try:
            parent_insight = _gemini_parent_insight(
                session,
                study,
                entertainment,
                other,
                focus,
                child_user_id=child.id,
            )
        except (httpx.HTTPError, ValueError, KeyError, IndexError, TypeError):
            parent_insight = _parent_fallback(study, entertainment, other, focus)

    cleaned_parent_insight = scrub_pii(parent_insight, (*family_names, child.name))
    if existing is None:
        existing = HabitInsight(
            child_user_id=child.id,
            summary_date=day,
            study_mins=study,
            entertainment_mins=entertainment,
            other_mins=other,
            focus_score=focus,
            coaching_tip=_coaching_tip(child.age_group, study, entertainment),
            parent_insight=cleaned_parent_insight,
            generated_at=now,
        )
    else:
        existing.study_mins = study
        existing.entertainment_mins = entertainment
        existing.other_mins = other
        existing.focus_score = focus
        existing.coaching_tip = _coaching_tip(child.age_group, study, entertainment)
        existing.parent_insight = cleaned_parent_insight
        existing.generated_at = now
    session.add(existing)
    session.commit()
    session.refresh(existing)
    return existing


LAYER2_AMBIGUOUS_CUES = (
    "meet",
    "secret",
    "alone",
    "send",
    "photo",
    "hurt",
    "hate",
    "dumb",
    "weird",
    "address",
)


def notification_layer2_is_eligible(scrubbed_preview: str) -> bool:
    normalized = scrubbed_preview.casefold()
    return (
        len(scrubbed_preview) >= 15
        and any(cue in normalized for cue in LAYER2_AMBIGUOUS_CUES)
    )


def _length_bucket(length: int) -> str:
    if length < 50:
        return "15-49"
    if length < 150:
        return "50-149"
    return "150-plus"


def _gemini_notification_layer2(
    session: Session,
    *,
    child_user_id: int,
    scrubbed_preview: str,
) -> tuple[NotificationSeverity, str, float] | None:
    metadata = {
        "task": "notification_layer2",
        "pii_scrubbed": True,
        "length_bucket": _length_bucket(len(scrubbed_preview)),
        "model": settings.gemini_model,
    }
    _log_gemini_payload(session, metadata, child_user_id=child_user_id)

    envelope: dict[str, Any] = {
        "contents": [
            {
                "parts": [
                    {
                        "text": (
                            "Classify this already PII-scrubbed notification preview "
                            "as JSON only. Return exactly "
                            '{"risk_level":"SAFE|LOW|MEDIUM|HIGH",'
                            '"risk_label":"short label"}. '
                            f"Preview: {scrubbed_preview}"
                        )
                    }
                ]
            }
        ],
        "generationConfig": {"maxOutputTokens": 80, "temperature": 0.1},
    }
    url = (
        "https://generativelanguage.googleapis.com/v1beta/models/"
        f"{settings.gemini_model}:generateContent"
    )
    try:
        with httpx.Client(timeout=12.0) as client:
            response = client.post(
                url,
                headers={"x-goog-api-key": settings.gemini_api_key},
                json=envelope,
            )
            response.raise_for_status()
            body = response.json()
        parts = body.get("candidates", [{}])[0].get("content", {}).get("parts", [])
        generated = " ".join(str(part.get("text", "")) for part in parts).strip()
        if generated.startswith("```"):
            generated = re.sub(r"^```(?:json)?\s*", "", generated, flags=re.I)
            generated = re.sub(r"\s*```$", "", generated)
        parsed = json.loads(generated)
        if not isinstance(parsed, dict):
            return None
        risk_level = str(parsed.get("risk_level", "")).strip().upper()
        risk_label = str(parsed.get("risk_label", "review")).strip()[:80]
        if risk_level == "SAFE":
            return NotificationSeverity.LOW, "safe", 0.20
        if risk_level == "LOW":
            return NotificationSeverity.LOW, risk_label or "review", 0.65
        if risk_level == "MEDIUM":
            return NotificationSeverity.MEDIUM, risk_label or "review", 0.78
        if risk_level == "HIGH":
            return NotificationSeverity.HIGH, risk_label or "review", 0.90
        return None
    except (
        httpx.HTTPError,
        ValueError,
        KeyError,
        IndexError,
        TypeError,
        json.JSONDecodeError,
    ):
        return None


def screen_and_store_notification(
    session: Session,
    child: User,
    source_app: str,
    raw_text: str,
    family_names: Iterable[str] = (),
    allow_gemini: bool = True,
) -> tuple[FlaggedNotificationAlert | None, str]:
    """Screen an already-consented preview; persist only the scrubbed excerpt."""
    flagged, severity, category, confidence, excerpt = screen_notification_preview(
        source_app, raw_text, family_names
    )
    screening_layer = "keyword_rules"
    if not flagged and child.id is not None and allow_gemini:
        if (
            is_ai_engine_enabled(session)
            and settings.gemini_api_key.strip()
            and notification_layer2_is_eligible(excerpt)
        ):
            layer2 = _gemini_notification_layer2(
                session,
                child_user_id=child.id,
                scrubbed_preview=excerpt,
            )
            if layer2 is not None:
                severity, category, confidence = layer2
                if severity == NotificationSeverity.LOW and category == "safe":
                    return None, "gemini_layer2"
                flagged = True
                screening_layer = "gemini_layer2"
    if not flagged or severity is None or category is None or child.id is None:
        return None, screening_layer
    cleaned_source = scrub_pii(source_app, family_names)[:120] or "Unknown app"
    alert = FlaggedNotificationAlert(
        child_user_id=child.id,
        source_app=cleaned_source,
        scrubbed_excerpt=excerpt,
        severity=severity,
        category=category,
        confidence=confidence,
        parent_ack=False,
        created_at=utcnow(),
    )
    session.add(alert)
    session.commit()
    session.refresh(alert)
    return alert, screening_layer
