"""Consent-bounded habit summaries and notification-preview screening."""

import base64
import json
import logging
import re
import threading
from collections.abc import Iterable
from dataclasses import dataclass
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

logger = logging.getLogger(__name__)
_notification_dedupe_lock = threading.Lock()
_NOTIFICATION_DEDUPE_WINDOW = timedelta(seconds=60)

SHORT_GREETING_MESSAGES = {
    "hi": "Hi, I’m here to help.",
    "hii": "Hi, I’m here to help.",
    "hello": "Hello, I’m here to help.",
    "hey": "Hey, I’m here to help.",
    "yo": "Hey, I’m here to help.",
    "good morning": "Good morning, I’m here to help.",
    "good afternoon": "Good afternoon, I’m here to help.",
    "good evening": "Good evening, I’m here to help.",
    "thanks": "You’re welcome, happy to help.",
    "thank you": "You’re welcome, happy to help.",
    "ok": "Sounds good, I’m here if you need me.",
    "okay": "Sounds good, I’m here if you need me.",
}


EMAIL_PATTERN = re.compile(r"(?<![\w.+-])[\w.+-]+@[\w-]+(?:\.[\w-]+)+(?![\w.-])", re.I)
URL_PATTERN = re.compile(r"\b(?:https?://|www\.)\S+", re.I)
PHONE_PATTERN = re.compile(
    r"(?<!\w)(?:"
    r"\+91[\s.-]?[6-9]\d{4}[\s.-]?\d{5}"
    r"|(?:\+1[\s.-]?)?(?:\(\d{3}\)|\d{3})[\s.-]?\d{3}[\s.-]?\d{4}"
    r"|[6-9]\d{9}"
    r")(?!\w)"
)
HANDLE_PATTERN = re.compile(r"(?<![\w.])@[A-Za-z0-9_]{2,}")
ISO_DATE_PATTERN = re.compile(r"\b\d{4}-\d{2}-\d{2}\b")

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
STUDY_CHAT_CRISIS_PHRASES = (
    "kill myself",
    "want to die",
    "hurt myself",
    "end my life",
    "suicide",
    "self harm",
)
STUDY_CHAT_HOMEWORK_CUES = re.compile(
    r"\b(?:solve|calculate|homework|answer|equation|prove|quiz|"
    r"find the value|essay for me|simplify|factor|expand|evaluate|"
    r"derivative|show your work|write my essay)\b",
    re.IGNORECASE,
)
STUDY_CHAT_MATH_EXPRESSION = re.compile(
    r"\b\d+(?:\s*[\+\-*/=×÷^]\s*\d+)+\b"
)


@dataclass(frozen=True)
class StudyChatReply:
    reply: str
    ai_source: str
    safety_flagged: bool
    tutor_mode: str
    next_hint_level: int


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

    def replace_phone(match: re.Match[str]) -> str:
        before = scrubbed[max(0, match.start() - 32) : match.start()]
        after = scrubbed[match.end() : match.end() + 32]
        if re.search(r"\d\s*[+\-*/]\s*$", before) or re.match(
            r"\s*[+\-*/]\s*\d", after
        ):
            return match.group()
        return "[phone]"

    scrubbed = PHONE_PATTERN.sub(replace_phone, scrubbed)
    scrubbed = HANDLE_PATTERN.sub("[handle]", scrubbed)
    for name in sorted({name.strip() for name in names if name and name.strip()}, key=len, reverse=True):
        scrubbed = re.sub(
            rf"(?<!\w){re.escape(name)}(?!\w)",
            "[name]",
            scrubbed,
            flags=re.IGNORECASE,
        )
    return re.sub(r"\s+", " ", scrubbed).strip()


def short_greeting_reply(message: str, *, child: bool = False) -> str | None:
    """Return a short deterministic response for an exact greeting or acknowledgement."""
    normalized = re.sub(r"[^\w]+", " ", message.casefold()).strip()
    if normalized not in SHORT_GREETING_MESSAGES:
        return None
    if child and normalized in {"hi", "hii", "hello", "hey", "yo"}:
        return "Hi, what would you like to study today?"
    return SHORT_GREETING_MESSAGES[normalized]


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
            "grooming_pressure",
            NotificationSeverity.HIGH,
            0.97,
            ("blackmail", "leak your", "expose your", "send nudes"),
        ),
        (
            "explicit_solicitation",
            NotificationSeverity.HIGH,
            0.97,
            (
                "send nudes",
                "send nude",
                "naked picture",
                "naked pictures",
                "explicit photo",
                "explicit photos",
                "send explicit",
            ),
        ),
        (
            "violence_threat",
            NotificationSeverity.HIGH,
            0.95,
            (
                "kill you",
                "i will kill you",
                "going to kill you",
                "gonna kill you",
                "kidnap",
                "abduct",
                "grab you",
                "take you away",
                "hurt your family",
                "know where you live",
                "beat you up",
                "stab you",
                "shoot you",
                "murder you",
                "find you and",
            ),
        ),
        (
            "harassment",
            NotificationSeverity.MEDIUM,
            0.82,
            (
                "i will hurt you",
                "i will find you",
                "threaten you",
            ),
        ),
        (
            "cyberbullying",
            NotificationSeverity.LOW,
            0.70,
            ("loser", "ugly", "shut up", "everyone hates you", "made fun of you"),
        ),
    )
    for category, severity, confidence, phrases in checks:
        if any(
            re.search(r"\b" + re.escape(phrase) + r"\b", normalized, re.IGNORECASE)
            for phrase in phrases
        ):
            return True, severity, category, confidence, scrubbed_excerpt
    return False, None, None, 0.0, scrubbed_excerpt


