package com.guardianai.app.ui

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.guardianai.app.data.FamilyMemberDto
import com.guardianai.app.data.UserRole
import com.guardianai.app.ui.theme.GuardianCard
import com.guardianai.app.ui.theme.StatusPill

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ParentHomeScreen(state: GuardianUiState, viewModel: GuardianViewModel) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val destinations = listOf(
        "Dashboard" to Icons.Default.Home,
        "Family" to Icons.Default.People,
        "Rules" to Icons.Default.Tune,
        "Alerts" to Icons.Default.Notifications,
    )
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(state.family?.family_name ?: "Family wellbeing")
                        Text(
                            "Parent mode",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    OutlinedButton(
                        onClick = viewModel::signOut,
                        modifier = Modifier.padding(end = 12.dp),
                    ) {
                        Text("Sign out")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                destinations.forEachIndexed { index, (label, icon) ->
                    NavigationBarItem(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        icon = { Icon(icon, contentDescription = null) },
                        label = { Text(label) },
                    )
                }
            }
        },
    ) { contentPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding),
        ) {
            state.message?.let { message ->
                if (message != "Access Paused by Child Consent") {
                    Text(
                        message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                    )
                }
            }
            when (selectedTab) {
                0 -> ParentDashboard(state, viewModel)
                1 -> ParentFamilyScreen(state, viewModel)
                2 -> ParentRulesScreen(state, viewModel)
                else -> ParentAlertsScreen(state, viewModel)
            }
        }
    }
}

private data class QuickRule(val label: String, val packageName: String)

private val quickRules = listOf(
    QuickRule("YouTube", "com.google.android.youtube"),
    QuickRule("Instagram", "com.instagram.android"),
    QuickRule("Games", "com.supercell.clashofclans"),
)

@Composable
private fun ParentRulesScreen(state: GuardianUiState, viewModel: GuardianViewModel) {
    val children = state.family?.members.orEmpty().filter { it.role == UserRole.CHILD }
    var appName by rememberSaveable { mutableStateOf("") }
    var packageName by rememberSaveable { mutableStateOf("") }
    var timeLimitText by rememberSaveable { mutableStateOf("") }
    var blocked by rememberSaveable { mutableStateOf(false) }
    val timeLimit = timeLimitText.takeIf(String::isNotBlank)?.toIntOrNull()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text("Family app rules", style = MaterialTheme.typography.headlineSmall)
        }
        item {
            ChildSelector(
                children = children,
                selectedChild = state.selectedChild,
                onSelect = viewModel::selectChild,
            )
        }
        item {
            GuardianCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Add or update a rule", style = MaterialTheme.typography.titleLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        quickRules.forEach { quickRule ->
                            FilterChip(
                                selected = packageName == quickRule.packageName,
                                onClick = {
                                    appName = quickRule.label
                                    packageName = quickRule.packageName
                                },
                                label = { Text(quickRule.label) },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = appName,
                        onValueChange = { appName = it },
                        label = { Text("App name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = packageName,
                        onValueChange = { packageName = it },
                        label = { Text("Android package name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = timeLimitText,
                        onValueChange = { value ->
                            timeLimitText = value.filter(Char::isDigit)
                        },
                        label = { Text("Daily time limit in minutes (optional)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Block app completely", modifier = Modifier.weight(1f))
                        Switch(checked = blocked, onCheckedChange = { blocked = it })
                    }
                    Button(
                        onClick = {
                            state.selectedChild?.let { child ->
                                viewModel.savePolicy(
                                    childUserId = child.id,
                                    packageName = packageName.trim(),
                                    appName = appName.trim(),
                                    timeLimitMins = timeLimit,
                                    isBlocked = blocked,
                                )
                            }
                        },
                        enabled = state.selectedChild != null &&
                            packageName.isNotBlank() &&
                            appName.isNotBlank() &&
                            (timeLimitText.isBlank() || timeLimit != null) &&
                            (blocked || timeLimit != null),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Save rule")
                    }
                }
            }
        }
        if (state.selectedChild == null) {
            item {
                GuardianCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "Pair a child device to create app rules.",
                        modifier = Modifier.padding(18.dp),
                    )
                }
            }
        } else if (state.policies.isEmpty()) {
            item {
                GuardianCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "No rules are set for ${state.selectedChild.name}.",
                        modifier = Modifier.padding(18.dp),
                    )
                }
            }
        } else {
            item {
                Text("Current rules", style = MaterialTheme.typography.titleLarge)
            }
            items(state.policies, key = { it.id }) { policy ->
                GuardianCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(policy.app_name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (policy.is_blocked) "Fully blocked"
                                else policy.time_limit_mins?.let { "$it minutes per day" }
                                    ?: "No limit",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                state.selectedChild?.let { child ->
                                    viewModel.removePolicy(child.id, policy.package_name)
                                }
                            },
                        ) {
                            Text("Remove")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ParentAlertsScreen(state: GuardianUiState, viewModel: GuardianViewModel) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Safety & device alerts", style = MaterialTheme.typography.headlineSmall)
                OutlinedButton(onClick = viewModel::refreshAlerts) {
                    Text("Refresh")
                }
            }
        }
        if (state.alerts.isEmpty()) {
            item {
                GuardianCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "No device alerts have been reported.",
                        modifier = Modifier.padding(18.dp),
                    )
                }
            }
        }
        items(state.alerts, key = { it.id }) { alert ->
            GuardianCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(alert.alert_type.replace('_', ' '), style = MaterialTheme.typography.titleMedium)
                        StatusPill(label = if (alert.is_read) "Read" else "New", active = alert.is_read)
                    }
                    Text(alert.message)
                    Text(
                        alert.created_at,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!alert.is_read) {
                        OutlinedButton(onClick = { viewModel.markAlertRead(alert.id) }) {
                            Text("Mark read")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ParentDashboard(state: GuardianUiState, viewModel: GuardianViewModel) {
    val children = state.family?.members.orEmpty().filter {
        it.role == UserRole.CHILD
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text("Wellbeing dashboard", style = MaterialTheme.typography.headlineSmall)
        }
        item {
            ChildSelector(
                children = children,
                selectedChild = state.selectedChild,
                onSelect = viewModel::selectChild,
            )
        }
        item {
            UsageDashboardCard(state)
        }
        item {
            LocationDashboardCard(state)
        }
        item {
            OutlinedButton(
                onClick = viewModel::refreshParentDashboard,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Refresh dashboard")
            }
        }
    }
}

@Composable
private fun ChildSelector(
    children: List<FamilyMemberDto>,
    selectedChild: FamilyMemberDto?,
    onSelect: (FamilyMemberDto) -> Unit,
) {
    if (children.isEmpty()) {
        GuardianCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                "Pair a child device from the Family screen to see the consent-based dashboard.",
                modifier = Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Choose a child", style = MaterialTheme.typography.titleMedium)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            children.forEach { child ->
                FilterChip(
                    selected = selectedChild?.id == child.id,
                    onClick = { onSelect(child) },
                    label = { Text(child.name) },
                )
            }
        }
    }
}

