package com.guardianai.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.guardianai.app.data.AutonomyScoreDto
import com.guardianai.app.ui.theme.GuardianCard
import com.guardianai.app.ui.theme.GuardianPalette
import com.guardianai.app.ui.theme.StatusPill

import org.json.JSONObject

private const val MAX_INTENT_TEXT_CHARS = 120_000

internal fun formatReadableExportReport(rawJson: String): String {
    return try {
        val root = JSONObject(rawJson)
        val profile = root.optJSONObject("profile")
        val name = profile?.optString("name").orEmpty().ifBlank { "Child" }
        val email = profile?.optString("email").orEmpty()
        val ageGroup = profile?.optString("age_group").orEmpty()
        val exportedAt = root.optString("exported_at").orEmpty().take(19).replace("T", " ")

        val consentsCount = root.optJSONArray("consents")?.length() ?: 0
        val historyCount = root.optJSONArray("consent_history")?.length() ?: 0
        val usageCount = root.optJSONArray("usage_logs")?.length() ?: 0
        val statsCount = root.optJSONArray("device_daily_stats")?.length() ?: 0
        val focusCount = root.optJSONArray("focus_sessions")?.length() ?: 0
        val goalsCount = root.optJSONArray("weekly_goals")?.length() ?: 0
        val locationsCount = root.optJSONArray("location_history")?.length() ?: 0

        buildString {
            appendLine("GuardianAI Personal Data Report")
            appendLine("Exported: $exportedAt UTC")
            appendLine()
            appendLine("Profile")
            appendLine("- Name: $name")
            if (email.isNotBlank()) appendLine("- Email: $email")
            if (ageGroup.isNotBlank()) appendLine("- Age group: $ageGroup")
            appendLine()
            appendLine("Saved Records")
            appendLine("- Privacy permissions: $consentsCount")
            appendLine("- Permission changes: $historyCount")
            appendLine("- App usage entries: $usageCount")
            appendLine("- Daily unlock summaries: $statsCount")
            appendLine("- Focus sessions: $focusCount")
            appendLine("- Weekly goals: $goalsCount")
            appendLine("- Location history entries: $locationsCount")
        }.trim()
    } catch (_: Exception) {
        "GuardianAI Personal Data Report\n\nSummary unavailable. Use Copy Raw JSON to inspect the full export."
    }
}

internal fun autonomyTierLabel(tier: String): String = when (tier.uppercase()) {
    "TRUSTED" -> "Trusted"
    "STEADY" -> "Steady"
    else -> "Building"
}

private fun copyJsonToClipboard(context: Context, json: String): Boolean = try {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    cm?.setPrimaryClip(ClipData.newPlainText("GuardianAI Data Export", json))
    cm != null
} catch (_: Exception) {
    false
}

private fun shareJsonSafely(context: Context, json: String): Boolean = try {
    val safePayload = if (json.length > MAX_INTENT_TEXT_CHARS) {
        json.take(MAX_INTENT_TEXT_CHARS) + "\n... (truncated for sharing; use Copy for full JSON)"
    } else {
        json
    }
    val shareIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "GuardianAI My Data Export")
        putExtra(Intent.EXTRA_TEXT, safePayload)
    }
    val chooser = Intent.createChooser(shareIntent, "Share my GuardianAI data")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(chooser)
    true
} catch (_: Exception) {
    false
}

@Composable
fun ChildMyDataPrivacyCard(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
) {
    val context = LocalContext.current
    var showDeleteConfirm by rememberSaveable { mutableStateOf(false) }
    var exportedJson by rememberSaveable { mutableStateOf<String?>(null) }

    GuardianCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("My Data & Privacy", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "Export a copy or clear your history anytime.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = {
                    viewModel.exportMyData { jsonPayload ->
                        exportedJson = jsonPayload
                    }
                },
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Export My Data")
            }
            OutlinedButton(
                onClick = { showDeleteConfirm = true },
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, GuardianPalette.Error),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = GuardianPalette.Error),
            ) {
                Text("Delete My History")
            }
        }
    }

    exportedJson?.let { json ->
        val readableReport = formatReadableExportReport(json)
        AlertDialog(
            onDismissRequest = { exportedJson = null },
            title = { Text("Your Data Export") },
            text = {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                ) {
                    Text(
                        text = readableReport,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val shared = shareJsonSafely(context, readableReport)
                        if (!shared) {
                            val copied = copyJsonToClipboard(context, readableReport)
                            viewModel.showMessage(
                                if (copied) "Copied report to clipboard." else "Could not open share sheet.",
                            )
                        }
                        exportedJson = null
                    },
                ) {
                    Text("Share Report")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            val copied = copyJsonToClipboard(context, json)
                            viewModel.showMessage(
                                if (copied) "Raw JSON copied to clipboard." else "Could not copy export.",
                            )
                        },
                    ) {
                        Text("Copy Raw JSON")
                    }
                    TextButton(onClick = { exportedJson = null }) {
                        Text("Close")
                    }
                }
            },
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { if (!state.busy) showDeleteConfirm = false },
            title = { Text("Delete your history?") },
            text = {
                Text(
                    "Removes usage logs, stats, location history, and flagged alerts. Account, rules, SOS, and audit log stay intact.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        viewModel.deleteMyHistory()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GuardianPalette.Error,
                        contentColor = Color.White,
                    ),
                ) {
                    Text("Delete History")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
fun AutonomyTrustScoreCard(
    score: AutonomyScoreDto?,
    title: String = "Trust & Autonomy",
    pausedByConsent: Boolean = false,
) {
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
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (!pausedByConsent && score != null) {
                    StatusPill(
                        label = autonomyTierLabel(score.tier),
                        active = score.tier.equals("TRUSTED", ignoreCase = true) ||
                            score.tier.equals("STEADY", ignoreCase = true),
                    )
                } else if (pausedByConsent) {
                    StatusPill(label = "Paused", active = false)
                }
            }
            when {
                pausedByConsent -> Text(
                    "Hidden by child's privacy setting",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                score == null -> Text(
                    "Steady focus and rules build trust over time.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                else -> {
                    Text(
                        text = "${score.score} / 100 · ${autonomyTierLabel(score.tier)}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    LinearProgressIndicator(
                        progress = { (score.score.coerceIn(0, 100)) / 100f },
                        modifier = Modifier.fillMaxWidth(),
                        color = when (score.tier.uppercase()) {
                            "TRUSTED" -> GuardianPalette.Teal
                            "STEADY" -> MaterialTheme.colorScheme.primary
                            else -> Color(0xFFB45309)
                        },
                    )
                    if (score.factors.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            score.factors.forEach { factor ->
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                ) {
                                    Text(
                                        text = "${factor.label} ${factor.points}/${factor.max_points}",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                    if (score.suggested_perk.isNotBlank()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            color = GuardianPalette.Teal.copy(alpha = 0.08f),
                            border = BorderStroke(1.dp, GuardianPalette.Teal.copy(alpha = 0.25f)),
                        ) {
                            Text(
                                text = score.suggested_perk,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
