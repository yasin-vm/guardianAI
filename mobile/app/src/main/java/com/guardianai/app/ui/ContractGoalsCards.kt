package com.guardianai.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.guardianai.app.data.WeeklyGoalDto
import com.guardianai.app.ui.theme.GuardianCard
import com.guardianai.app.ui.theme.GuardianPalette
import com.guardianai.app.ui.theme.StatusPill

internal fun weeklyGoalLabel(goalType: String): String = when (goalType.uppercase()) {
    "FOCUS_MINUTES" -> "Focus minutes"
    "COMPLETED_SESSIONS" -> "Completed sessions"
    else -> goalType
}

internal fun weeklyGoalUnit(goalType: String): String = when (goalType.uppercase()) {
    "FOCUS_MINUTES" -> "min"
    "COMPLETED_SESSIONS" -> "sessions"
    else -> ""
}

@Composable
private fun WeeklyGoalProgressRow(
    goal: WeeklyGoalDto,
    onDelete: (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    val unit = weeklyGoalUnit(goal.goal_type)
    val fraction = (goal.progress_percent.coerceIn(0, 100)) / 100f
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = weeklyGoalLabel(goal.goal_type),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                StatusPill(
                    label = if (goal.completed) "Goal Met" else "${goal.progress_percent}%",
                    active = goal.completed,
                )
            }
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth(),
                color = if (goal.completed) GuardianPalette.Teal else MaterialTheme.colorScheme.primary,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${goal.current_value} / ${goal.target_value} $unit this week".trim(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (onDelete != null) {
                    TextButton(onClick = onDelete, enabled = enabled) {
                        Text("Remove")
                    }
                }
            }
        }
    }
}