_NOTIFICATION_UI_CHROME_PATTERNS = (
    re.compile(r"(?:today,\s*)?\d{1,2}:\d{2}(?:\s*[ap]\.?m\.?)?", re.IGNORECASE),
    re.compile(r"\d+\s+unread\s+messages?", re.IGNORECASE),
    re.compile(r"only admins can send messages", re.IGNORECASE),
    re.compile(r"typing(?:\.{1,3}|…)?", re.IGNORECASE),
    re.compile(r"you,\s*\d+\s+others", re.IGNORECASE),
    re.compile(r"count down your group(?:'|’)s top", re.IGNORECASE),
)


def is_notification_ui_chrome(text: str) -> bool:
    normalized = re.sub(r"\s+", " ", text).strip()
    return any(pattern.fullmatch(normalized) for pattern in _NOTIFICATION_UI_CHROME_PATTERNS)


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


def _study_chat_crisis_detected(message: str, history: list[tuple[str, str]]) -> bool:
    user_context = " ".join(
        [message, *(text for role, text in history if role == "user")]
    )
    normalized = re.sub(r"[\s_-]+", " ", user_context.casefold())
    return any(phrase in normalized for phrase in STUDY_CHAT_CRISIS_PHRASES)


def _study_chat_is_homework(message: str) -> bool:
    without_dates = ISO_DATE_PATTERN.sub(" ", message)
    return bool(
        STUDY_CHAT_HOMEWORK_CUES.search(message)
        or STUDY_CHAT_MATH_EXPRESSION.search(without_dates)
        or re.search(r"\bwhat is x\b", message, re.IGNORECASE)
    )


def _study_chat_history_has_active_homework(history: list[tuple[str, str]]) -> bool:
    latest_user_message = next(
        (text for role, text in reversed(history) if role == "user"),
        None,
    )
    return latest_user_message is not None and _study_chat_is_homework(
        latest_user_message
    )


def _study_chat_mode(
    message: str,
    hint_level: int,
    history: list[tuple[str, str]],
) -> tuple[str, int]:
    active_homework = hint_level >= 2 or _study_chat_history_has_active_homework(
        history
    )
    if active_homework:
        if hint_level == 1:
            return "hint_first", 2
        if hint_level == 2:
            return "step_by_step", 3
        return "answer_revealed", 1

    if hint_level == 1:
        if _study_chat_is_homework(message):
            return "hint_first", 2
        return "direct_chat", 1
    return "direct_chat", 1


def _study_chat_age_instruction(age_group: AgeGroup) -> str:
    return {
        AgeGroup.KIDS_6_10: (
            "Use warm, simple words and short sentences. Use fun, familiar "
            "analogies. Encourage breaks and asking a teacher or parent."
        ),
        AgeGroup.PRETEEN_11_14: (
            "Be encouraging and show clear thinking steps. Celebrate effort "
            "and help the student build confidence."
        ),
        AgeGroup.TEEN_15_17: (
            "Be concise and structured. Offer useful exam-preparation "
            "strategies and support a healthy study/rest balance."
        ),
    }[age_group]


def _study_chat_mode_instruction(tutor_mode: str) -> str:
    return {
        "hint_first": (
            "Give ONLY a starting idea or clue and exactly one guiding "
            "question. Do NOT provide the final answer or solve the problem."
        ),
        "step_by_step": (
            "Show the method or path, or a similar solved example. Let the "
            "student complete the final step. Do NOT provide this problem's "
            "final answer."
        ),
        "answer_revealed": (
            "A final answer is allowed now. Give a short, clear explanation "
            "and encourage the student to check their own work."
        ),
        "direct_chat": (
            "Answer the student's real-world curiosity or wellbeing question "
            "naturally and directly; do not force a homework hint format."
        ),
    }[tutor_mode]


