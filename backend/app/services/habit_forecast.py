"""Pure-Python 7-day anonymized screen-habit trend forecasting."""

from dataclasses import dataclass
from datetime import date, timedelta


@dataclass(frozen=True)
class DailyUsageAggregate:
    day: date
    total_minutes: int
    study_minutes: int
    entertainment_minutes: int


@dataclass(frozen=True)
class ForecastPoint:
    day_offset: int
    predicted_minutes: int
    is_weekend: bool


@dataclass(frozen=True)
class HabitForecastResult:
    trend: str
    predicted_daily_avg_mins: int
    predicted_focus_score: int
    slope_mins_per_day: float
    points: list[ForecastPoint]
    history_days: int


def _linear_slope(values: list[float]) -> float:
    n = len(values)
    if n < 2:
        return 0.0
    x_mean = (n - 1) / 2.0
    y_mean = sum(values) / n
    numerator = sum((i - x_mean) * (v - y_mean) for i, v in enumerate(values))
    denominator = sum((i - x_mean) ** 2 for i in range(n))
    if denominator <= 0:
        return 0.0
    return numerator / denominator


def compute_habit_forecast(
    daily_history: list[DailyUsageAggregate],
    *,
    today: date,
) -> HabitForecastResult:
    """Compute a 7-day screen-time and focus forecast from anonymized daily totals."""
    ordered = sorted(daily_history, key=lambda d: d.day)[-14:]
    history_days = len(ordered)

    if history_days < 3:
        avg_total = (
            round(sum(d.total_minutes for d in ordered) / history_days)
            if history_days > 0
            else 0
        )
        avg_study = (
            sum(d.study_minutes for d in ordered) / history_days
            if history_days > 0
            else 0.0
        )
        focus = round((avg_study / avg_total) * 100) if avg_total > 0 else 75
        points = [
            ForecastPoint(
                day_offset=offset,
                predicted_minutes=max(0, avg_total),
                is_weekend=(today + timedelta(days=offset)).weekday() >= 5,
            )
            for offset in range(1, 8)
        ]
        return HabitForecastResult(
            trend="STEADY",
            predicted_daily_avg_mins=max(0, avg_total),
            predicted_focus_score=max(0, min(100, focus)),
            slope_mins_per_day=0.0,
            points=points,
            history_days=history_days,
        )

    totals = [float(d.total_minutes) for d in ordered]
    slope = _linear_slope(totals)
    mean_total = sum(totals) / history_days
    base_last = mean_total + slope * ((history_days - 1) / 2.0)

    # Estimate weekend uplift safely when both weekday and weekend data exist
    weekday_vals = [float(d.total_minutes) for d in ordered if d.day.weekday() < 5]
    weekend_vals = [float(d.total_minutes) for d in ordered if d.day.weekday() >= 5]
    weekend_uplift = 0.0
    if weekday_vals and weekend_vals:
        raw_uplift = (sum(weekend_vals) / len(weekend_vals)) - (
            sum(weekday_vals) / len(weekday_vals)
        )
        weekend_uplift = max(-60.0, min(90.0, raw_uplift))

    # Clamp slope impact so noisy series stay realistic
    clamped_slope = max(-30.0, min(30.0, slope))
    points: list[ForecastPoint] = []
    for offset in range(1, 8):
        target_day = today + timedelta(days=offset)
        is_weekend = target_day.weekday() >= 5
        projected = base_last + clamped_slope * offset + (weekend_uplift if is_weekend else 0.0)
        points.append(
            ForecastPoint(
                day_offset=offset,
                predicted_minutes=max(0, min(960, round(projected))),
                is_weekend=is_weekend,
            )
        )

    predicted_avg = round(sum(p.predicted_minutes for p in points) / len(points))

    total_study = sum(d.study_minutes for d in ordered)
    total_ent = sum(d.entertainment_minutes for d in ordered)
    total_all = sum(d.total_minutes for d in ordered)
    if total_all > 0:
        base_focus = (total_study / total_all) * 100.0
        study_ratio_trend = _linear_slope(
            [
                (d.study_minutes / d.total_minutes) * 100.0 if d.total_minutes > 0 else 0.0
                for d in ordered
            ]
        )
        predicted_focus = round(
            max(0.0, min(100.0, base_focus + max(-10.0, min(10.0, study_ratio_trend * 3.0))))
        )
    else:
        predicted_focus = 75

    ent_ratio = (total_ent / total_all) if total_all > 0 else 0.0
    if slope >= 10.0 or (slope >= 5.0 and ent_ratio >= 0.55):
        trend = "RISING_RISK"
    elif slope <= -8.0 or (predicted_focus >= 55 and slope <= 2.0):
        trend = "IMPROVING"
    else:
        trend = "STEADY"

    return HabitForecastResult(
        trend=trend,
        predicted_daily_avg_mins=predicted_avg,
        predicted_focus_score=predicted_focus,
        slope_mins_per_day=round(slope, 2),
        points=points,
        history_days=history_days,
    )