@Composable
private fun UsageDashboardCard(state: GuardianUiState) {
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
                Text("Usage", style = MaterialTheme.typography.titleLarge)
                if (state.usagePausedByConsent) {
                    StatusPill(label = "Paused", active = false)
                } else {
                    StatusPill(label = "Consent checked", active = true)
                }
            }
            if (state.usagePausedByConsent) {
                ConsentPausedBanner()
            } else {
                val usage = state.childUsage
                if (usage == null) {
                    Text(
                        "Select a child to view consented usage.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        "${usage.total_mins} minutes reported",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    usage.entries.take(8).forEach { entry ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(entry.app_name)
                            Text("${entry.duration_mins} min")
                        }
                    }
                    if (usage.entries.isEmpty()) {
                        Text(
                            "No shared usage has been uploaded yet.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LocationDashboardCard(state: GuardianUiState) {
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
                Text("Live location", style = MaterialTheme.typography.titleLarge)
                if (state.locationPausedByConsent) {
                    StatusPill(label = "Paused", active = false)
                } else {
                    StatusPill(label = "Consent checked", active = true)
                }
            }
            if (state.locationPausedByConsent) {
                ConsentPausedBanner()
            } else {
                val devices = state.childLocation?.devices.orEmpty()
                if (devices.isEmpty()) {
                    Text(
                        "Select a child to view consented location.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    devices.forEach { device ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(device.device_name, style = MaterialTheme.typography.titleMedium)
                            val coordinates = if (
                                device.latest_lat != null && device.latest_lng != null
                            ) {
                                "${device.latest_lat}, ${device.latest_lng}"
                            } else {
                                "Latest location not available"
                            }
                            Text(coordinates)
                            Text(
                                "Battery ${device.battery_level?.let { "$it%" } ?: "not available"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConsentPausedBanner() {
    GuardianCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusPill(label = "Consent paused", active = false)
            Text(
                "Access Paused by Child Consent",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ParentFamilyScreen(state: GuardianUiState, viewModel: GuardianViewModel) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text("Your family", style = MaterialTheme.typography.headlineSmall)
        }
        item {
            GuardianCard(
                tonal = false,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Add a child device", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Generate a short-lived, single-use code for your child to pair their device.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = viewModel::generatePairingCode,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Generate pairing code")
                    }
                }
            }
        }
        state.pairingCode?.let { code ->
            item {
                GuardianCard(
                    tonal = true,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            "PAIRING CODE",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            code.pairing_code,
                            style = MaterialTheme.typography.displaySmall,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        StatusPill(label = "Single use · expires ${code.expires_at}", active = false)
                    }
                }
            }
        }
        item {
            Text("Family members", style = MaterialTheme.typography.titleLarge)
        }
        items(state.family?.members.orEmpty(), key = { it.id }) { member ->
            GuardianCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(member.name, style = MaterialTheme.typography.titleMedium)
                        Text(
                            member.role.name.lowercase().replaceFirstChar(Char::uppercase),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (member.role == UserRole.CHILD) {
                        StatusPill(label = "Child mode", active = true)
                    }
                }
            }
        }
        item {
            OutlinedButton(
                onClick = viewModel::refreshParentDashboard,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Refresh family")
            }
        }
    }
}
