package com.guardianai.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.guardianai.app.data.ConsentStatus
import com.guardianai.app.data.ConsentType
import com.guardianai.app.data.UsageAccess

@Composable
fun ChildHomeScreen(state: GuardianUiState, viewModel: GuardianViewModel) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf("My Usage", "Privacy Consent", "Who Viewed My Data", "Permissions")
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text("Child Mode", style = MaterialTheme.typography.titleLarge)
                Text(state.session?.name.orEmpty())
            }
            OutlinedButton(onClick = viewModel::signOut) {
                Text("Sign out")
            }
        }
        state.message?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        ScrollableTabRow(selectedTabIndex = selectedTab) {
            tabs.forEachIndexed { index, title ->
                Tab(
                    selected = selectedTab == index,
                    onClick = { selectedTab = index },
                    text = { Text(title) },
                )
            }
        }
        when (selectedTab) {
            0 -> MyUsageScreen(state, viewModel)
            1 -> PrivacyConsentScreen(state, viewModel)
            2 -> AuditHistoryScreen(state)
            else -> PermissionsOnboardingScreen(state, viewModel)
        }
    }
}

@Composable
private fun MyUsageScreen(state: GuardianUiState, viewModel: GuardianViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "Usage is collected and stored on this device. Sharing is sent only after you grant consent.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Button(onClick = viewModel::syncUsageNow) {
            Text("Sync consented usage")
        }
        if (state.localUsage.isEmpty()) {
            Text("No local usage summaries yet. Enable Usage Access to begin.")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.localUsage, key = { it.id }) { event ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(event.appName, style = MaterialTheme.typography.titleMedium)
                            Text("${event.durationMins} min · ${event.category}")
                            Text(event.packageName, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PrivacyConsentScreen(state: GuardianUiState, viewModel: GuardianViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "Sharing is off unless you turn it on. You can revoke any choice here.",
            style = MaterialTheme.typography.bodyMedium,
        )
        ConsentType.values().forEach { permission ->
            val current = state.consents.firstOrNull {
                it.permission_type == permission
            }?.status ?: ConsentStatus.REVOKED
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(permission.displayName(), style = MaterialTheme.typography.titleMedium)
                    Text(if (current == ConsentStatus.GRANTED) "Shared" else "Not shared")
                }
                Switch(
                    checked = current == ConsentStatus.GRANTED,
                    onCheckedChange = { viewModel.updateConsent(permission, it) },
                    enabled = !state.busy,
                )
            }
        }
        Button(
            onClick = viewModel::refreshChildData,
            enabled = !state.busy,
        ) {
            Text("Refresh consent status")
        }
    }
}

@Composable
private fun AuditHistoryScreen(state: GuardianUiState) {
    if (state.auditEntries.isEmpty()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("No parent data access has been recorded.")
        }
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(state.auditEntries, key = { it.id }) { entry ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            "${entry.actor_name} (${entry.actor_role})",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text("${entry.result} · ${entry.resource}")
                        Text(entry.created_at, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionsOnboardingScreen(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
) {
    val context = LocalContext.current
    var usageAccessEnabled by remember {
        mutableStateOf(UsageAccess.isGranted(context))
    }
    val usageSettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        usageAccessEnabled = UsageAccess.isGranted(context)
        if (usageAccessEnabled) viewModel.startUsageCollection(context)
    }
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { permissions ->
        if (permissions.values.any { it }) {
            viewModel.updateCurrentLocation(context)
        } else {
            viewModel.showMessage("Location permission was not granted.")
        }
    }
    val liveLocationGranted = state.consents.any {
        it.permission_type == ConsentType.LIVE_LOCATION &&
            it.status == ConsentStatus.GRANTED
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Permissions & Battery Onboarding", style = MaterialTheme.typography.titleLarge)
        Text("Usage Access: ${if (usageAccessEnabled) "enabled" else "not enabled"}")
        Button(
            onClick = {
                usageSettingsLauncher.launch(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            },
        ) {
            Text("Open Usage Access settings")
        }
        OutlinedButton(
            onClick = {
                viewModel.startUsageCollection(context)
            },
            enabled = usageAccessEnabled,
        ) {
            Text("Start on-device collection")
        }
        Text(
            "Battery optimization is controlled by Android and your device manufacturer. " +
                "You can review it in system settings.",
        )
        OutlinedButton(
            onClick = {
                context.startActivity(
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                )
            },
        ) {
            Text("Review battery optimization")
        }
        Text("If collection pauses, review background settings for your device:")
        Text("Xiaomi: enable Autostart and allow background activity in Battery settings.")
        Text("Samsung: remove GuardianAI from Sleeping apps.")
        Text("Oppo: allow Auto-launch and background activity in App management.")
        Text("Live Location sharing is ${if (liveLocationGranted) "on" else "off"}.")
        Button(
            onClick = {
                val fineGranted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_FINE_LOCATION,
                ) == PackageManager.PERMISSION_GRANTED
                val coarseGranted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                ) == PackageManager.PERMISSION_GRANTED
                if (fineGranted || coarseGranted) {
                    viewModel.updateCurrentLocation(context)
                } else {
                    locationPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION,
                        ),
                    )
                }
            },
            enabled = liveLocationGranted && !state.busy,
        ) {
            Text("Share latest available location")
        }
        if (state.busy) CircularProgressIndicator()
    }
}
