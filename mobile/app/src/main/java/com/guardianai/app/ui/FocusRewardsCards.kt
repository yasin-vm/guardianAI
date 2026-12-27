package com.guardianai.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.guardianai.app.data.formatLocalTimestamp
import com.guardianai.app.ui.theme.GuardianCard
import com.guardianai.app.ui.theme.GuardianPalette
import com.guardianai.app.ui.theme.StatusPill
import kotlinx.coroutines.delay
import java.time.OffsetDateTime
import java.util.Locale

private val FOCUS_PRESET_MINUTES = listOf(15, 25, 45, 60, 90)
private const val CUSTOM_DURATION_SENTINEL = -1

internal fun remainingFocusSeconds(
    startedAtIso: String,
    durationMins: Int,
    nowEpochMillis: Long = System.currentTimeMillis(),
): Long {
    val startEpochMillis = try {
        OffsetDateTime.parse(startedAtIso).toInstant().toEpochMilli()
    } catch (_: RuntimeException) {
        nowEpochMillis
    }
    val endEpochMillis = startEpochMillis + durationMins * 60_000L
    return ((endEpochMillis - nowEpochMillis) / 1000L).coerceAtLeast(0L)
}

internal fun isFocusSessionExpired(
    status: String,
    startedAtIso: String,
    durationMins: Int,
    nowEpochMillis: Long = System.currentTimeMillis(),
): Boolean {
    if (!status.equals("ACTIVE", ignoreCase = true)) return false
    return remainingFocusSeconds(startedAtIso, durationMins, nowEpochMillis) == 0L
}

internal fun formatFocusCountdown(remainingSeconds: Long): String {
    val safeSeconds = remainingSeconds.coerceAtLeast(0L)
    val mins = safeSeconds / 60L
    val secs = safeSeconds % 60L
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}

internal fun focusStatusLabel(status: String, expired: Boolean = false): String =
    when (status.uppercase(Locale.ROOT)) {
        "COMPLETED" -> "Completed"
        "CANCELLED" -> "Ended Early"
        "ACTIVE" -> if (expired) "Expired" else "Focusing Now"
        else -> status
    }

internal fun formatElapsedFocusDuration(
    startedAtIso: String,
    endedAtIso: String?,
    plannedDurationMins: Int? = null,
): String? {
    if (endedAtIso.isNullOrBlank()) return null
    val startMs = try {
        OffsetDateTime.parse(startedAtIso).toInstant().toEpochMilli()
    } catch (_: RuntimeException) {
        return null
    }
    val endMs = try {
        OffsetDateTime.parse(endedAtIso).toInstant().toEpochMilli()
    } catch (_: RuntimeException) {
        return null
    }
    val rawSecs = ((endMs - startMs) / 1_000L).coerceAtLeast(0L)
    val totalSecs = if (plannedDurationMins != null && plannedDurationMins > 0) {
        rawSecs.coerceAtMost(plannedDurationMins * 60L)
    } else {
        rawSecs
    }
    val mins = totalSecs / 60L
    val secs = totalSecs % 60L
    return when {
        mins <= 0L -> "$secs sec"
        secs == 0L -> "$mins min"
        else -> "$mins min $secs sec"
    }
}

