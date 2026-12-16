package com.guardianai.app.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.guardianai.app.data.PolicyBlockReason
import com.guardianai.app.ui.theme.GuardianCard
import com.guardianai.app.ui.theme.GuardianTheme

class BlockedAppActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showBlockedScreen(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        showBlockedScreen(intent)
    }

    private fun showBlockedScreen(sourceIntent: Intent) {
        val reason = sourceIntent.getStringExtra(EXTRA_REASON)
            ?.let { value -> PolicyBlockReason.entries.firstOrNull { it.name == value } }
            ?: PolicyBlockReason.APP_BLOCKED
        val appName = sourceIntent.getStringExtra(EXTRA_APP_NAME).orEmpty()
        setContent {
            GuardianTheme {
                BackHandler(onBack = ::returnToHome)
                BlockedAppScreen(
                    reason = reason,
                    appName = appName,
                    onBackToHome = ::returnToHome,
                )
            }
        }
    }

    private fun returnToHome() {
        startActivity(
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        finish()
    }

    companion object {
        const val EXTRA_REASON = "policy_block_reason"
        const val EXTRA_APP_NAME = "policy_app_name"
    }
}

@Composable
private fun BlockedAppScreen(
    reason: PolicyBlockReason,
    appName: String,
    onBackToHome: () -> Unit,
) {
    val title = when (reason) {
        PolicyBlockReason.APP_BLOCKED -> "App Restricted"
        PolicyBlockReason.TIME_LIMIT_REACHED -> "Time Limit Reached"
    }
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            GuardianCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        if (appName.isBlank()) {
                            "This app is currently unavailable under your family rules."
                        } else {
                            "$appName is currently unavailable under your family rules."
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(onClick = onBackToHome, modifier = Modifier.fillMaxWidth()) {
                        Text("Back to Home")
                    }
                }
            }
        }
    }
}
