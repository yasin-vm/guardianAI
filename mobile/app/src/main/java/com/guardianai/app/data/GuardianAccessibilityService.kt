package com.guardianai.app.data

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import com.guardianai.app.ui.BlockedAppActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.time.LocalDate

class GuardianAccessibilityService : AccessibilityService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var foregroundPackage: String? = null

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val targetPackage = event?.packageName?.toString()?.takeIf {
            it.isNotBlank() && it != "com.android.systemui"
        } ?: return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) {
            return
        }
        if (foregroundPackage == targetPackage) return
        foregroundPackage = targetPackage
        if (targetPackage == packageName) return
        serviceScope.launch { enforcePolicy(targetPackage) }
    }

    private suspend fun enforcePolicy(targetPackage: String) {
        val database = (application as com.guardianai.app.GuardianApplication)
            .container.database
        val childUserId = (application as com.guardianai.app.GuardianApplication)
            .container.tokenStore.currentSession()?.userId ?: return
        val dao = database.telemetryDao()
        val policy = dao.getPolicy(childUserId, targetPackage) ?: return
        val today = LocalDate.now().toString()
        val minutes = (dao.getSnapshot(targetPackage, today)?.cumulativeTimeMs ?: 0L)
            .div(60_000L)
            .toInt()
        val reason = AppPolicyEnforcement.reason(policy, minutes) ?: return
        val intent = Intent(this, BlockedAppActivity::class.java)
            .putExtra(BlockedAppActivity.EXTRA_REASON, reason.name)
            .putExtra(BlockedAppActivity.EXTRA_APP_NAME, policy.appName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        startActivity(intent)
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }
}
