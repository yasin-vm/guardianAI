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
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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
                else -> ParentFamilyScreen(state, viewModel)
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