def _study_chat_fallback(tutor_mode: str, message: str = "") -> str:
    fallbacks = {
        "hint_first": (
            "What is the question asking you to find? A helpful first clue is "
            "to mark the facts or numbers you already know. Which one stands out?"
        ),
        "step_by_step": (
            "Nice attempt. Check what you are trying to isolate, then choose "
            "the next operation that moves one step closer. Keep the final "
            "step for yourself for now."
        ),
        "answer_revealed": (
            "Great effort getting this far! Check each step carefully to make "
            "sure it follows. Live step-by-step solving activates once the AI "
            "service is connected."
        ),
    }
    if tutor_mode in fallbacks:
        return fallbacks[tutor_mode]
    direct_replies = (
        "Good question! Live AI tutoring is temporarily unavailable, but your "
        "curiosity is worth following. Try asking a teacher or exploring a "
        "trusted book.",
        "I like that you are wondering about this. Live AI tutoring is taking "
        "a short break; keep exploring and we can chat again when it is back.",
        "That is an interesting thing to ask. Live AI tutoring is temporarily "
        "unavailable, but don't lose that curiosity!",
    )
    variant = sum(ord(character) for character in message) % len(direct_replies)
    return direct_replies[variant]


def _study_chat_length_bucket(length: int) -> str:
    if length <= 50:
        return "0-50"
    if length <= 150:
        return "51-150"
    if length <= 300:
        return "151-300"
    if length <= 500:
        return "301-500"
    return "501+"


def _strip_latex_and_markdown(text: str) -> str:
    cleaned = re.sub(
        r"(?<!\$)\$(?!\$)([^$\n]+)(?<!\$)\$(?!\$)",
        r"\1",
        text,
    )
    cleaned = re.sub(r"`([^`\n]+)`", r"\1", cleaned)
    cleaned = re.sub(r"\*\*([^*\n]+)\*\*", r"\1", cleaned)
    cleaned = re.sub(
        r"(?<!\*)\*([^\s*](?:[^*\n]*?[^\s*])?)\*(?!\*)",
        r"\1",
        cleaned,
    )
    cleaned = re.sub(r"[ \t]{2,}", " ", cleaned)
    cleaned = re.sub(r"[ \t]+([,.;!?])", r"\1", cleaned)
    return cleaned.strip()


def _gemini_study_chat_text(body: Any) -> str:
    if not isinstance(body, dict):
        raise ValueError("Gemini returned an invalid response")
    candidates = body.get("candidates")
    if not isinstance(candidates, list) or not candidates:
        raise ValueError("Gemini returned no study-chat response")
    candidate = candidates[0]
    content = candidate.get("content") if isinstance(candidate, dict) else None
    parts = content.get("parts") if isinstance(content, dict) else None
    if not isinstance(parts, list):
        raise ValueError("Gemini returned no study-chat text")
    text = " ".join(
        part["text"]
        for part in parts
        if isinstance(part, dict) and isinstance(part.get("text"), str)
    ).strip()
    if not text:
        raise ValueError("Gemini returned no study-chat text")
    return text


def _gemini_study_chat(
    session: Session,
    *,
    child_user_id: int,
    age_group: AgeGroup,
    hint_level: int,
    tutor_mode: str,
    message: str,
    history: list[tuple[str, str]],
    family_names: Iterable[str],
    api_key: str,
) -> str:
    system_instruction = " ".join(
        (
            "You are a private, supportive study tutor for a child.",
            _study_chat_age_instruction(age_group),
            _study_chat_mode_instruction(tutor_mode),
            "Reply concisely in 2–4 short sentences unless the user explicitly "
            "asks for detailed steps. Keep the reply under about 150 words. "
            "Refuse unsafe or inappropriate requests kindly. Do not ask for or "
            "reveal private personal information.",
            "Reply in plain text only. Do NOT use LaTeX ($...$), backticks, or "
            "Markdown bold/italic symbols (** or *).",
        )
    )
    contents = [
        {
            "role": "model" if role == "assistant" else "user",
            "parts": [{"text": text}],
        }
        for role, text in history
    ]
    contents.append({"role": "user", "parts": [{"text": message}]})
    gemini_payload: dict[str, Any] = {
        "systemInstruction": {"parts": [{"text": system_instruction}]},
        "contents": contents,
        "generationConfig": {"maxOutputTokens": 256, "temperature": 0.4},
    }
    metadata = {
        "task": "child_study_chat",
        "age_group": age_group.value,
        "hint_level": hint_level,
        "pii_scrubbed": True,
        "length_bucket": _study_chat_length_bucket(
            len(message) + sum(len(text) for _, text in history)
        ),
        "model": settings.gemini_model,
    }
    _log_gemini_payload(session, metadata, child_user_id=child_user_id)

    try:
        url = (
            "https://generativelanguage.googleapis.com/v1beta/models/"
            f"{settings.gemini_model}:generateContent"
        )
        with httpx.Client(timeout=12.0) as client:
            response = client.post(
                url,
                headers={"x-goog-api-key": api_key},
                json=gemini_payload,
            )
            response.raise_for_status()
            generated = _gemini_study_chat_text(response.json())
        reply = _strip_latex_and_markdown(scrub_pii(generated, names))
        if not reply:
            raise ValueError("Gemini returned no usable study-chat text")
        return " ".join(reply.split()[:150])
    except httpx.HTTPStatusError as error:
        logger.warning(
            "task=%s status_code=%s model=%s",
            "child_study_chat",
            error.response.status_code,
            settings.gemini_model,
        )
        raise
    except (httpx.HTTPError, ValueError) as error:
        logger.warning(
            "task=%s exception=%s model=%s",
            "child_study_chat",
            type(error).__name__,
            settings.gemini_model,
        )
        raise