@Composable
fun ChildFocusModeAndRewardsCard(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
) {
    val summary = state.childFocusSummary
    val activeSession = summary?.active_session
    var selectedMinutes by rememberSaveable { mutableIntStateOf(25) }
    var customMinutesText by rememberSaveable { mutableStateOf("30") }
    var customError by rememberSaveable { mutableStateOf<String?>(null) }
    var showEndEarlyConfirm by rememberSaveable(activeSession?.id) { mutableStateOf(false) }
    var remainingSeconds by rememberSaveable(activeSession?.id) {
        mutableLongStateOf(
            activeSession?.let {
                remainingFocusSeconds(it.started_at, it.duration_mins)
            } ?: 0L,
        )
    }

    LaunchedEffect(activeSession?.id, activeSession?.started_at, activeSession?.duration_mins) {
        if (activeSession == null) {
            remainingSeconds = 0L
            return@LaunchedEffect
        }
        while (true) {
            remainingSeconds = remainingFocusSeconds(
                activeSession.started_at,
                activeSession.duration_mins,
            )
            delay(1_000L)
        }
    }

    GuardianCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Focus Mode", style = MaterialTheme.typography.titleMedium)
                StatusPill(
                    label = "${summary?.completed_sessions_count ?: 0} completed",
                    active = activeSession != null,
                )
            }

            if (activeSession != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = GuardianPalette.Teal.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, GuardianPalette.Teal.copy(alpha = 0.35f)),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = if (remainingSeconds == 0L) "Session ready to complete!" else "Focus in progress",
                            style = MaterialTheme.typography.labelLarge,
                            color = GuardianPalette.Teal,
                        )
                        Text(
                            text = formatFocusCountdown(remainingSeconds),
                            style = MaterialTheme.typography.displaySmall,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "${activeSession.duration_mins} min focus session",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { viewModel.completeFocusSession(activeSession.id) },
                                enabled = !state.busy,
                            ) {
                                Text("Complete")
                            }
                            OutlinedButton(
                                onClick = { showEndEarlyConfirm = true },
                                enabled = !state.busy,
                            ) {
                                Text("End Focus Early")
                            }
                        }
                    }
                }
            } else {
                Text(
                    "Choose a distraction-free focus session:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FOCUS_PRESET_MINUTES.forEach { mins ->
                        FilterChip(
                            selected = selectedMinutes == mins,
                            onClick = {
                                selectedMinutes = mins
                                customError = null
                            },
                            label = { Text("$mins min") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = GuardianPalette.Teal.copy(alpha = 0.16f),
                                selectedLabelColor = GuardianPalette.Teal,
                            ),
                        )
                    }
                    FilterChip(
                        selected = selectedMinutes == CUSTOM_DURATION_SENTINEL,
                        onClick = {
                            selectedMinutes = CUSTOM_DURATION_SENTINEL
                            customError = null
                        },
                        label = { Text("Custom") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = GuardianPalette.Teal.copy(alpha = 0.16f),
                            selectedLabelColor = GuardianPalette.Teal,
                        ),
                    )
                }
                if (selectedMinutes == CUSTOM_DURATION_SENTINEL) {
                    OutlinedTextField(
                        value = customMinutesText,
                        onValueChange = {
                            customMinutesText = it.filter(Char::isDigit).take(3)
                            customError = null
                        },
                        label = { Text("Custom duration (5–180 min)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    customError?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                val startMins = if (selectedMinutes == CUSTOM_DURATION_SENTINEL) {
                    customMinutesText.toIntOrNull()
                } else {
                    selectedMinutes
                }
                Button(
                    onClick = {
                        if (startMins == null || startMins !in 5..180) {
                            customError = "Enter a duration between 5 and 180 minutes."
                        } else {
                            customError = null
                            viewModel.startFocusSession(startMins)
                        }
                    },
                    enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (startMins != null && startMins in 5..180) {
                            "Start $startMins min Focus"
                        } else {
                            "Start Focus"
                        },
                    )
                }
            }
        }
    }

    if (showEndEarlyConfirm && activeSession != null) {
        AlertDialog(
            onDismissRequest = { showEndEarlyConfirm = false },
            title = { Text("End Focus Early?") },
            text = {
                Text("If you leave now, this session will be marked as ended early for your parent.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showEndEarlyConfirm = false
                        viewModel.cancelFocusSession(activeSession.id)
                    },
                ) {
                    Text("End Early")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEndEarlyConfirm = false }) {
                    Text("Keep Focusing")
                }
            },
        )
    }
}

@Composable
fun ParentFocusRewardsCard(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
) {
    val child = state.selectedChild ?: return
    val summary = state.parentFocusSummary
    val allSessions = summary?.sessions.orEmpty()
    var showAllSessions by rememberSaveable(child.id) { mutableStateOf(false) }
    val recentSessions = if (showAllSessions) allSessions.take(10) else allSessions.take(1)

    GuardianCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Focus Sessions", style = MaterialTheme.typography.titleMedium)
                StatusPill(
                    label = "${summary?.completed_sessions_count ?: 0} completed",
                    active = (summary?.completed_sessions_count ?: 0) > 0,
                )
            }
            if (recentSessions.isEmpty()) {
                Text(
                    "No focus sessions recorded for ${child.name} yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                recentSessions.forEach { session ->
                    val statusUpper = session.status.uppercase(Locale.ROOT)
                    val expired = isFocusSessionExpired(
                        status = session.status,
                        startedAtIso = session.started_at,
                        durationMins = session.duration_mins,
                    )
                    val statusColor = when {
                        expired -> Color(0xFF6B7280)
                        statusUpper == "COMPLETED" -> GuardianPalette.Teal
                        statusUpper == "CANCELLED" -> Color(0xFFB45309)
                        statusUpper == "ACTIVE" -> Color(0xFF2563EB)
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    val actualElapsed = formatElapsedFocusDuration(
                        startedAtIso = session.started_at,
                        endedAtIso = session.ended_at,
                        plannedDurationMins = session.duration_mins,
                    )
                    val timeDetail = buildString {
                        append("${session.duration_mins} min")
                        if (actualElapsed != null) {
                            append(" · elapsed $actualElapsed")
                        } else if (expired) {
                            append(" · past end time")
                        }
                    }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = statusColor.copy(alpha = 0.14f),
                                contentColor = statusColor,
                                border = BorderStroke(1.dp, statusColor.copy(alpha = 0.30f)),
                            ) {
                                Text(
                                    text = focusStatusLabel(session.status, expired = expired),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                )
                            }
                            Text(
                                text = "$timeDetail · ${formatLocalTimestamp(session.started_at)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (allSessions.size > 1) {
                    TextButton(onClick = { showAllSessions = !showAllSessions }) {
                        Text(
                            if (showAllSessions) "Show less" else "Show all (${allSessions.size})",
                        )
                    }
                }
            }
        }
    }
}
