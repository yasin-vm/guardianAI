package com.guardianai.app.data

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import com.guardianai.app.GuardianApplication
import com.guardianai.app.ui.BlockedAppActivity
import com.guardianai.app.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class GuardianAccessibilityService : AccessibilityService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lastEventAt = ConcurrentHashMap<String, Long>()
    private val restrictedPackages = ConcurrentHashMap.newKeySet<String>()
    private var ruleObserverJob: Job? = null
    private var observedChildUserId: Int? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.d(BLOCK_LOG_TAG, "AccessibilityService connected; starting rule observer.")
        ensureRuleObserver()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) {
            return
        }

        ensureRuleObserver()

        val rawPackage = event.packageName?.toString()?.takeIf(String::isNotBlank)
            ?: rootInActiveWindow?.packageName?.toString()?.takeIf(String::isNotBlank)
            ?: return

        if (rawPackage == "com.android.systemui" || rawPackage in imePackages()) {
            return
        }

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            lastKnownForegroundPackage == null
        ) {
            lastKnownForegroundPackage = rawPackage
        }

        if (rawPackage == packageName) return

        val now = SystemClock.elapsedRealtime()
        val childUserId = (application as GuardianApplication).container.tokenStore.currentSession()
            ?.takeIf { it.role == UserRole.CHILD }?.userId
        if (childUserId != null) {
            val focusEndsAt = FocusSessionStore.activeEndsAtMillis(this, childUserId)
            if (focusEndsAt != null && !FocusSessionStore.isFocusExemptPackage(rawPackage, packageName)) {
                val lastRedirect = lastFocusRedirectAt
                if (now - lastRedirect >= FOCUS_REDIRECT_DEBOUNCE_MS) {
                    lastFocusRedirectAt = now
                    Log.d(
                        BLOCK_LOG_TAG,
                        "Focus Mode active; redirecting pkg=$rawPackage back to GuardianAI (endsAt=$focusEndsAt)",
                    )
                    val focusIntent = Intent(this, MainActivity::class.java)
                        .putExtra(MainActivity.EXTRA_OPEN_FOCUS_MODE, true)
                        .addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT,
                        )
                    startActivity(focusIntent)
                }
                return
            }
        }

        val previous = lastEventAt.put(rawPackage, now)
        if (rawPackage !in restrictedPackages &&
            previous != null &&
            now - previous < EVENT_DEBOUNCE_MS
        ) {
            return
        }
        Log.d(
            BLOCK_LOG_TAG,
            "onAccessibilityEvent type=${event.eventType} pkg=$rawPackage fg=$lastKnownForegroundPackage",
        )
        serviceScope.launch { enforcePolicy(rawPackage) }
    }

    private fun ensureRuleObserver() {
        val session = (application as GuardianApplication).container.tokenStore.currentSession()
        val childUserId = session?.takeIf { it.role == UserRole.CHILD }?.userId ?: return
        if (observedChildUserId == childUserId && ruleObserverJob?.isActive == true) return
        observedChildUserId = childUserId
        ruleObserverJob?.cancel()
        val dao = (application as GuardianApplication).container.database.telemetryDao()
        ruleObserverJob = serviceScope.launch {
            combine(
                dao.observePolicies(childUserId),
                dao.observeFamilyRules(childUserId),
            ) { _, _ -> Unit }.collect {
                val activePkg = lastKnownForegroundPackage
                    ?: UsageCollector.foregroundPackage(this@GuardianAccessibilityService)
                if (!activePkg.isNullOrBlank() &&
                    activePkg != packageName &&
                    activePkg != "com.android.systemui"
                ) {
                    Log.d(BLOCK_LOG_TAG, "Room policy/rule change; re-evaluating pkg=$activePkg")
                    enforcePolicy(activePkg)
                }
            }
        }
    }

    private suspend fun enforcePolicy(targetPackage: String) {
        if (targetPackage == packageName || targetPackage == "com.android.systemui") return
        val currentFg = lastKnownForegroundPackage
        if (currentFg != null && currentFg != targetPackage) {
            Log.d(
                BLOCK_LOG_TAG,
                "Skipping stale evaluation for pkg=$targetPackage (currentFg=$currentFg)",
            )
            return
        }
        val container = (application as GuardianApplication).container
        val childUserId = container.tokenStore.currentSession()
            ?.takeIf { it.role == UserRole.CHILD }?.userId ?: return
        val focusEndsAt = FocusSessionStore.activeEndsAtMillis(this, childUserId)
        if (focusEndsAt != null && !FocusSessionStore.isFocusExemptPackage(targetPackage, packageName)) {
            Log.d(
                BLOCK_LOG_TAG,
                "Focus Mode active (observer); redirecting pkg=$targetPackage back to GuardianAI",
            )
            val focusIntent = Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_FOCUS_MODE, true)
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT,
                )
            startActivity(focusIntent)
            return
        }
        val dao = container.database.telemetryDao()
        val policy = dao.getPolicy(childUserId, targetPackage)
        val liveTodayMinutes = if (policy?.timeLimitMins != null && !policy.isBlocked) {
            UsageCollector.todayMinutesForPackage(this, targetPackage)
        } else {
            0
        }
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
        Log.d(
            BLOCK_LOG_TAG,
            "Evaluated pkg=$targetPackage instantLocked=${familyRules.instantLocked} " +
                "blocked=${policy?.isBlocked} limit=${policy?.timeLimitMins} " +
                "todayMins=$liveTodayMinutes reason=$reason",
        )
        if (reason == null) {
            restrictedPackages.remove(targetPackage)
            return
        }
        val latestFg = lastKnownForegroundPackage
        if (latestFg != null && latestFg != targetPackage) return
        restrictedPackages.add(targetPackage)
        Log.d(BLOCK_LOG_TAG, "Triggering block screen for pkg=$targetPackage reason=$reason")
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

    private fun imePackages(): Set<String> = try {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.enabledInputMethodList?.map { it.packageName }.orEmpty().toSet()
    } catch (_: Exception) {
        emptySet()
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        ruleObserverJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val TAG = "GuardianAccessibility"
        private const val BLOCK_LOG_TAG = "GuardianBlock"
        const val EVENT_DEBOUNCE_MS = 1_000L
        private const val FOCUS_REDIRECT_DEBOUNCE_MS = 400L

        @Volatile
        private var lastFocusRedirectAt: Long = 0L

        @Volatile
        var lastKnownForegroundPackage: String? = null
            private set
    }
}