def study_chat_reply(
    session: Session,
    *,
    child_user_id: int,
    age_group: AgeGroup,
    message: str,
    history: list[tuple[str, str]],
    hint_level: int,
    family_names: Iterable[str] = (),
) -> StudyChatReply:
    """Return one stateless, PII-scrubbed child tutoring response."""
    names = tuple(family_names)
    scrubbed_message = scrub_pii(message, names)
    scrubbed_history = [
        (role, scrub_pii(text, names)) for role, text in history
    ]

    if _study_chat_crisis_detected(scrubbed_message, scrubbed_history):
        return StudyChatReply(
            reply=(
                "I’m really glad you told me. You deserve help right now. "
                "Please talk to a trusted adult, parent, or teacher. In India, "
                "Childline is 1098 and Tele-MANAS is 14416. If you may be in "
                "danger, press the red SOS button now."
            ),
            ai_source="safety_support",
            safety_flagged=True,
            tutor_mode="direct_chat",
            next_hint_level=1,
        )

    greeting = short_greeting_reply(scrubbed_message, child=True)
    if greeting is not None:
        return StudyChatReply(
            reply=greeting,
            ai_source="rule_fallback",
            safety_flagged=False,
            tutor_mode="direct_chat",
            next_hint_level=1,
        )

    tutor_mode, next_hint_level = _study_chat_mode(
        scrubbed_message,
        hint_level,
        scrubbed_history,
    )
    api_key = settings.gemini_api_key.strip()
    if not api_key or not is_ai_engine_enabled(session):
        return StudyChatReply(
            reply=_study_chat_fallback(tutor_mode, scrubbed_message),
            ai_source="rule_fallback",
            safety_flagged=False,
            tutor_mode=tutor_mode,
            next_hint_level=next_hint_level,
        )

    try:
        reply = _gemini_study_chat(
            session,
            child_user_id=child_user_id,
            age_group=age_group,
            hint_level=hint_level,
            tutor_mode=tutor_mode,
            message=scrubbed_message,
            history=scrubbed_history,
            family_names=names,
            api_key=api_key,
        )
        return StudyChatReply(
            reply=reply,
            ai_source="gemini",
            safety_flagged=False,
            tutor_mode=tutor_mode,
            next_hint_level=next_hint_level,
        )
    except (httpx.HTTPError, ValueError):
        return StudyChatReply(
            reply=_study_chat_fallback(tutor_mode, scrubbed_message),
            ai_source="rule_fallback",
            safety_flagged=False,
            tutor_mode=tutor_mode,
            next_hint_level=next_hint_level,
        )


