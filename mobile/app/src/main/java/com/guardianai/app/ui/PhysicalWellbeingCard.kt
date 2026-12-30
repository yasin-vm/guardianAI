package com.guardianai.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.guardianai.app.data.PhysicalWellbeingGuard
import com.guardianai.app.sync.PhysicalWellbeingMonitor
import com.guardianai.app.sync.PhysicalWellbeingMonitorState
import com.guardianai.app.ui.theme.GuardianCard
import java.util.Locale

@Composable
fun PhysicalWellbeingCard(monitor: PhysicalWellbeingMonitor?) {
    if (monitor == null) return
    val state by monitor.state.collectAsState()
    var previewIndex by remember { mutableIntStateOf(-1) }

    GuardianCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                "Physical Wellbeing",
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                batteryStatus(state),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                lightStatus(state),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Walking sensor: ${
                    if (state.stepSensorAvailable) "Ready" else "Not available on this device"
                }",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PhysicalWellbeingToggle(
                "Charging / overheat",
                "Notifies if the battery gets too hot while charging.",
                state.enabledGuards.contains(PhysicalWellbeingGuard.CHARGING_OVERHEAT),
            ) {
                monitor.setEnabled(PhysicalWellbeingGuard.CHARGING_OVERHEAT, it)
            }
            PhysicalWellbeingToggle(
                "Walking detection",
                "Notifies after sustained walking is detected.",
                state.enabledGuards.contains(PhysicalWellbeingGuard.WALKING),
            ) {
                monitor.setEnabled(PhysicalWellbeingGuard.WALKING, it)
            }
            PhysicalWellbeingToggle(
                "Dark-room light",
                "Checks for low light while the screen is in use.",
                state.enabledGuards.contains(PhysicalWellbeingGuard.DARK_ROOM),
            ) {
                monitor.setEnabled(PhysicalWellbeingGuard.DARK_ROOM, it)
            }
            val remindersEnabled = REMINDER_GUARDS.all(state.enabledGuards::contains)
            PhysicalWellbeingToggle(
                "Eye-rest + water breaks",
                "Gentle screen-rest and hydration reminders.",
                remindersEnabled,
                monitor::setReminderGroupEnabled,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                TextButton(
                    onClick = {
                        val nextIndex = (previewIndex + 1) % PREVIEW_GUARDS.size
                        previewIndex = nextIndex
                        monitor.testNudge(PREVIEW_GUARDS[nextIndex])
                    },
                ) {
                    Text(
                        if (previewIndex < 0) {
                            "Preview reminder"
                        } else {
                            "Preview · ${PREVIEW_GUARDS[previewIndex].previewLabel()}"
                        },
                    )
                }
                state.testNudgeStatus?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun PhysicalWellbeingToggle(
    label: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier.weight(1f).padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = Color(0xFF0F766E),
                checkedBorderColor = Color(0xFF0F766E),
            ),
        )
    }
}

private fun batteryStatus(state: PhysicalWellbeingMonitorState): String {
    val temperature = state.batteryTempCelsius?.let {
        String.format(Locale.ROOT, "%.1f°C", it)
    } ?: "Not available"
    val charging = when (state.isCharging) {
        true -> "Charging"
        false -> "Not charging"
        null -> "Checking"
    }
    return "Battery: $temperature · $charging"
}

private fun lightStatus(state: PhysicalWellbeingMonitorState): String {
    if (!state.lightSensorAvailable) return "Light sensor: Not available on this device"
    val reading = state.ambientLux?.let {
        String.format(Locale.ROOT, "%.1f lux", it)
    } ?: "Waiting for reading"
    return "Light: $reading"
}

private val REMINDER_GUARDS = listOf(
    PhysicalWellbeingGuard.EYE_REST,
    PhysicalWellbeingGuard.WATER,
)

private val PREVIEW_GUARDS = listOf(
    PhysicalWellbeingGuard.WATER,
    PhysicalWellbeingGuard.EYE_REST,
    PhysicalWellbeingGuard.DARK_ROOM,
    PhysicalWellbeingGuard.WALKING,
    PhysicalWellbeingGuard.CHARGING_OVERHEAT,
)

private fun PhysicalWellbeingGuard.previewLabel(): String = when (this) {
    PhysicalWellbeingGuard.WATER -> "Water"
    PhysicalWellbeingGuard.EYE_REST -> "Eye-rest"
    PhysicalWellbeingGuard.DARK_ROOM -> "Dark-room"
    PhysicalWellbeingGuard.WALKING -> "Walking"
    PhysicalWellbeingGuard.CHARGING_OVERHEAT -> "Charging"
}
