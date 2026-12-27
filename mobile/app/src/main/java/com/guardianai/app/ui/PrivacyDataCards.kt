package com.guardianai.app.ui

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.guardianai.app.data.AutonomyScoreDto
import com.guardianai.app.ui.theme.GuardianCard
import com.guardianai.app.ui.theme.GuardianPalette
import com.guardianai.app.ui.theme.StatusPill

internal fun autonomyTierLabel(tier: String): String = when (tier.uppercase()) {
    "TRUSTED" -> "Trusted"
    "STEADY" -> "Steady"
    else -> "Building"
}

@Composable
fun ChildMyDataPrivacyCard(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
) {
    val context = LocalContext.current
    var showDeleteConfirm by rememberSaveable { mutableStateOf(false) }

    GuardianCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("My Data & Privacy", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "You can export a copy of your own GuardianAI data or delete your usage, location, and alert history anytime.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = {
                    viewModel.exportMyData { jsonPayload ->
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "application/json"
                            putExtra(Intent.EXTRA_SUBJECT, "GuardianAI My Data Export")
                            putExtra(Intent.EXTRA_TEXT, jsonPayload)
                        }
                        context.startActivity(
                            Intent.createChooser(shareIntent, "Share my GuardianAI data"),
                        )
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

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { if (!state.busy) showDeleteConfirm = false },
            title = { Text("Delete your history?") },
            text = {
                Text(
                    "This removes your usage logs, daily unlock stats, location history, and flagged notifications. Your account, family rules, SOS safety records, and audit log stay intact.",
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
                    "Complete focus sessions and family goals to build your trust score.",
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