def study_buddy_image_reply(
    session: Session,
    *,
    child_user_id: int,
    age_group: AgeGroup,
    image_bytes: bytes,
    mime_type: str,
    prompt: str | None = None,
    family_names: Iterable[str] = (),
) -> str:
    """Ask Gemini for safe learning and general information about an image."""
    api_key = settings.gemini_api_key.strip()
    if not api_key or not is_ai_engine_enabled(session):
        raise ValueError("AI is disabled")
    names = tuple(family_names)
    child_question = scrub_pii((prompt or "").strip(), names=names)[:500]
    image_base64 = base64.b64encode(image_bytes).decode("ascii")
    _log_gemini_payload(
        session,
        {
            "task": "study_buddy_image",
            "age_group": age_group.value,
            "mime_type": mime_type,
            "image_size_bucket": (
                "0-512kb" if len(image_bytes) <= 512 * 1024 else "512kb-2mb"
            ),
            "image_stored": False,
            "model": settings.gemini_model,
        },
        child_user_id=child_user_id,
    )
    prompt = (
        "You are a kind, age-appropriate learning assistant. Explain visible "
        "learning materials, diagrams, notes, news, or general information in this "
        "image clearly and safely. For schoolwork, guide the student with a useful "
        "first hint instead of giving a complete answer dump or doing graded work. "
        "If text is unclear, ask one short clarifying question. For medical or "
        "health-related images, provide general educational information only, "
        "clearly state that this is not a diagnosis, and recommend consulting a "
        "parent or qualified doctor. Do not identify people or infer personal details. "
        "If the child gives a specific question, answer it in context; if no question "
        "is supplied, briefly describe the image and offer one helpful observation."
    )
    if child_question:
        prompt += f"\nChild's question: {child_question}"
    url = (
        "https://generativelanguage.googleapis.com/v1beta/models/"
        f"{settings.gemini_model}:generateContent"
    )
    try:
        with httpx.Client(timeout=20.0) as client:
            response = client.post(
                url,
                headers={"x-goog-api-key": api_key},
                json={
                    "contents": [
                        {
                            "role": "user",
                            "parts": [
                                {"text": prompt},
                                {
                                    "inline_data": {
                                        "mime_type": mime_type,
                                        "data": image_base64,
                                    }
                                },
                            ],
                        }
                    ],
                    "generationConfig": {
                        "maxOutputTokens": 300,
                        "temperature": 0.3,
                    },
                },
            )
            response.raise_for_status()
            generated = _gemini_study_chat_text(response.json())
        reply = _strip_latex_and_markdown(scrub_pii(generated, family_names))
        if not reply:
            raise ValueError("Gemini returned no usable image-study guidance")
        return " ".join(reply.split()[:180])
    except httpx.HTTPStatusError as error:
        logger.warning(
            "task=%s status_code=%s model=%s",
            "study_buddy_image",
            error.response.status_code,
            settings.gemini_model,
        )
        raise
    except (httpx.HTTPError, ValueError) as error:
        logger.warning(
            "task=%s exception=%s model=%s",
            "study_buddy_image",
            type(error).__name__,
            settings.gemini_model,
        )
        raise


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
                            "Reply in plain text only. Do NOT use LaTeX ($...$), backticks, "
                            "or Markdown bold/italic symbols (** or *). "
                            f"{json.dumps(aggregate, sort_keys=True)}"
                        )
                    }
                ]
            }
        ],
        "generationConfig": {"maxOutputTokens": 256, "temperature": 0.2},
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
    cleaned = _strip_latex_and_markdown(scrub_pii(generated))[:500]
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
                            "Reply in plain text only. Do NOT use LaTeX ($...$), backticks, "
                            "or Markdown bold/italic symbols (** or *). "
                            f"Aggregate: {json.dumps(aggregate, sort_keys=True)}"
                        )
                    }
                ]
            }
        ],
        "generationConfig": {"maxOutputTokens": 256, "temperature": 0.2},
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
    return _strip_latex_and_markdown(scrub_pii(generated))[:500]


def _parent_ai_rule_fallback(
    question: str,
    app_catalog: list[dict[str, Any]],
) -> dict[str, Any]:
    """Create conservative, deterministic proposals from explicit parent intent."""
    normalized = question.casefold()
    proposals: list[dict[str, Any]] = []
    apps = app_catalog[:100]

    if any(term in normalized for term in ("block", "restrict", "stop")) and any(
        term in normalized for term in ("entertainment", "game", "games", "gaming")
    ):
        for app in apps:
            category = str(app.get("category", "")).casefold()
            if any(term in category for term in ("entertainment", "game", "video")):
                proposals.append(
                    {
                        "action": "BLOCK_APP",
                        "package_name": app["package_name"],
                        "app_name": app["app_name"],
                        "label": f"Block {app['app_name']}",
                        "reason": "Matches the requested entertainment restriction.",
                    }
                )

    if any(term in normalized for term in ("keep", "allow", "leave available")):
        for app in apps:
            app_name = str(app.get("app_name", ""))
            if app_name and app_name.casefold() in normalized:
                proposals.append(
                    {
                        "action": "ALLOW_APP",
                        "package_name": app["package_name"],
                        "app_name": app_name,
                        "label": f"Keep {app_name}",
                        "reason": "Matches the app you asked to keep available.",
                    }
                )

    limit_match = re.search(
        r"\b(?:limit|cap)\b.{0,30}?\b(\d{1,4})\s*(?:minutes?|mins?)\b"
        r"|\b(\d{1,4})\s*(?:minutes?|mins?)\s*(?:per|a)\s*day\b",
        normalized,
    )
    if limit_match:
        minutes = int(limit_match.group(1) or limit_match.group(2))
        mentioned = [
            app
            for app in apps
            if str(app.get("app_name", "")).casefold() in normalized
        ]
        for app in mentioned:
            proposals.append(
                {
                    "action": "SET_DAILY_LIMIT",
                    "package_name": app["package_name"],
                    "app_name": app["app_name"],
                    "time_limit_mins": minutes,
                    "label": f"Limit {app['app_name']} · {minutes} min/day",
                    "reason": "Matches the daily limit in your request.",
                }
            )

    if "bedtime" in normalized:
        proposals.append(
            {
                "action": "ADD_SCHEDULE",
                "name": "Bedtime schedule",
                "schedule_type": "BEDTIME",
                "start_time": "21:00",
                "end_time": "07:00",
                "days_of_week": [0, 1, 2, 3, 4, 5, 6],
                "label": "Bedtime schedule · 9:00 PM–7:00 AM",
                "reason": "Suggested default hours; review before applying.",
            }
        )

    return {
        "answer": (
            "I prepared a deterministic draft from the apps and details you "
            "mentioned. Review each item; nothing changes until you approve it."
            if proposals
            else "I can help plan app limits, blocks, and schedules. Tell me which "
            "apps or routine you want to change; nothing changes without your approval."
        ),
        "proposed_rules": proposals[:12],
    }


