package com.guardianai.app.ui

import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.guardianai.app.data.PolicyBlockReason
import com.guardianai.app.GuardianApplication
import com.guardianai.app.data.ExtraTimeRequest
import com.guardianai.app.data.UserRole
import com.guardianai.app.ui.theme.GuardianCard
import com.guardianai.app.ui.theme.GuardianTheme
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import com.guardianai.app.data.AppPolicyEnforcement
import com.guardianai.app.data.FamilyRuleCache
import com.guardianai.app.data.CachedFamilyRulesEntity
import com.guardianai.app.data.CachedPolicyEntity
import com.guardianai.app.data.UsageCollector
import com.guardianai.app.sync.BLOCK_SCREEN_POLICY_SYNC_INTERVAL_MS
import com.guardianai.app.sync.syncChildPoliciesToCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class BlockedAppActivity : ComponentActivity() {
    private var policyMonitorJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showBlockedScreen(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        showBlockedScreen(intent)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            startPolicyMonitor()
        }
    }

    override fun onResume() {
        super.onResume()
        startPolicyMonitor()
    }

    override fun onPause() {
        policyMonitorJob?.cancel()
        policyMonitorJob = null
        super.onPause()
    }

    private fun startPolicyMonitor() {
        policyMonitorJob?.cancel()
        policyMonitorJob = lifecycleScope.launch(Dispatchers.IO) {
            val container = (application as GuardianApplication).container
            val session = container.tokenStore.currentSession()
                ?.takeIf { it.role == UserRole.CHILD } ?: return@launch
            val packageName = intent.getStringExtra(EXTRA_PACKAGE_NAME)
                ?.takeIf(String::isNotBlank) ?: return@launch
            val dao = container.database.telemetryDao()

            val roomObserver = launch {
                combine(
                    dao.observePolicies(session.userId),
                    dao.observeFamilyRules(session.userId),
                ) { policies, familyRules -> policies to familyRules }
                    .collect { (policies, familyRules) ->
                        if (shouldDismissBlock(packageName, policies, familyRules)) {
                            withContext(Dispatchers.Main) { finish() }
                        }
                    }
            }

            try {
                while (isActive && !isFinishing) {
                    try {
                        syncChildPoliciesToCache(container.api, dao, session.userId)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        Log.w(TAG, "Block screen policy refresh failed.")
                    }
                    val policies = dao.activePolicies(session.userId)
                    val familyRules = dao.getFamilyRules(session.userId)
                    if (shouldDismissBlock(packageName, policies, familyRules)) {
                        withContext(Dispatchers.Main) { finish() }
                        break
                    }
                    delay(BLOCK_SCREEN_POLICY_SYNC_INTERVAL_MS)
                }
            } finally {
                roomObserver.cancel()
            }
        }
    }

    private suspend fun shouldDismissBlock(
        packageName: String,
        policies: List<CachedPolicyEntity>,
        cachedFamilyRules: CachedFamilyRulesEntity?,
    ): Boolean {
        val policy = policies.firstOrNull { it.packageName == packageName }
        val minutes = if (policy?.timeLimitMins != null && !policy.isBlocked) {
            UsageCollector.todayMinutesForPackage(this, packageName)
        } else 0
        val familyRules = FamilyRuleCache.decodeFailClosed(cachedFamilyRules) {
            Log.e(TAG, "Cached family rules are corrupted; retaining fail-closed enforcement.")
        }
        return AppPolicyEnforcement.reason(
            policy = policy,
            todayMinutes = minutes,
            packageName = packageName,
            familyRules = familyRules,
            homePackageName = UsageCollector.homeLauncherPackage(this),
        ) == null
    }

    private fun showBlockedScreen(sourceIntent: Intent) {
        val reason = sourceIntent.getStringExtra(EXTRA_REASON)
            ?.let { value -> PolicyBlockReason.entries.firstOrNull { it.name == value } }
            ?: PolicyBlockReason.APP_BLOCKED
        val appName = sourceIntent.getStringExtra(EXTRA_APP_NAME).orEmpty()
        val packageName = sourceIntent.getStringExtra(EXTRA_PACKAGE_NAME).orEmpty()
        setContent {
            GuardianTheme {
                BackHandler(onBack = ::returnToHome)
                BlockedAppScreen(
                    reason = reason,
                    appName = appName,
                    onBackToHome = ::returnToHome,
                    onRequestExtraTime = { minutes, requestReason, onResult ->
                        requestExtraTime(
                            appName,
                            packageName,
                            minutes,
                            requestReason,
                            onResult,
                        )
                    },
                )
            }
        }
    }

    private fun requestExtraTime(
        appName: String,
        packageName: String,
        minutes: Int,
        reason: String,
        onResult: (String) -> Unit,
    ) {
        lifecycleScope.launch {
            try {
                val container = (application as GuardianApplication).container
                val session = container.tokenStore.currentSession()
                if (session?.role != UserRole.CHILD || packageName.isBlank()) {
                    onResult("This device is not ready to send a request.")
                    return@launch
                }
                val response = container.api.requestExtraTime(
                    ExtraTimeRequest(
                        app_name = appName,
                        package_name = packageName,
                        requested_mins = minutes,
                        reason = reason.trim().takeIf(String::isNotEmpty),
                    ),
                )
                onResult(response.message ?: "Request sent to your parent.")
            } catch (_: Exception) {
                onResult("Could not send the request. Check your connection and try again.")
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
        private const val TAG = "GuardianBlockedActivity"
        const val EXTRA_REASON = "policy_block_reason"
        const val EXTRA_APP_NAME = "policy_app_name"
        const val EXTRA_PACKAGE_NAME = "policy_package_name"
    }
}

@Composable
private fun BlockedAppScreen(
    reason: PolicyBlockReason,
    appName: String,
    onBackToHome: () -> Unit,
    onRequestExtraTime: (Int, String, (String) -> Unit) -> Unit,
) {
    var requestReason by remember(reason, appName) { mutableStateOf("") }
    var requestMessage by remember(reason, appName) { mutableStateOf<String?>(null) }
    var submitting by remember(reason, appName) { mutableStateOf(false) }
    val title = when (reason) {
        PolicyBlockReason.APP_BLOCKED -> "App Restricted"
        PolicyBlockReason.TIME_LIMIT_REACHED -> "Time Limit Reached"
        PolicyBlockReason.SCHEDULE -> "Scheduled Break"
        PolicyBlockReason.INSTANT_LOCK -> "Device Paused"
    }
    val message = when {
        reason == PolicyBlockReason.INSTANT_LOCK ->
            "Your device is paused by your parent. Phone and emergency calls remain available until your parent unpauses it."
        appName.isBlank() ->
            "This app is currently unavailable under your family rules."
        else ->
            "$appName is currently unavailable under your family rules."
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
                        message,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (reason != PolicyBlockReason.INSTANT_LOCK) {
                        Text(
                            "Ask your parent for more time",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        OutlinedTextField(
                            value = requestReason,
                            onValueChange = { requestReason = it.take(200) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Reason (optional)") },
                            maxLines = 3,
                            enabled = !submitting,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = {
                                    submitting = true
                                    requestMessage = null
                                    onRequestExtraTime(15, requestReason) {
                                        requestMessage = it
                                        submitting = false
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                enabled = !submitting,
                            ) {
                                Text("+15 min")
                            }
                            Button(
                                onClick = {
                                    submitting = true
                                    requestMessage = null
                                    onRequestExtraTime(30, requestReason) {
                                        requestMessage = it
                                        submitting = false
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                enabled = !submitting,
                            ) {
                                Text("+30 min")
                            }
                        }
                        requestMessage?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    Button(onClick = onBackToHome, modifier = Modifier.fillMaxWidth()) {
                        Text("Back to Home")
                    }
                }
            }
        }
    }
}
