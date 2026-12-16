package com.guardianai.app.data

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import com.guardianai.app.ui.BlockedAppActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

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
        val policy = dao.getPolicy(childUserId, targetPackage)
        val liveTodayMinutes = UsageCollector.todayMinutesForPackage(this, targetPackage)
        val familyRules = FamilyRuleCache.decodeFailClosed(dao.getFamilyRules(childUserId)) {
            Log.e(TAG, "Cached family rules are corrupted; applying emergency-only fallback.")
        }
        val reason = AppPolicyEnforcement.reason(
            policy = policy,
            todayMinutes = liveTodayMinutes,
            packageName = targetPackage,
            familyRules = familyRules,
            homePackageName = UsageCollector.homeLauncherPackage(this),
        ) ?: return
        val intent = Intent(this, BlockedAppActivity::class.java)
            .putExtra(BlockedAppActivity.EXTRA_REASON, reason.name)
            .putExtra(BlockedAppActivity.EXTRA_PACKAGE_NAME, targetPackage)
            .putExtra(
                BlockedAppActivity.EXTRA_APP_NAME,
                policy?.appName ?: targetPackage,
            )
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        startActivity(intent)
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "GuardianAccessibility"
    }
}