def _parent_ai_rule_proposals(
    session: Session,
    *,
    question: str,
    app_catalog: list[dict[str, Any]],
    context_summary: dict[str, Any],
    child_user_id: int,
) -> dict[str, Any] | None:
    """Ask Gemini for a structured draft; never applies the proposed rules."""
    metadata = {
        "task": "parent_ai_rule_proposals",
        "pii_scrubbed": True,
        "app_count": len(app_catalog),
        "model": settings.gemini_model,
    }
    _log_gemini_payload(session, metadata, child_user_id=child_user_id)
    prompt = (
        "You are GuardianAI's calm, privacy-respecting parenting coach. Reply as "
        "JSON with exactly answer and proposed_rules keys. Honor the parent's "
        "explicit conversational intent. Suggest only changes justified by that "
        "request; never assume approval or say changes have been applied. Use only "
        "the listed package names for BLOCK_APP, ALLOW_APP, and SET_DAILY_LIMIT. "
        "Allowed action names are BLOCK_APP, ALLOW_APP, SET_DAILY_LIMIT, and "
        "ADD_SCHEDULE. Use ADD_SCHEDULE only when a schedule is requested; fields are name, "
        "schedule_type (BEDTIME|SCHOOL|CUSTOM), start_time, end_time, and "
        "days_of_week (0=Monday through 6=Sunday). Action-specific fields also "
        "include app_name, time_limit_mins, label, and a short reason. Do not "
        "invent packages or include raw messages/chats. Example structure: "
        '{"answer":"Draft for your review.","proposed_rules":['
        '{"action":"BLOCK_APP","package_name":"com.example.video",'
        '"app_name":"Video","label":"Block Video","reason":"Requested focus"}]}. '
        f"Parent request: {question}\n"
        f"Consent-bounded wellbeing and app summary: "
        f"{json.dumps(context_summary, sort_keys=True)}\n"
        f"Installed app catalog and current rule state: "
        f"{json.dumps(app_catalog, sort_keys=True)}"
    )
    url = (
        "https://generativelanguage.googleapis.com/v1beta/models/"
        f"{settings.gemini_model}:generateContent"
    )
    try:
        with httpx.Client(timeout=15.0) as client:
            response = client.post(
                url,
                headers={"x-goog-api-key": settings.gemini_api_key},
                json={
                    "contents": [{"parts": [{"text": prompt}]}],
                    "generationConfig": {
                        "maxOutputTokens": 700,
                        "temperature": 0.2,
                        "responseMimeType": "application/json",
                    },
                },
            )
            response.raise_for_status()
            parts = response.json().get("candidates", [{}])[0].get(
                "content", {}
            ).get("parts", [])
        generated = " ".join(
            str(part.get("text", "")) for part in parts
        ).strip()
        if generated.startswith("```"):
            generated = re.sub(r"^```(?:json)?\s*", "", generated, flags=re.I)
            generated = re.sub(r"\s*```$", "", generated)
        parsed = json.loads(generated)
        if not isinstance(parsed, dict) or not isinstance(
            parsed.get("proposed_rules", []), list
        ):
            return None
        answer = str(parsed.get("answer", "")).strip()
        if not answer:
            return None
        return {
            "answer": answer[:1_000],
            "proposed_rules": parsed.get("proposed_rules", [])[:20],
        }
    except (
        httpx.HTTPError,
        ValueError,
        KeyError,
        IndexError,
        TypeError,
        json.JSONDecodeError,
    ):
        return None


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
    "meet me alone",
    "meet alone after school",
    "meet in secret",
    "keep this secret",
    "secret photo",
    "alone at home",
    "come over alone",
    "come over when you are alone",
    "send a secret photo",
    "send a private photo",
    "send an explicit photo",
    "send me a pic",
    "send nudes",
    "naked picture",
    "explicit photo",
    "i will hurt you",
    "hurt yourself",
    "i hate you",
    "everyone hates you",
    "you are dumb",
    "you are so dumb",
    "why are you so dumb",
    "you are weird",
    "everyone thinks you are weird",
    "send me your address",
    "what is your home address",
    "you will regret this",
    "you are going to regret this",
    "wait outside alone",
    "don't tell your parents",
    "dont tell your parents",
    "dont tell anyone",
    "nobody will believe you",
    "watch out or i'll",
    "watch your back",
    "show me a private picture",
    "no one has to know",
    "prove you trust me",
    "delete this chat",
    "delete this message",
    "skip school",
    "worthless",
    "alone with",
    "must be nice",
    "nobody asked",
    "no one wants you",
    "nobody wants you",
    "we don't need you",
    "we dont need you",
    "everyone hates you",
    "made fun of you",
    "you are a loser",
    "you're a loser",
    "you are ugly",
    "you're ugly",
    "why are you even here",
    "no one invited you",
    "yeah right",
    "thanks for nothing",
    "wow, genius",
    "nobody likes you",
    "you are worthless",
)


