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
import androidx.compose.ui.unit.dp
import com.guardianai.app.ui.theme.GuardianCard

@Composable
fun GuidedSetupLockCard(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
) {
    val child = state.selectedChild ?: return
    GuardianCard(modifier = Modifier.fillMaxWidth(), tonal = false) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("Guided Setup Lock", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Prompts ${child.name} to re-enable missing OS permissions before using other apps. Never forces privacy consent ON.",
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
    }
}
