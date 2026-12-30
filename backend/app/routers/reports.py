"""Milestone 10: Consent-aware weekly wellbeing report (PDF & CSV)."""

import csv
import io
import json
from datetime import datetime, timedelta, timezone
from typing import Literal

import httpx
from fastapi import APIRouter, Depends, HTTPException, Query
from fastapi.responses import Response
from reportlab.lib import colors
from reportlab.lib.pagesizes import letter
from reportlab.lib.styles import getSampleStyleSheet
from reportlab.platypus import Paragraph, SimpleDocTemplate, Spacer, Table, TableStyle
from sqlmodel import Session, select

from app.core.config import settings
from app.core.security import require_roles
from app.db.models import (
    Alert,
    AuditResult,
    ConsentPermission,
    ConsentStatus,
    Device,
    FlaggedNotificationAlert,
    PermissionType,
    UsageLog,
    User,
    UserRole,
    utcnow,
)
from app.db.session import get_session
from app.services.ai_engine import (
    _gemini_study_chat_text,
    _log_gemini_payload,
    habit_breakdown,
    is_ai_engine_enabled,
)
from app.services.audit_service import record_audit_event

router = APIRouter(prefix="/reports", tags=["reports"])

_CSV_FORMULA_PREFIXES = ("=", "+", "-", "@", "\t", "\r")


def _csv_safe(value: object) -> str:
    text = str(value)
    if text and text[0] in _CSV_FORMULA_PREFIXES:
        return "'" + text
    return text


def _top_app_totals(rows: list[tuple[str, int]]) -> list[tuple[str, int]]:
    totals: dict[str, int] = {}
    for app_name, duration_mins in rows:
        if duration_mins > 0:
            totals[app_name] = totals.get(app_name, 0) + duration_mins
    return sorted(totals.items(), key=lambda item: (-item[1], item[0].casefold()))[:3]


def _has_consent(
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


def _build_executive_summary(
    session: Session,
    child_user_id: int,
    anon_metrics: dict[str, object],
) -> tuple[str, str]:
    usage_ok = bool(anon_metrics.get("usage_consent_granted"))
    if usage_ok:
        study = int(anon_metrics.get("study_mins", 0))  # type: ignore[arg-type]
        ent = int(anon_metrics.get("entertainment_mins", 0))  # type: ignore[arg-type]
        other = int(anon_metrics.get("other_mins", 0))  # type: ignore[arg-type]
        focus = int(anon_metrics.get("focus_score", 0))  # type: ignore[arg-type]
        total = study + ent + other
        fallback = (
            f"Over the last 7 days, shared screen time totaled {total} min "
            f"({study} min study, {ent} min entertainment, {other} min other) "
            f"with a focus score of {focus}/100. Keep reinforcing predictable "
            "study blocks and healthy evening wind-down routines."
        )
    else:
        fallback = (
            "Usage summary sharing is paused by the child, so screen-time totals "
            "are omitted from this report. Focus on collaborative family screen-time "
            "check-ins and agreed offline routines."
        )

    if not (is_ai_engine_enabled(session) and settings.gemini_api_key.strip()):
        return fallback, "fallback"

    _log_gemini_payload(
        session,
        {
            "task": "weekly_report_summary",
            "pii_scrubbed": True,
            "model": settings.gemini_model,
        },
        child_user_id=child_user_id,
    )
    prompt = (
        "Write a concise, supportive 2-3 sentence executive summary for a parent's "
        "weekly digital wellbeing report using ONLY these anonymized aggregate counts. "
        "Never invent names, emails, or personal details.\n"
        f"Metrics: {json.dumps(anon_metrics)}"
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
                    "contents": [{"parts": [{"text": prompt}]}],
                    "generationConfig": {"maxOutputTokens": 200, "temperature": 0.3},
                },
            )
            response.raise_for_status()
            text = _gemini_study_chat_text(response.json()).strip()
            if text:
                return text, "gemini"
    except Exception:
        pass
    return fallback, "fallback"


def _render_csv(rows: list[tuple[str, str, str]], ai_summary: str) -> bytes:
    buf = io.StringIO()
    writer = csv.writer(buf)
    writer.writerow(["Section", "Metric", "Value"])
    for section, metric, value in rows:
        writer.writerow([_csv_safe(section), _csv_safe(metric), _csv_safe(value)])
    writer.writerow(["Summary", "AI Executive Summary", _csv_safe(ai_summary)])
    return buf.getvalue().encode("utf-8")


def _render_pdf(
    period_label: str,
    rows: list[tuple[str, str, str]],
    ai_summary: str,
    summary_source: str,
) -> bytes:
    buf = io.BytesIO()
    doc = SimpleDocTemplate(buf, pagesize=letter, title="GuardianAI Weekly Wellbeing Report")
    styles = getSampleStyleSheet()
    elements = [
        Paragraph("GuardianAI Weekly Wellbeing Report", styles["Title"]),
        Paragraph(f"Period: {period_label}", styles["Normal"]),
        Spacer(1, 14),
        Paragraph("Summary Metrics", styles["Heading2"]),
    ]

    table_data = [["Section", "Metric", "Value"]]
    for section, metric, value in rows:
        table_data.append([section, metric, value])

    table = Table(table_data, colWidths=[140, 210, 170])
    table.setStyle(
        TableStyle(
            [
                ("BACKGROUND", (0, 0), (-1, 0), colors.HexColor("#1E3A8A")),
                ("TEXTCOLOR", (0, 0), (-1, 0), colors.white),
                ("FONTNAME", (0, 0), (-1, 0), "Helvetica-Bold"),
                ("GRID", (0, 0), (-1, -1), 0.5, colors.HexColor("#CBD5E1")),
                ("ROWBACKGROUNDS", (0, 1), (-1, -1), [colors.white, colors.HexColor("#F8FAFC")]),
                ("PADDING", (0, 0), (-1, -1), 7),
            ]
        )
    )
    elements.append(table)
    elements.append(Spacer(1, 16))
    elements.append(
        Paragraph(
            f"AI Executive Summary ({'AI Assistant' if summary_source == 'gemini' else 'Built-in summary'})",
            styles["Heading2"],
        )
    )
    elements.append(Paragraph(ai_summary, styles["BodyText"]))
    doc.build(elements)
    return buf.getvalue()