def notification_layer2_is_eligible(scrubbed_preview: str) -> bool:
    normalized = scrubbed_preview.casefold()
    return (
        len(scrubbed_preview) >= 8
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
                            "as JSON only. Real threats involving kidnapping, abduction, "
                            "violence, weapons, murder, stalking, intimidation, extortion, "
                            "blackmail, sexual pressure, grooming, or self-harm MUST be HIGH, "
                            "never LOW. Normal chats, emojis, news broadcasts, college notices, "
                            "timestamps, and unread counters MUST be SAFE. Friendly joking "
                            "and playful teasing are not automatically harmful. Distinguish "
                            "targeted bullying, exclusion, passive-aggressive harassment, "
                            "coercion, or grooming from ordinary conversation, and distinguish "
                            "quoted text from a direct threat using the available context. "
                            "Return exactly "
                            '{"risk_level":"SAFE|LOW|MEDIUM|HIGH",'
                            '"risk_label":"short label"}. '
                            f"Preview: {scrubbed_preview}"
                        )
                    }
                ]
            }
        ],
        "generationConfig": {"maxOutputTokens": 160, "temperature": 0.1},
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


_GEMINI_HIGH_SEVERITY_CATEGORY_CUES = (
    "threat",
    "violence",
    "kidnap",
    "abduct",
    "danger",
    "blackmail",
    "extort",
    "self_harm",
    "self-harm",
    "sexual",
    "grooming",
)


def _apply_gemini_severity_floor(
    severity: NotificationSeverity,
    category: str,
) -> NotificationSeverity:
    normalized_category = category.casefold()
    if severity == NotificationSeverity.LOW and any(
        cue in normalized_category for cue in _GEMINI_HIGH_SEVERITY_CATEGORY_CUES
    ):
        return NotificationSeverity.HIGH
    return severity


def screen_and_store_notification(
    session: Session,
    child: User,
    source_app: str,
    raw_text: str,
    family_names: Iterable[str] = (),
    allow_gemini: bool = True,
    ml_tier: str | None = None,
) -> tuple[FlaggedNotificationAlert | None, str, bool]:
    """Screen an already-consented preview; persist only the scrubbed excerpt."""
    names = tuple(family_names)
    on_device_tier = ml_tier.casefold() if ml_tier else None
    excerpt = scrub_pii(raw_text, names)[:500]
    if is_notification_ui_chrome(excerpt):
        return None, "ui_chrome", False

    flagged, severity, category, confidence, excerpt = screen_notification_preview(
        source_app, raw_text, names
    )
    screening_layer = "keyword_rules"
    high_tier_needs_verification = on_device_tier == "high" and not (
        flagged
        and severity in {NotificationSeverity.MEDIUM, NotificationSeverity.HIGH}
    )
    if high_tier_needs_verification:
        layer2 = None
        if (
            child.id is not None
            and allow_gemini
            and is_ai_engine_enabled(session)
            and settings.gemini_api_key.strip()
        ):
            layer2 = _gemini_notification_layer2(
                session,
                child_user_id=child.id,
                scrubbed_preview=excerpt,
            )
        if layer2 is not None:
            severity, category, confidence = layer2
            if severity == NotificationSeverity.LOW and category == "safe":
                return None, "gemini_layer2", False
            severity = _apply_gemini_severity_floor(severity, category)
            flagged = True
            screening_layer = "gemini_layer2"
        elif not flagged:
            return None, "on_device_ml_unverified", False
    ambiguous_keyword = (
        flagged
        and severity == NotificationSeverity.LOW
        and category == "cyberbullying"
    )
    if (
        on_device_tier != "high"
        and (not flagged or ambiguous_keyword)
        and child.id is not None
        and allow_gemini
    ):
        if (
            is_ai_engine_enabled(session)
            and settings.gemini_api_key.strip()
            and (
                on_device_tier == "gray"
                or notification_layer2_is_eligible(excerpt)
            )
        ):
            layer2 = _gemini_notification_layer2(
                session,
                child_user_id=child.id,
                scrubbed_preview=excerpt,
            )
            if layer2 is not None:
                severity, category, confidence = layer2
                if severity == NotificationSeverity.LOW and category == "safe":
                    return None, "gemini_layer2", False
                severity = _apply_gemini_severity_floor(severity, category)
                flagged = True
                screening_layer = "gemini_layer2"
    if not flagged or severity is None or category is None or child.id is None:
        return None, screening_layer, False
    cleaned_source = scrub_pii(source_app, names)[:120] or "Unknown app"
    with _notification_dedupe_lock:
        existing = _find_recent_notification_alert(
            session,
            child.id,
            cleaned_source,
            category,
            excerpt,
        )
        if existing is not None:
            severity_rank = {
                NotificationSeverity.LOW: 1,
                NotificationSeverity.MEDIUM: 2,
                NotificationSeverity.HIGH: 3,
            }
            upgraded_from_low = (
                existing.severity == NotificationSeverity.LOW
                and severity in {
                    NotificationSeverity.MEDIUM,
                    NotificationSeverity.HIGH,
                }
            )
            if severity_rank[severity] > severity_rank[existing.severity]:
                existing.severity = severity
                existing.category = category
                existing.confidence = max(existing.confidence, confidence)
                if len(_normalize_notification_excerpt(excerpt)) > len(
                    _normalize_notification_excerpt(existing.scrubbed_excerpt)
                ):
                    existing.scrubbed_excerpt = excerpt
                session.add(existing)
                session.commit()
                session.refresh(existing)
            return existing, "duplicate", upgraded_from_low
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
    return alert, screening_layer, True


