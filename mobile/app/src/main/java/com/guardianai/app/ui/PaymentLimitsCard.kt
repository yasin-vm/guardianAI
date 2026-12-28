package com.guardianai.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.guardianai.app.data.PaymentEventDto
import com.guardianai.app.ui.theme.GuardianCard

@Composable
fun ParentPaymentLimitsCard(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
) {
    val selectedChild = state.selectedChild ?: return
    val summary = state.parentPaymentSummary
    var mode by remember(selectedChild.id, summary?.rule?.mode) {
        mutableStateOf(summary?.rule?.mode ?: "APPROVAL_REQUIRED")
    }
    var dailyText by remember(selectedChild.id, summary?.rule?.daily_limit_inr) {
        mutableStateOf((summary?.rule?.daily_limit_inr ?: 0).toString())
    }
    var monthlyText by remember(selectedChild.id, summary?.rule?.monthly_limit_inr) {
        mutableStateOf((summary?.rule?.monthly_limit_inr ?: 0).toString())
    }
    var blockGamePacks by remember(selectedChild.id, summary?.rule?.block_game_packs) {
        mutableStateOf(summary?.rule?.block_game_packs ?: true)
    }

    LaunchedEffect(selectedChild.id, summary?.rule?.updated_at) {
        if (summary != null) {
            mode = summary.rule.mode
            dailyText = summary.rule.daily_limit_inr.toString()
            monthlyText = summary.rule.monthly_limit_inr.toString()
            blockGamePacks = summary.rule.block_game_packs
        }
    }

    GuardianCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Payment & Game-Pack Limits", style = MaterialTheme.typography.titleSmall)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    "BLOCKED" to "Blocked",
                    "APPROVAL_REQUIRED" to "Ask Parent",
                    "ALLOWANCE_LIMITED" to "Allowance",
                ).forEach { (value, label) ->
                    FilterChip(
                        selected = mode == value,
                        onClick = { mode = value },
                        label = { Text(label) },
                    )
                }
            }
            if (mode == "ALLOWANCE_LIMITED") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = dailyText,
                        onValueChange = { dailyText = it.filter(Char::isDigit).take(6) },
                        label = { Text("Daily (\u20B9)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = monthlyText,
                        onValueChange = { monthlyText = it.filter(Char::isDigit).take(6) },
                        label = { Text("Monthly (\u20B9)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                }
                if (summary != null && summary.rule.daily_limit_inr > 0) {
                    val dailyProgress = (summary.spent_today_inr.toFloat() / summary.rule.daily_limit_inr)
                        .coerceIn(0f, 1f)
                    Text(
                        "Today: \u20B9${summary.spent_today_inr} / \u20B9${summary.rule.daily_limit_inr}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LinearProgressIndicator(
                        progress = { dailyProgress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (summary != null && summary.rule.monthly_limit_inr > 0) {
                    val monthlyProgress = (summary.spent_month_inr.toFloat() / summary.rule.monthly_limit_inr)
                        .coerceIn(0f, 1f)
                    Text(
                        "This month: \u20B9${summary.spent_month_inr} / \u20B9${summary.rule.monthly_limit_inr}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LinearProgressIndicator(
                        progress = { monthlyProgress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "Pause Play Store game packs",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = blockGamePacks,
                    onCheckedChange = { blockGamePacks = it },
                )
            }
            Button(
                onClick = {
                    val daily = dailyText.toIntOrNull() ?: 0
                    val monthly = monthlyText.toIntOrNull() ?: 0
                    viewModel.updateChildPaymentLimits(
                        childUserId = selectedChild.id,
                        mode = mode,
                        dailyLimitInr = daily,
                        monthlyLimitInr = monthly,
                        blockGamePacks = blockGamePacks,
                    )
                },
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Save Payment Rule")
            }

            val attempts = summary?.events
                .orEmpty()
                .filter { it.event_type == "PURCHASE_ATTEMPT" }
            var showAllAttempts by rememberSaveable(selectedChild.id) { mutableStateOf(false) }
            if (attempts.isNotEmpty()) {
                val visibleAttempts = if (showAllAttempts) attempts else attempts.take(2)
                Text("Recent purchase attempts", style = MaterialTheme.typography.labelLarge)
                visibleAttempts.forEach { ev ->
                    PaymentAttemptRow(
                        event = ev,
                        enabled = !state.busy && ev.status == "ALERTED",
                        onApprove = { viewModel.decidePaymentEvent(ev.id, "APPROVED") },
                        onDeny = { viewModel.decidePaymentEvent(ev.id, "DENIED") },
                    )
                }
                if (attempts.size > 2) {
                    TextButton(
                        onClick = { showAllAttempts = !showAllAttempts },
                    ) {
                        Text(
                            if (showAllAttempts) {
                                "Show less"
                            } else {
                                "Show all (${attempts.size})"
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PaymentAttemptRow(
    event: PaymentEventDto,
    enabled: Boolean,
    onApprove: () -> Unit,
    onDeny: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val amountLabel = event.amount_inr?.let { " · \u20B9$it" } ?: ""
        Text(
            "${event.source_app}$amountLabel · ${event.status}",
            style = MaterialTheme.typography.bodySmall,
        )
        if (!event.note.isNullOrBlank()) {
            Text(
                event.note,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (enabled) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onApprove) { Text("Approve") }
                OutlinedButton(onClick = onDeny) { Text("Deny") }
            }
        }
    }
}

@Composable
fun ChildPaymentAllowanceCard(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
) {
    val summary = state.childPaymentSummary
    var showLogDialog by remember { mutableStateOf(false) }
    var amountText by remember { mutableStateOf("") }
    var noteText by remember { mutableStateOf("") }

    GuardianCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Spending & Allowance", style = MaterialTheme.typography.titleMedium)
            val ruleLabel = when (summary?.rule?.mode) {
                "BLOCKED" -> "Payments paused by family rule."
                "ALLOWANCE_LIMITED" -> "Allowance limit active."
                else -> "Parent approval required for purchases."
            }
            Text(
                ruleLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (summary != null && summary.rule.mode == "ALLOWANCE_LIMITED") {
                if (summary.rule.daily_limit_inr > 0) {
                    Text(
                        "Daily left: \u20B9${summary.remaining_today_inr} of \u20B9${summary.rule.daily_limit_inr}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (summary.rule.monthly_limit_inr > 0) {
                    Text(
                        "Monthly left: \u20B9${summary.remaining_month_inr} of \u20B9${summary.rule.monthly_limit_inr}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            OutlinedButton(
                onClick = { showLogDialog = true },
                enabled = !state.busy,
            ) {
                Text("Log a Spend")
            }
        }
    }

    if (showLogDialog) {
        AlertDialog(
            onDismissRequest = { showLogDialog = false },
            title = { Text("Log a Spend") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { amountText = it.filter(Char::isDigit).take(6) },
                        label = { Text("Amount (\u20B9)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { noteText = it.take(160) },
                        label = { Text("Short note (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val amount = amountText.toIntOrNull() ?: return@Button
                        if (amount in 1..100_000) {
                            viewModel.logChildSpend(
                                amountInr = amount,
                                note = noteText.trim().ifBlank { null },
                            )
                            amountText = ""
                            noteText = ""
                            showLogDialog = false
                        }
                    },
                    enabled = (amountText.toIntOrNull() ?: 0) in 1..100_000,
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}
