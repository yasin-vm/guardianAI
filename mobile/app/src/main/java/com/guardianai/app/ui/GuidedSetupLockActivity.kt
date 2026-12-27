package com.guardianai.app.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.guardianai.app.data.GuidedSetupLockStore
import com.guardianai.app.ui.theme.GuardianCard
import com.guardianai.app.ui.theme.GuardianTheme

/**
 * Calm, respectful full-screen prompt shown when Guided Setup Lock is ON and
 * required Android OS permissions are missing. Never forces privacy consent ON
 * and never blocks Phone, Emergency, SOS, or Settings.
 */
class GuidedSetupLockActivity : ComponentActivity() {
    private var missingPermissions by mutableStateOf(emptyList<String>())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        missingPermissions = GuidedSetupLockStore.missingOsPermissions(this)
        setContent {
            GuardianTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    GuidedSetupLockScreen(
                        missingPermissions = missingPermissions,
                        onBackToGuardian = {
                            startActivity(
                                Intent(this, MainActivity::class.java).addFlags(
                                    Intent.FLAG_ACTIVITY_NEW_TASK or
                                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                                ),
                            )
                            finish()
                        },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        missingPermissions = GuidedSetupLockStore.missingOsPermissions(this)
        if (missingPermissions.isEmpty()) {
            finish()
        }
    }
}

@Composable
private fun GuidedSetupLockScreen(
    missingPermissions: List<String>,
    onBackToGuardian: () -> Unit,
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Text(
            text = "Safety Setup Needed",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "Turn on these Android permissions so GuardianAI can keep working reliably. Data-sharing privacy toggles remain your choice.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        missingPermissions.forEach { permission ->
            GuardianCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = permission,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = permissionHint(permission),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Button(
                        onClick = { openPermissionSettings(context, permission) },
                    ) {
                        Text("Turn On")
                    }
                }
            }
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Text(
                text = "Phone calls, Emergency dialer, SOS, and Settings are always available.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(12.dp),
            )
        }
        OutlinedButton(
            onClick = onBackToGuardian,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Back to GuardianAI")
        }
    }
}

private fun permissionHint(permission: String): String = when (permission) {
    GuidedSetupLockStore.PERM_USAGE_ACCESS -> "Used to check which app is open."
    GuidedSetupLockStore.PERM_NOTIFICATION_LISTENER -> "Used for optional safety checks."
    GuidedSetupLockStore.PERM_LOCATION -> "Used for family safety zones & SOS."
    GuidedSetupLockStore.PERM_NOTIFICATIONS -> "Used for important alerts & reminders."
    else -> "Required for GuardianAI setup."
}

private fun openPermissionSettings(context: Context, permission: String) {
    val intent = when (permission) {
        GuidedSetupLockStore.PERM_USAGE_ACCESS -> Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        GuidedSetupLockStore.PERM_NOTIFICATION_LISTENER ->
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        else -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.fromParts("package", context.packageName, null))
    }
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(Uri.fromParts("package", context.packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (_: ActivityNotFoundException) {
            // No handler available on this device build.
        }
    }
}