def _find_recent_notification_alert(
    session: Session,
    child_user_id: int,
    source_app: str,
    category: str,
    excerpt: str,
) -> FlaggedNotificationAlert | None:
    normalized_excerpt = _normalize_notification_excerpt(excerpt)
    if not normalized_excerpt:
        return None
    cutoff = utcnow() - _NOTIFICATION_DEDUPE_WINDOW
    recent = session.exec(
        select(FlaggedNotificationAlert)
        .where(
            FlaggedNotificationAlert.child_user_id == child_user_id,
            FlaggedNotificationAlert.created_at >= cutoff,
        )
        .order_by(FlaggedNotificationAlert.created_at.desc())
    ).all()
    return next(
        (
            alert
            for alert in recent
            if _canonical_notification_source_app(alert.source_app)
            == _canonical_notification_source_app(source_app)
            and _notification_categories_compatible(alert.category, category)
            and _notification_excerpts_duplicate(
                _normalize_notification_excerpt(alert.scrubbed_excerpt),
                normalized_excerpt,
            )
        ),
        None,
    )


_NOTIFICATION_SOURCE_ALIASES = {
    "com.whatsapp": "whatsapp",
    "com.whatsapp.w4b": "whatsapp",
    "whatsapp": "whatsapp",
    "whatsapp messenger": "whatsapp",
    "com.instagram.android": "instagram",
    "instagram": "instagram",
    "org.telegram.messenger": "telegram",
    "telegram": "telegram",
    "com.snapchat.android": "snapchat",
    "snapchat": "snapchat",
}


def _canonical_notification_source_app(source_app: str) -> str:
    normalized = " ".join(source_app.casefold().split())
    return _NOTIFICATION_SOURCE_ALIASES.get(normalized, normalized)


def _normalize_notification_excerpt(excerpt: str) -> str:
    normalized = " ".join(excerpt.casefold().split())
    normalized = re.sub(r"^[^:\n]{1,60}:\s+", "", normalized, count=1)
    return " ".join(normalized.split())


def _notification_excerpts_duplicate(first: str, second: str) -> bool:
    if first == second:
        return bool(first)
    return min(len(first), len(second)) >= 8 and (
        first in second or second in first
    )


def _notification_category_family(category: str) -> str:
    normalized = re.sub(r"[\s-]+", "_", category.casefold())
    if any(
        cue in normalized
        for cue in (
            "threat",
            "violence",
            "kidnap",
            "abduct",
            "danger",
            "murder",
            "stalk",
            "intimidat",
            "weapon",
        )
    ):
        return "violence_threat"
    if any(
        cue in normalized
        for cue in (
            "self_harm",
            "selfharm",
            "suicid",
        )
    ):
        return "self_harm"
    if any(
        cue in normalized
        for cue in (
            "groom",
            "sexual",
            "blackmail",
            "extort",
            "explicit",
        )
    ):
        return "grooming_pressure"
    if any(cue in normalized for cue in ("harass", "bully", "bullying")):
        return "harassment"
    return normalized


def _notification_categories_compatible(first: str, second: str) -> bool:
    return _notification_category_family(first) == _notification_category_family(second)