@router.get("/children/{child_user_id}/weekly")
def get_weekly_report(
    child_user_id: int,
    format: Literal["pdf", "csv"] = Query(default="pdf"),
    tz_offset_mins: int = Query(default=0, ge=-840, le=840),
    current_user: User = Depends(require_roles(UserRole.PARENT)),
    session: Session = Depends(get_session),
) -> Response:
    if current_user.id is None or current_user.family_id is None:
        raise HTTPException(status_code=404, detail="Family not found")

    child = session.get(User, child_user_id)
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
            action="WEEKLY_REPORT_EXPORT",
            resource="reports",
            result=AuditResult.DENIED,
        )
        raise HTTPException(status_code=404, detail="Child not found")

    usage_ok = _has_consent(session, child.id, PermissionType.usage_summary)
    searches_ok = _has_consent(session, child.id, PermissionType.flagged_searches)
    notif_ok = _has_consent(session, child.id, PermissionType.notification_content)

    now_local = utcnow() + timedelta(minutes=tz_offset_mins)
    end_date = now_local.date()
    start_date = end_date - timedelta(days=6)
    period_label = f"{start_date.isoformat()} to {end_date.isoformat()}"
    window_start = utcnow() - timedelta(days=7)

    rows: list[tuple[str, str, str]] = []
    anon_metrics: dict[str, object] = {
        "period_days": 7,
        "usage_consent_granted": usage_ok,
        "flagged_searches_consent_granted": searches_ok,
        "flagged_notifications_consent_granted": notif_ok,
    }

    if usage_ok:
        device_ids = [
            d
            for d in session.exec(
                select(Device.id).where(Device.child_user_id == child.id)
            ).all()
            if d is not None
        ]
        usage_rows = (
            session.exec(
                select(
                    UsageLog.category,
                    UsageLog.duration_mins,
                    UsageLog.app_name,
                ).where(
                    UsageLog.device_id.in_(device_ids),  # type: ignore[attr-defined]
                    UsageLog.recorded_at >= window_start,
                )
            ).all()
            if device_ids
            else []
        )
        study, ent, other, focus_score = habit_breakdown(
            [(category, duration) for category, duration, _ in usage_rows]
        )
        total = study + ent + other
        rows.extend(
            [
                ("Usage", "Total screen time (7d)", f"{total} min"),
                ("Usage", "Study time", f"{study} min"),
                ("Usage", "Entertainment time", f"{ent} min"),
                ("Usage", "Other time", f"{other} min"),
                ("Usage", "Focus score", f"{focus_score}/100"),
            ]
        )
        top_apps = _top_app_totals(
            [(app_name, duration) for _, duration, app_name in usage_rows]
        )
        rows.extend(
            ("Top apps", app_name, f"{duration} min")
            for app_name, duration in top_apps
        )
        anon_metrics.update(
            {
                "study_mins": study,
                "entertainment_mins": ent,
                "other_mins": other,
                "focus_score": focus_score,
            }
        )
    else:
        rows.append(("Usage", "Screen time summary", "Paused by child"))

    if searches_ok:
        search_count = len(
            session.exec(
                select(Alert.id).where(
                    Alert.child_user_id == child.id,
                    Alert.alert_type == "FLAGGED_SEARCH",
                    Alert.created_at >= window_start,
                )
            ).all()
        )
        rows.append(("Safety", "Flagged search alerts (7d)", str(search_count)))
        anon_metrics["flagged_search_alerts_7d"] = search_count
    else:
        rows.append(("Safety", "Flagged searches", "Paused by child"))

    if notif_ok:
        notif_count = len(
            session.exec(
                select(FlaggedNotificationAlert.id).where(
                    FlaggedNotificationAlert.child_user_id == child.id,
                    FlaggedNotificationAlert.created_at >= window_start,
                )
            ).all()
        )
        rows.append(("Safety", "Flagged notifications (7d)", str(notif_count)))
        anon_metrics["flagged_notifications_7d"] = notif_count
    else:
        rows.append(("Safety", "Flagged notifications", "Paused by child"))

    ai_summary, summary_source = _build_executive_summary(session, child.id, anon_metrics)

    record_audit_event(
        session,
        family_id=current_user.family_id,
        actor_user_id=current_user.id,
        child_user_id=child.id,
        action=f"WEEKLY_REPORT_{format.upper()}",
        resource="reports",
        result=AuditResult.ALLOWED,
    )

    if format == "csv":
        body = _render_csv(rows, ai_summary)
        return Response(
            content=body,
            media_type="text/csv; charset=utf-8",
            headers={
                "Content-Disposition": 'attachment; filename="guardianai-weekly-report.csv"'
            },
        )

    body = _render_pdf(period_label, rows, ai_summary, summary_source)
    return Response(
        content=body,
        media_type="application/pdf",
        headers={
            "Content-Disposition": 'attachment; filename="guardianai-weekly-report.pdf"'
        },
    )
