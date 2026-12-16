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
import android.os.SystemClock
import java.util.concurrent.ConcurrentHashMap

class GuardianAccessibilityService : AccessibilityService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lastEventAt = ConcurrentHashMap<String, Long>()
    private val restrictedPackages = ConcurrentHashMap.newKeySet<String>()

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val targetPackage = event?.packageName?.toString()?.takeIf(String::isNotBlank) ?: return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) {
            return
        }
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            lastKnownForegroundPackage = targetPackage
        }
        if (targetPackage == "com.android.systemui" || targetPackage == packageName) return
        val now = SystemClock.elapsedRealtime()
        val previous = lastEventAt.put(targetPackage, now)
        if (targetPackage !in restrictedPackages && previous != null && now - previous < EVENT_DEBOUNCE_MS) return
        serviceScope.launch { enforcePolicy(targetPackage) }
    }

    private suspend fun enforcePolicy(targetPackage: String) {
        if (lastKnownForegroundPackage != targetPackage) return
        val database = (application as com.guardianai.app.GuardianApplication)
            .container.database
        val childUserId = (application as com.guardianai.app.GuardianApplication)
            .container.tokenStore.currentSession()?.userId ?: return
        val dao = database.telemetryDao()
        val policy = dao.getPolicy(childUserId, targetPackage)
        val liveTodayMinutes = if (policy?.timeLimitMins != null && !policy.isBlocked) {
            UsageCollector.todayMinutesForPackage(this, targetPackage)
        } else 0
        val familyRules = FamilyRuleCache.decodeFailClosed(dao.getFamilyRules(childUserId)) {
            Log.e(TAG, "Cached family rules are corrupted; applying emergency-only fallback.")
        }
        val reason = AppPolicyEnforcement.reason(
            policy = policy,
            todayMinutes = liveTodayMinutes,
            packageName = targetPackage,
            familyRules = familyRules,
            homePackageName = UsageCollector.homeLauncherPackage(this),
        )
        if (reason == null) {
            restrictedPackages.remove(targetPackage)
            return
        }
        if (lastKnownForegroundPackage != targetPackage) return
        restrictedPackages.add(targetPackage)
        val intent = Intent(this, BlockedAppActivity::class.java)
            .putExtra(BlockedAppActivity.EXTRA_REASON, reason.name)
            .putExtra(BlockedAppActivity.EXTRA_PACKAGE_NAME, targetPackage)
            .putExtra(
                BlockedAppActivity.EXTRA_APP_NAME,
                policy?.appName ?: targetPackage,
            )
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        startActivity(intent)
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val TAG = "GuardianAccessibility"
        const val EVENT_DEBOUNCE_MS = 1_000L
        @Volatile
        var lastKnownForegroundPackage: String? = null
            private set
    }
}
