"""Personal-baseline digital wellbeing metrics."""

from collections import defaultdict
from datetime import date, datetime, timedelta, timezone

from sqlmodel import Session, select

from app.db.models import AIInsight, Device, DeviceDailyStat, UsageLog, User, utcnow
from app.services.ai_engine import habit_breakdown, habit_summary_date


def _late_night_minutes(rows: list[UsageLog], tz_offset_mins: int) -> int:
    total = 0
    for row in rows:
        recorded_at = row.recorded_at
        if recorded_at.tzinfo is None:
            recorded_at = recorded_at.replace(tzinfo=timezone.utc)
        local_time = recorded_at.astimezone(timezone.utc) + timedelta(
            minutes=tz_offset_mins
        )
        if local_time.hour >= 22 or local_time.hour < 6:
            total += max(0, row.duration_mins)
    return total


def _rounded_average(total: int, days: int) -> int:
    return round(total / days) if days else 0


def _isolation_forest_feature_vector(
    session: Session,
    child: User,
    rows_by_date: dict[date, list[UsageLog]],
    target_date: date,
    tz_offset_mins: int,
    history_start: date,
) -> tuple[list[list[int]], list[date], list[int]]:
    """Build a 30-day historical feature matrix and today's vector."""
    unlock_by_date: dict[date, int] = {}
    if child.id is not None:
        devices = list(
            session.exec(
                select(Device.id).where(Device.child_user_id == child.id)
            ).all()
        )
        if devices:
            stats = list(
                session.exec(
                    select(DeviceDailyStat)
                    .where(
                        DeviceDailyStat.device_id.in_(devices),
                        DeviceDailyStat.stat_date >= history_start,
                        DeviceDailyStat.stat_date <= target_date,
                    )
                ).all()
            )
            for stat in stats:
                unlock_by_date[stat.stat_date] = (
                    unlock_by_date.get(stat.stat_date, 0)
                    + max(0, stat.unlock_count or 0)
                )

    feature_dates = sorted(
        {
            day
            for day in (*rows_by_date.keys(), *unlock_by_date.keys(), target_date)
            if history_start <= day <= target_date
        }
    )
    training_matrix: list[list[int]] = []
    training_dates: list[date] = []
    today_vector: list[int] = []
    for day in feature_dates:
        day_rows = rows_by_date.get(day, [])
        study, entertainment, other, _ = habit_breakdown(
            (row.category, row.duration_mins) for row in day_rows
        )
        total = study + entertainment + other
        late_night = _late_night_minutes(day_rows, tz_offset_mins)
        vector = [
            total,
            entertainment,
            study,
            late_night,
            unlock_by_date.get(day, 0),
        ]
        if day < target_date:
            training_matrix.append(vector)
            training_dates.append(day)
        elif day == target_date:
            today_vector = vector
    return training_matrix, training_dates, today_vector