@Composable
fun ChildContractAndGoalsCard(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
) {
    val goals = state.weeklyGoals
    val rules = state.contractRules

    GuardianCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Weekly Goals", style = MaterialTheme.typography.titleMedium)
            if (goals.isEmpty()) {
                Text(
                    "No weekly focus goals set yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                goals.forEach { goal ->
                    WeeklyGoalProgressRow(goal = goal)
                }
            }

            Text("Family Digital Contract", style = MaterialTheme.typography.titleMedium)
            if (rules.isEmpty()) {
                Text(
                    "No family agreement rules added yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                rules.forEach { rule ->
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
                                Text(
                                    rule.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                rule.description?.takeIf(String::isNotBlank)?.let {
                                    Text(
                                        it,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    if (rule.agreed_by_child) "Acknowledged" else "Tap to agree",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (rule.agreed_by_child) {
                                        GuardianPalette.Teal
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                            Switch(
                                checked = rule.agreed_by_child,
                                onCheckedChange = { agreed ->
                                    viewModel.acknowledgeContractRule(rule.id, agreed)
                                },
                                enabled = !state.busy,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ParentContractAndGoalsCard(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
) {
    val child = state.selectedChild ?: return
    var showAddRule by rememberSaveable(child.id) { mutableStateOf(false) }
    var ruleTitle by rememberSaveable(child.id) { mutableStateOf("") }
    var ruleDescription by rememberSaveable(child.id) { mutableStateOf("") }
    var ruleError by rememberSaveable(child.id) { mutableStateOf<String?>(null) }

    var showAddGoal by rememberSaveable(child.id) { mutableStateOf(false) }
    var goalType by rememberSaveable(child.id) { mutableStateOf("FOCUS_MINUTES") }
    var targetText by rememberSaveable(child.id) { mutableStateOf("120") }
    var goalError by rememberSaveable(child.id) { mutableStateOf<String?>(null) }

    GuardianCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Weekly Goals", style = MaterialTheme.typography.titleMedium)
            if (state.weeklyGoals.isEmpty()) {
                Text(
                    "Set a weekly focus target for ${child.name}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                state.weeklyGoals.forEach { goal ->
                    WeeklyGoalProgressRow(
                        goal = goal,
                        onDelete = { viewModel.deleteWeeklyGoal(goal.id) },
                        enabled = !state.busy,
                    )
                }
            }

            if (!showAddGoal) {
                OutlinedButton(
                    onClick = {
                        goalError = null
                        showAddGoal = true
                    },
                    enabled = !state.busy,
                ) {
                    Text("+ Set Weekly Goal")
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = goalType == "FOCUS_MINUTES",
                        onClick = {
                            goalType = "FOCUS_MINUTES"
                            if (targetText == "5") targetText = "120"
                        },
                        label = { Text("Focus min") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = GuardianPalette.Teal.copy(alpha = 0.16f),
                            selectedLabelColor = GuardianPalette.Teal,
                        ),
                    )
                    FilterChip(
                        selected = goalType == "COMPLETED_SESSIONS",
                        onClick = {
                            goalType = "COMPLETED_SESSIONS"
                            if (targetText == "120") targetText = "5"
                        },
                        label = { Text("Sessions") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = GuardianPalette.Teal.copy(alpha = 0.16f),
                            selectedLabelColor = GuardianPalette.Teal,
                        ),
                    )
                }
                OutlinedTextField(
                    value = targetText,
                    onValueChange = {
                        targetText = it.filter(Char::isDigit).take(4)
                        goalError = null
                    },
                    label = {
                        Text(
                            if (goalType == "FOCUS_MINUTES") "Weekly target (minutes)" else "Weekly target (sessions)",
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                goalError?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val target = targetText.toIntOrNull()
                            if (target == null || target !in 1..5000) {
                                goalError = "Enter a target between 1 and 5,000."
                            } else {
                                viewModel.saveWeeklyGoal(goalType, target)
                                goalError = null
                                showAddGoal = false
                            }
                        },
                        enabled = !state.busy,
                    ) {
                        Text("Save Goal")
                    }
                    OutlinedButton(
                        onClick = {
                            goalError = null
                            showAddGoal = false
                        },
                        enabled = !state.busy,
                    ) {
                        Text("Cancel")
                    }
                }
            }

            Text("Family Digital Contract", style = MaterialTheme.typography.titleMedium)
            if (state.contractRules.isEmpty()) {
                Text(
                    "Create shared family expectations that your child can read and agree to.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                state.contractRules.forEach { rule ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        rule.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    rule.description?.takeIf(String::isNotBlank)?.let {
                                        Text(
                                            it,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                Switch(
                                    checked = rule.is_active,
                                    onCheckedChange = { active ->
                                        viewModel.toggleContractRuleActive(rule.id, active)
                                    },
                                    enabled = !state.busy,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                StatusPill(
                                    label = if (rule.agreed_by_child) "Child Agreed" else "Awaiting Agreement",
                                    active = rule.agreed_by_child,
                                )
                                TextButton(
                                    onClick = { viewModel.deleteContractRule(rule.id) },
                                    enabled = !state.busy,
                                ) {
                                    Text("Delete")
                                }
                            }
                        }
                    }
                }
            }

            if (!showAddRule) {
                OutlinedButton(
                    onClick = {
                        ruleError = null
                        showAddRule = true
                    },
                    enabled = !state.busy,
                ) {
                    Text("+ Add Rule")
                }
            } else {
                OutlinedTextField(
                    value = ruleTitle,
                    onValueChange = {
                        ruleTitle = it.take(120)
                        ruleError = null
                    },
                    label = { Text("Rule title (e.g., No phones at dinner)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = ruleDescription,
                    onValueChange = { ruleDescription = it.take(400) },
                    label = { Text("Description (optional)") },
                    modifier = Modifier.fillMaxWidth(),
                )
                ruleError?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val trimmed = ruleTitle.trim()
                            if (trimmed.isEmpty()) {
                                ruleError = "Enter a rule title."
                            } else {
                                viewModel.createContractRule(
                                    title = trimmed,
                                    description = ruleDescription.trim().ifEmpty { null },
                                )
                                ruleTitle = ""
                                ruleDescription = ""
                                ruleError = null
                                showAddRule = false
                            }
                        },
                        enabled = !state.busy,
                    ) {
                        Text("Save Rule")
                    }
                    OutlinedButton(
                        onClick = {
                            ruleError = null
                            showAddRule = false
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
