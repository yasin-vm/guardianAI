package com.guardianai.app.ui

import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.guardianai.app.GuardianApplication
import com.guardianai.app.data.PaymentAttemptRequest
import com.guardianai.app.data.PaymentGuard
import com.guardianai.app.data.PaymentGuardStore
import com.guardianai.app.ui.theme.GuardianTheme
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Calm cool-off screen shown when a payment or game-pack checkout screen is paused.
 */
class PaymentGuardActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val sourceApp = intent.getStringExtra(EXTRA_SOURCE_APP).orEmpty().ifBlank { "Payment app" }
        val mode = intent.getStringExtra(EXTRA_MODE).orEmpty().ifBlank { "APPROVAL_REQUIRED" }
        val limitReached = intent.getBooleanExtra(EXTRA_LIMIT_REACHED, false)
        if (PaymentGuardStore.isTemporarilyApproved(this, sourceApp)) {
            returnToApprovedApp(sourceApp)
            return
        }
        lifecycleScope.launch {
            PaymentGuardStore.approvalFlow.collect { approvedPackage ->
                if (approvedPackage == sourceApp) returnToApprovedApp(sourceApp)
            }
        }

        setContent {
            GuardianTheme {
                val scope = rememberCoroutineScope()
                var askSent by remember { mutableStateOf(false) }
                PaymentGuardScreen(
                    sourceApp = sourceApp,
                    mode = mode,
                    limitReached = limitReached,
                    askSent = askSent,
                    onAskParent = {
                        askSent = true
                        scope.launch {
                            val app = application as? GuardianApplication ?: return@launch
                            withContext(Dispatchers.IO) {
                                runCatching {
                                    app.container.api.reportPaymentAttempt(
                                        PaymentAttemptRequest(
                                            source_app = sourceApp,
                                            note = "Child asked parent for approval",
                                        ),
                                    )
                                }.onFailure { error ->
                                    Log.w(
                                        "GuardianPayment",
                                        "Ask parent report failed: ${error.javaClass.simpleName}: ${error.message}",
                                    )
                                }
                            }
                        }
                    },
                    onGoBack = {
                        startActivity(
                            Intent(Intent.ACTION_MAIN)
                                .addCategory(Intent.CATEGORY_HOME)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                        finish()
                    },
                )
            }
        }
    }

    private fun returnToApprovedApp(packageName: String) {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(launchIntent)
        } else {
            moveTaskToBack(true)
        }
        finish()
    }

    companion object {
        const val EXTRA_SOURCE_APP = "extra_payment_source_app"
        const val EXTRA_MODE = "extra_payment_mode"
        const val EXTRA_LIMIT_REACHED = "extra_payment_limit_reached"
    }
}

@Composable
private fun PaymentGuardScreen(
    sourceApp: String,
    mode: String,
    limitReached: Boolean,
    askSent: Boolean,
    onAskParent: () -> Unit,
    onGoBack: () -> Unit,
) {
    val title = when {
        limitReached -> "Allowance limit reached"
        mode == "BLOCKED" -> "Purchase paused"
        else -> "Parent approval needed"
    }
    val subtitle = when {
        limitReached -> "You have reached your agreed spending limit for now."
        sourceApp == PaymentGuard.PLAY_STORE_PACKAGE ->
            "Game packs and in-app purchases need a quick check with your parent."
        mode == "BLOCKED" ->
            "Payments are paused for your account. Check with your parent if you need something."
        else -> "Please ask your parent before completing a payment."
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(48.dp),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Text(
                text = "App: $sourceApp",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = onAskParent,
                enabled = !askSent,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (askSent) "Parent notified" else "Ask Parent")
            }
            OutlinedButton(
                onClick = onGoBack,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Go Back")
            }
        }
    }
}