def calculate_digital_biomarkers(
    session: Session,
    child: User,
    *,
    tz_offset_mins: int = 0,
    now: datetime | None = None,
) -> dict[str, object]:
    """Calculate today's metrics against the preceding 14 available days."""
    if child.id is None:
        raise ValueError("Child must be persisted before biomarkers are calculated")

    summary_date = habit_summary_date(tz_offset_mins, now)
    baseline_start = summary_date - timedelta(days=14)
    usage_rows = list(
        session.exec(
            select(UsageLog)
            .join(Device, Device.id == UsageLog.device_id)
            .where(
                Device.child_user_id == child.id,
                UsageLog.usage_date >= baseline_start,
                UsageLog.usage_date <= summary_date,
            )
            .order_by(UsageLog.usage_date, UsageLog.recorded_at)
        ).all()
    )
    rows_by_date: dict[date, list[UsageLog]] = defaultdict(list)
    for row in usage_rows:
        rows_by_date[row.usage_date].append(row)

    target_rows = rows_by_date.get(summary_date, [])
    study_mins, entertainment_mins, other_mins, _ = habit_breakdown(
        (row.category, row.duration_mins) for row in target_rows
    )
    target_total = study_mins + entertainment_mins + other_mins

    baseline_dates = [
        day
        for day in rows_by_date
        if baseline_start <= day < summary_date
    ]
    baseline_totals = [
        habit_breakdown(
            (row.category, row.duration_mins) for row in rows_by_date[day]
        )[:3]
        for day in baseline_dates
    ]
    baseline_days_available = len(baseline_dates)
    baseline_study = _rounded_average(
        sum(day[0] for day in baseline_totals), baseline_days_available
    )
    baseline_entertainment = _rounded_average(
        sum(day[1] for day in baseline_totals), baseline_days_available
    )
    baseline_other = _rounded_average(
        sum(day[2] for day in baseline_totals), baseline_days_available
    )
    baseline_avg = _rounded_average(
        sum(sum(day) for day in baseline_totals), baseline_days_available
    )

    target_late_minutes = _late_night_minutes(target_rows, tz_offset_mins)
    late_night_ratio = (
        round(target_late_minutes / target_total, 3) if target_total else None
    )
    baseline_late_ratios: list[float] = []
    for day in baseline_dates:
        day_rows = rows_by_date[day]
        day_total = sum(max(0, row.duration_mins) for row in day_rows)
        if day_total:
            baseline_late_ratios.append(
                _late_night_minutes(day_rows, tz_offset_mins) / day_total
            )
    baseline_late_ratio = (
        sum(baseline_late_ratios) / len(baseline_late_ratios)
        if baseline_late_ratios
        else None
    )

    entertainment_spike_ratio = (
        round(entertainment_mins / baseline_entertainment, 2)
        if baseline_entertainment
        else (1.0 if entertainment_mins == 0 and baseline_days_available else None)
    )

    risk_breakdown: list[dict[str, object]] = []
    anomaly_detected = False

    def add_factor(factor: str, contribution: int, explanation: str) -> None:
        nonlocal anomaly_detected
        risk_breakdown.append(
            {
                "factor": factor,
                "contribution": contribution,
                "explanation": explanation,
            }
        )
        anomaly_detected = True

    if baseline_days_available and baseline_avg:
        total_ratio = target_total / baseline_avg
        if (
            target_total >= max(90, baseline_avg * 1.5)
            and target_total - baseline_avg >= 45
        ):
            add_factor(
                "above_personal_baseline",
                min(35, max(10, round((total_ratio - 1) * 25))),
                "Today's total app time is notably above the child's own 14-day average.",
            )
    elif target_total >= 240:
        add_factor(
            "high_daily_total",
            min(25, round(target_total / 12)),
            "Today's tracked total is high; there is not enough personal history for a baseline comparison.",
        )

    if baseline_entertainment and entertainment_spike_ratio is not None:
        if entertainment_mins >= max(45, baseline_entertainment * 1.5):
            add_factor(
                "entertainment_spike",
                min(30, max(10, round((entertainment_spike_ratio - 1) * 20))),
                "Entertainment time is above the child's own recent daily pattern.",
            )
    elif entertainment_mins >= 90:
        add_factor(
            "entertainment_daily_total",
            min(25, round(entertainment_mins / 8)),
            "Entertainment time is elevated today; there is not enough personal history to call it a spike.",
        )

    if late_night_ratio is not None and target_total:
        late_is_elevated = late_night_ratio >= 0.25 or (
            baseline_late_ratio is not None
            and late_night_ratio >= baseline_late_ratio + 0.15
        )
        if late_is_elevated:
            add_factor(
                "late_night_usage",
                min(25, max(8, round(late_night_ratio * 35))),
                "A notable share of today's recorded usage timestamps falls between 10 PM and 6 AM.",
            )
    elif target_total and entertainment_mins / target_total >= 0.65 and entertainment_mins >= 60:
        add_factor(
            "daily_category_spike",
            12,
            "Time-of-day data is unavailable, so this signal uses today's entertainment share only.",
        )

    detection_method = "statistical_baseline"
    anomaly_score: float | None = None
    training_days_used = 0
    try:
        training_matrix, training_dates, today_vector = (
            _isolation_forest_feature_vector(
                session,
                child,
                rows_by_date,
                summary_date,
                tz_offset_mins,
                baseline_start - timedelta(days=16),
            )
        )
        training_days_used = len(training_matrix)
        if len(training_matrix) >= 10 and today_vector:
            column_ranges = [
                max(row[column] for row in training_matrix)
                - min(row[column] for row in training_matrix)
                for column in range(5)
            ]
            if max(column_ranges) > 1:
                try:
                    from sklearn.ensemble import IsolationForest

                    model = IsolationForest(
                        contamination=0.15,
                        random_state=42,
                    )
                    model.fit(training_matrix)
                    ml_prediction = int(model.predict([today_vector])[0])
                    anomaly_score = round(
                        float(model.decision_function([today_vector])[0]),
                        3,
                    )
                    detection_method = "isolation_forest"
                    if ml_prediction == -1:
                        add_factor(
                            "isolation_forest",
                            18,
                            "IsolationForest detected an unusual multi-metric day "
                            "across app time, entertainment, study, late-night use, "
                            "and unlock count.",
                        )
                except (ImportError, TypeError, ValueError, OverflowError):
                    detection_method = "statistical_baseline"
                    anomaly_score = None
    except (AttributeError, TypeError, ValueError):
        detection_method = "statistical_baseline"
        anomaly_score = None
        training_days_used = 0

    risk_score = min(
        100,
        sum(int(factor["contribution"]) for factor in risk_breakdown),
    )
    total_load = (
        min(35, round(max(0, target_total / baseline_avg - 1) * 35))
        if baseline_avg
        else min(35, round(target_total / 360 * 35))
    )
    entertainment_load = (
        min(35, round(max(0, entertainment_spike_ratio - 1) * 20))
        if entertainment_spike_ratio is not None
        else min(20, round(entertainment_mins / 180 * 20))
    )
    late_load = (
        round(late_night_ratio * 30) if late_night_ratio is not None else 0
    )
    digital_fatigue_index = min(100, total_load + entertainment_load + late_load)

    if baseline_days_available:
        predicted_next_day_mins = round(target_total * 0.65 + baseline_avg * 0.35)
    else:
        predicted_next_day_mins = target_total

    if not usage_rows or not target_rows:
        anomaly_explanation = (
            "No usage events were recorded for the target day; there is no anomaly to assess."
        )
    elif not baseline_days_available:
        anomaly_explanation = (
            "There is not enough prior usage history for a reliable personal comparison; "
            "any signal is based on today's category totals only."
        )
    elif anomaly_detected:
        anomaly_explanation = (
            "Today's pattern differs from the child's own recent usage"
            + (
                " and the optional multi-metric model flagged it"
                if detection_method == "isolation_forest"
                and any(factor["factor"] == "isolation_forest" for factor in risk_breakdown)
                else ""
            )
            + ". This is a gentle prompt for a supportive conversation, not a diagnosis."
        )
    else:
        anomaly_explanation = (
            "No notable change from the child's own recent usage pattern was detected."
        )

    if target_total:
        summary_text = (
            f"Today's tracked app time: {study_mins} study minutes, "
            f"{entertainment_mins} entertainment minutes, and {other_mins} other minutes."
        )
    else:
        summary_text = "No usage events were recorded for the target day."
    if not baseline_days_available:
        recommendation = "Build a few more days of history before drawing conclusions."
    elif late_night_ratio is not None and late_night_ratio >= 0.25:
        recommendation = "Consider discussing a calm wind-down routine together."
    elif anomaly_detected:
        recommendation = "Consider a supportive check-in and agree on a screen break together."
    else:
        recommendation = "Use the child's own routine as a guide; no notable change was detected."

    generated_at = utcnow()
    insight = session.exec(
        select(AIInsight)
        .where(AIInsight.child_user_id == child.id)
        .order_by(AIInsight.generated_at.desc(), AIInsight.id.desc())
        .limit(1)
    ).first()
    if insight is None:
        insight = AIInsight(
            child_user_id=child.id,
            risk_score=risk_score,
            predicted_next_day_mins=predicted_next_day_mins,
            summary_text=summary_text,
            recommendation=recommendation,
            generated_at=generated_at,
        )
    else:
        insight.risk_score = risk_score
        insight.predicted_next_day_mins = predicted_next_day_mins
        insight.summary_text = summary_text
        insight.recommendation = recommendation
        insight.generated_at = generated_at
    session.add(insight)
    session.commit()

    return {
        "summary_date": summary_date,
        "study_mins": study_mins,
        "entertainment_mins": entertainment_mins,
        "other_mins": other_mins,
        "baseline_avg_mins": baseline_avg,
        "baseline_study_avg_mins": baseline_study,
        "baseline_entertainment_avg_mins": baseline_entertainment,
        "baseline_other_avg_mins": baseline_other,
        "baseline_days_available": baseline_days_available,
        "late_night_ratio": late_night_ratio,
        "late_night_data_available": bool(target_rows),
        "late_night_data_note": (
            "Estimated from recorded_at after applying the requested UTC offset. "
            "recorded_at may reflect reporting time rather than app session start."
            if target_rows
            else "Unavailable because no timestamped usage events were recorded today."
        ),
        "entertainment_spike_ratio": entertainment_spike_ratio,
        "digital_fatigue_index": digital_fatigue_index,
        "anomaly_detected": anomaly_detected,
        "anomaly_explanation": anomaly_explanation,
        "risk_score": risk_score,
        "risk_breakdown": risk_breakdown,
        "predicted_next_day_mins": predicted_next_day_mins,
        "summary_text": summary_text,
        "recommendation": recommendation,
        "generated_at": generated_at,
        "detection_method": detection_method,
        "anomaly_score": anomaly_score,
        "training_days_used": training_days_used,
    }
