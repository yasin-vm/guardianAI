package com.guardianai.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.guardianai.app.data.UserRole

@Composable
fun ParentHomeScreen(state: GuardianUiState, viewModel: GuardianViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text("Parent Mode", style = MaterialTheme.typography.headlineSmall)
                Text(state.family?.family_name ?: state.session?.name.orEmpty())
            }
            OutlinedButton(onClick = viewModel::signOut) {
                Text("Sign out")
            }
        }
        Button(
            onClick = viewModel::refreshParentDashboard,
            enabled = !state.busy,
        ) {
            Text("Refresh family")
        }
        Button(
            onClick = viewModel::generatePairingCode,
            enabled = !state.busy,
        ) {
            Text("Generate child pairing code")
        }
        state.pairingCode?.let { code ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "Share this single-use code with your child:",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(code.pairing_code, style = MaterialTheme.typography.headlineMedium)
                    Text("Expires: ${code.expires_at}")
                }
            }
        }
        Text("Family overview", style = MaterialTheme.typography.titleLarge)
        val children = state.family?.members.orEmpty().filter {
            it.role == UserRole.CHILD
        }
        children.forEach { child ->
            OutlinedButton(
                onClick = { viewModel.selectChild(child) },
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    if (state.selectedChild?.id == child.id) {
                        "Selected: ${child.name}"
                    } else {
                        "View ${child.name}"
                    },
                )
            }
        }
        state.message?.let { message ->
            if (message == "Access Paused by Child Consent") {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        message,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            } else {
                Text(message, color = MaterialTheme.colorScheme.error)
            }
        }
        if (state.busy) CircularProgressIndicator()
        state.childUsage?.let { usage ->
            Text(
                "Wellbeing dashboard · ${state.selectedChild?.name.orEmpty()}",
                style = MaterialTheme.typography.titleLarge,
            )
            Text("Reported usage: ${usage.total_mins} minutes")
            usage.entries.take(20).forEach { entry ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(entry.app_name, style = MaterialTheme.typography.titleMedium)
                        Text("${entry.duration_mins} min · ${entry.category}")
                        Text(entry.recorded_at, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        state.childLocation?.devices?.forEach { device ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(device.device_name, style = MaterialTheme.typography.titleMedium)
                    val coordinates = if (
                        device.latest_lat != null && device.latest_lng != null
                    ) {
                        "${device.latest_lat}, ${device.latest_lng}"
                    } else {
                        "Location not available"
                    }
                    Text(coordinates)
                    Text("Battery: ${device.battery_level?.let { "$it%" } ?: "not available"}")
                }
            }
        }
    }
}
