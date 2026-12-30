package com.guardianai.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.guardianai.app.ui.theme.GuardianCard
import com.guardianai.app.ui.theme.StatusPill
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun HabitForecastCard(state: GuardianUiState) {
    val forecast = state.parentHabitForecast ?: return
    val (trendLabel, trendColor) = when (forecast.trend) {
        "IMPROVING" -> "Improving" to Color(0xFF059669)
        "RISING_RISK" -> "Watch Closely" to Color(0xFFDC2626)
        else -> "Steady" to Color(0xFF64748B)
    }
    val maxMinutes = (forecast.points.maxOfOrNull { it.predicted_minutes } ?: 60).coerceAtLeast(30)
    val today = LocalDate.now()

    GuardianCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("7-Day AI Forecast", style = MaterialTheme.typography.titleMedium)
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = trendColor.copy(alpha = 0.14f),
                ) {
                    Text(
                        text = trendLabel,
                        color = trendColor,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
            Text(
                text = "Estimated daily screen time for the next 7 days (based on recent trends)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "Projected avg: ${forecast.predicted_daily_avg_mins} min/day",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "Focus: ${forecast.predicted_focus_score}/100",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(92.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                forecast.points.forEach { point ->
                    val ratio = (point.predicted_minutes.toFloat() / maxMinutes.toFloat()).coerceIn(0.12f, 1f)
                    val dayName = today.plusDays(point.day_offset.toLong())
                        .dayOfWeek
                        .getDisplayName(TextStyle.SHORT, Locale.getDefault())
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "${point.predicted_minutes}m",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = if (point.is_weekend) FontWeight.SemiBold else FontWeight.Normal,
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height((48f * ratio).dp)
                                .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                .background(
                                    if (point.is_weekend) Color(0xFF4F46E5).copy(alpha = 0.78f)
                                    else trendColor.copy(alpha = 0.55f),
                                ),
                        )
                        Text(
                            text = dayName,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (point.is_weekend) Color(0xFF4F46E5) else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = if (point.is_weekend) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Based on ${forecast.history_days} days",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                StatusPill(
                    label = if (forecast.ai_source == "gemini") "AI Assistant" else "Trend Model",
                    active = forecast.ai_source == "gemini",
                )
            }
            Text(
                text = forecast.summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
