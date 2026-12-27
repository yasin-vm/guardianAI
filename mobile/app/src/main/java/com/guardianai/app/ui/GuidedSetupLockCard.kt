package com.guardianai.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.guardianai.app.data.ConsentStatus
import com.guardianai.app.data.ConsentType
import com.guardianai.app.ui.theme.GuardianCard

private fun friendlyConsentLabel(type: ConsentType): String = when (type) {
    ConsentType.USAGE_SUMMARY -> "Usage summary"
    ConsentType.FLAGGED_SEARCHES -> "Flagged searches"
    ConsentType.LIVE_LOCATION -> "Live location"
    ConsentType.LOCATION_HISTORY -> "Location history"
    ConsentType.NOTIFICATIONS -> "Notifications"
    ConsentType.NOTIFICATION_CONTENT -> "Notification content"
}

@Composable
fun GuidedSetupLockCard(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
) {
    val child = state.selectedChild ?: return
    val tamperAlert = state.alerts.firstOrNull {
        it.child_user_id == child.id &&
            it.alert_type == "PERMISSION_TAMPER" &&
            !it.is_read
    }
    val revokedConsents = state.parentChildConsents
        .filter { it.status == ConsentStatus.REVOKED }
        .map { friendlyConsentLabel(it.permission_type) }

    GuardianCard(modifier = Modifier.fillMaxWidth(), tonal = false) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("Guided Setup Lock", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Prompts ${child.name} to turn missing OS permissions back on.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = state.setupLockEnabled,
                    onCheckedChange = { enabled ->
                        viewModel.setSetupLockEnabled(enabled)
                    },
                    enabled = !state.busy,
                )
            }

            if (tamperAlert != null || revokedConsents.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Currently OFF",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.error,
                    )
                    if (tamperAlert != null) {
                        Text(
                            text = "${tamperAlert.message} · Guided prompt active when locked",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    revokedConsents.forEach { label ->
                        Text(
                            text = "$label · Paused by child · cannot be forced",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
