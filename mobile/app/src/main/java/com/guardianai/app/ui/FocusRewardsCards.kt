package com.guardianai.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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

private val FOCUS_PRESET_MINUTES = listOf(15, 25, 45)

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

internal fun formatFocusCountdown(remainingSeconds: Long): String {
    val safeSeconds = remainingSeconds.coerceAtLeast(0L)
    val mins = safeSeconds / 60L
    val secs = safeSeconds % 60L
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}

internal fun focusStatusLabel(status: String): String = when (status.uppercase(Locale.ROOT)) {
    "COMPLETED" -> "Completed"
    "CANCELLED" -> "Ended Early"
    "ACTIVE" -> "Focusing Now"
    else -> status
}

internal fun formatElapsedFocusDuration(
    startedAtIso: String,
    endedAtIso: String?,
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
    val totalSecs = ((endMs - startMs) / 1_000L).coerceAtLeast(0L)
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
                    label = "${summary?.available_points ?: 0} pts available",
                    active = (summary?.available_points ?: 0) > 0,
                )
            }
            Text(
                text = "Earned ${summary?.total_points ?: 0} pts total · " +
                    "${summary?.completed_sessions_count ?: 0} completed session" +
                    if ((summary?.completed_sessions_count ?: 0) == 1) "" else "s",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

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
                            text = "${activeSession.duration_mins} min goal · +${activeSession.duration_mins} pts when finished",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = { viewModel.completeFocusSession(activeSession.id) },
                                enabled = !state.busy,
                            ) {
                                Text("Complete")
                            }
                            OutlinedButton(
                                onClick = { viewModel.cancelFocusSession(activeSession.id) },
                                enabled = !state.busy,
                            ) {
                                Text("Cancel")
                            }
                        }
                    }
                }
            } else {
                Text(
                    "Pick a focus timer to earn 1 point per minute:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FOCUS_PRESET_MINUTES.forEach { mins ->
                        FilterChip(
                            selected = selectedMinutes == mins,
                            onClick = { selectedMinutes = mins },
                            label = { Text("$mins min") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = GuardianPalette.Teal.copy(alpha = 0.16f),
                                selectedLabelColor = GuardianPalette.Teal,
                            ),
                        )
                    }
                }
                Button(
                    onClick = { viewModel.startFocusSession(selectedMinutes) },
                    enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Start $selectedMinutes min Focus")
                }
            }

            val rewards = summary?.rewards.orEmpty()
            Text("Rewards", style = MaterialTheme.typography.titleSmall)
            if (rewards.isEmpty()) {
                Text(
                    "No rewards yet. Complete focus sessions and check back with your parent.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                rewards.take(5).forEach { reward ->
                    val approved = reward.status.equals("APPROVED", ignoreCase = true)
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(reward.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(
                                    "+${reward.bonus_mins} min · ${reward.points_cost} pts",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            StatusPill(
                                label = if (approved) "Approved" else "Pending",
                                active = approved,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ParentFocusRewardsCard(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
) {
    val child = state.selectedChild ?: return
    val summary = state.parentFocusSummary
    var showAddForm by rememberSaveable(child.id) { mutableStateOf(false) }
    var title by rememberSaveable(child.id) { mutableStateOf("") }
    var bonusMinsText by rememberSaveable(child.id) { mutableStateOf("15") }
    var pointsCostText by rememberSaveable(child.id) { mutableStateOf("25") }
    var formError by rememberSaveable(child.id) { mutableStateOf<String?>(null) }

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
                Text("Focus & Rewards", style = MaterialTheme.typography.titleMedium)
                StatusPill(
                    label = "${summary?.available_points ?: 0} / ${summary?.total_points ?: 0} pts",
                    active = (summary?.total_points ?: 0) > 0,
                )
            }
            Text(
                text = "${child.name} completed ${summary?.completed_sessions_count ?: 0} focus session" +
                    if ((summary?.completed_sessions_count ?: 0) == 1) "" else "s" + ".",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            val recentSessions = summary?.sessions.orEmpty().take(5)
            if (recentSessions.isNotEmpty()) {
                Text("Recent focus sessions", style = MaterialTheme.typography.labelLarge)
                recentSessions.forEach { session ->
                    val statusUpper = session.status.uppercase(Locale.ROOT)
                    val statusColor = when (statusUpper) {
                        "COMPLETED" -> GuardianPalette.Teal
                        "CANCELLED" -> Color(0xFFB45309)
                        "ACTIVE" -> Color(0xFF2563EB)
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    val actualElapsed = formatElapsedFocusDuration(
                        session.started_at,
                        session.ended_at,
                    )
                    val timeDetail = buildString {
                        append("${session.duration_mins} min")
                        if (actualElapsed != null) {
                            append(" · actual $actualElapsed")
                        }
                    }
                    val pointsText = if (statusUpper == "COMPLETED") {
                        "+${session.points_earned} pts"
                    } else {
                        "0 pts"
                    }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = statusColor.copy(alpha = 0.14f),
                                        contentColor = statusColor,
                                        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.30f)),
                                    ) {
                                        Text(
                                            text = focusStatusLabel(session.status),
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                        )
                                    }
                                    Text(
                                        text = pointsText,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (statusUpper == "COMPLETED") {
                                            GuardianPalette.Teal
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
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
                }
            }

            val rewards = summary?.rewards.orEmpty().take(5)
            if (rewards.isNotEmpty()) {
                Text("Rewards", style = MaterialTheme.typography.labelLarge)
                rewards.forEach { reward ->
                    val approved = reward.status.equals("APPROVED", ignoreCase = true)
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(reward.title, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "+${reward.bonus_mins} min · ${reward.points_cost} pts",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (approved) {
                                StatusPill(label = "Approved", active = true)
                            } else {
                                TextButton(
                                    onClick = { viewModel.approveReward(reward.id) },
                                    enabled = !state.busy,
                                ) {
                                    Text("Approve")
                                }
                            }
                        }
                    }
                }
            }

            if (!showAddForm) {
                OutlinedButton(
                    onClick = {
                        formError = null
                        showAddForm = true
                    },
                    enabled = !state.busy,
                ) {
                    Text("+ Add Reward")
                }
            } else {
                OutlinedTextField(
                    value = title,
                    onValueChange = {
                        title = it.take(120)
                        formError = null
                    },
                    label = { Text("Reward title (e.g., Extra screen time)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = bonusMinsText,
                        onValueChange = {
                            bonusMinsText = it.filter(Char::isDigit).take(3)
                            formError = null
                        },
                        label = { Text("Bonus min") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = pointsCostText,
                        onValueChange = {
                            pointsCostText = it.filter(Char::isDigit).take(4)
                            formError = null
                        },
                        label = { Text("Points cost") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                formError?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val trimmedTitle = title.trim()
                            val bonusMins = bonusMinsText.toIntOrNull()
                            val pointsCost = pointsCostText.toIntOrNull()
                            when {
                                trimmedTitle.isEmpty() -> formError = "Enter a reward title."
                                bonusMins == null || bonusMins !in 0..240 -> formError = "Bonus minutes must be 0–240."
                                pointsCost == null || pointsCost !in 0..10_000 -> formError = "Points cost must be 0–10,000."
                                else -> {
                                    viewModel.createReward(
                                        title = trimmedTitle,
                                        bonusMins = bonusMins,
                                        pointsCost = pointsCost,
                                        autoApprove = true,
                                    )
                                    title = ""
                                    bonusMinsText = "15"
                                    pointsCostText = "25"
                                    formError = null
                                    showAddForm = false
                                }
                            }
                        },
                        enabled = !state.busy,
                    ) {
                        Text("Save Reward")
                    }
                    OutlinedButton(
                        onClick = {
                            formError = null
                            showAddForm = false
                        },
                        enabled = !state.busy,
                    ) {
                        Text("Cancel")
                    }
                }
            }
        }
    }
}
