package com.guardianai.app.data

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.guardianai.app.GuardianApplication
import com.guardianai.app.sync.UsageSyncRepository
import com.guardianai.app.sync.DeviceWatchdog
import com.guardianai.app.ui.BlockedAppActivity
import com.guardianai.app.ui.GuidedSetupLockActivity
import com.guardianai.app.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class GuardianAccessibilityService : AccessibilityService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lastEventAt = ConcurrentHashMap<String, Long>()
    private val restrictedPackages = ConcurrentHashMap.newKeySet<String>()
    private var ruleObserverJob: Job? = null
    private var policySignalJob: Job? = null
    private var activeAppPushJob: Job? = null
    private var observedChildUserId: Int? = null
    @Volatile
    private var lastReportedActivePackage: String? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        DeviceWatchdog.checkNow(applicationContext)
        Log.d(BLOCK_LOG_TAG, "AccessibilityService connected; starting rule observer.")
        ensureRuleObserver()
        ensurePolicySignalObserver()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (!AccessibilityMonitor.isEnabled(applicationContext)) {
            DeviceWatchdog.checkNow(applicationContext)
        }
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val eventPkg = event.packageName?.toString()
        if (eventPkg != null &&
            InChatSafetyScanner.isAllowlistedMessagingApp(eventPkg) &&
            (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
                event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
        ) {
            runCatching {
                InChatSafetyScanner.onAccessibilityEvent(
                    this,
                    { rootInActiveWindow },
                    eventPkg,
                    event.eventType,
                    serviceScope,
                )
            }
        }
        if (eventPkg != null &&
            InScreenMlGuard.isAllowlistedApp(eventPkg) &&
            (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
                event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
        ) {
            runCatching {
                InScreenMlGuard.onAccessibilityEvent(this, { rootInActiveWindow }, eventPkg, event.eventType, serviceScope)
            }
        }
        if (eventPkg != null &&
            SearchSafetyScanner.isAllowlistedSearchApp(eventPkg) &&
            (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
                event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
        ) {
            runCatching {
                SearchSafetyScanner.onAccessibilityEvent(
                    this,
                    { rootInActiveWindow },
                    eventPkg,
                    event.eventType,
                    serviceScope,
                )
            }
        }
        if (eventPkg != null &&
            PaymentGuard.isAllowlistedPaymentApp(eventPkg) &&
            (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
        ) {
            runCatching {
                PaymentGuard.onAccessibilityEvent(
                    this,
                    { rootInActiveWindow },
                    eventPkg,
                    event.eventType,
                    serviceScope,
                )
            }
        }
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

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (!isScreenInteractiveAndUnlocked()) {
                return
            }
        }

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            lastKnownForegroundPackage == null
        ) {
            lastKnownForegroundPackage = rawPackage
        }

        val homePkg = UsageCollector.homeLauncherPackage(this)
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val isRealLaunchableApp = isLaunchableUserApp(rawPackage, homePkg)
            val nextActivePkg = if (isRealLaunchableApp) rawPackage else null
            scheduleActiveAppPush(nextActivePkg)
        }

        if (rawPackage == packageName) return

        val now = SystemClock.elapsedRealtime()
        val childUserId = (application as GuardianApplication).container.tokenStore.currentSession()
            ?.takeIf { it.role == UserRole.CHILD }?.userId
        if (childUserId != null &&
            event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            isScreenInteractiveAndUnlocked() &&
            lastKnownForegroundPackage != packageName &&
            isLaunchableUserApp(rawPackage, homePkg)
        ) {
            val focusEndsAt = FocusSessionStore.activeEndsAtMillis(this, childUserId)
            if (focusEndsAt != null &&
                !FocusSessionStore.isFocusExemptPackage(rawPackage, packageName, homePkg)
            ) {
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
        if (childUserId != null &&
            event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            isScreenInteractiveAndUnlocked() &&
            lastKnownForegroundPackage != packageName &&
            isLaunchableUserApp(rawPackage, homePkg) &&
            !FocusSessionStore.isFocusExemptPackage(rawPackage, packageName, homePkg) &&
            GuidedSetupLockStore.isEnabled(this, childUserId)
        ) {
            val missing = GuidedSetupLockStore.missingOsPermissions(this)
            if (missing.isNotEmpty() && now - lastSetupLockPromptAt >= SETUP_LOCK_DEBOUNCE_MS) {
                lastSetupLockPromptAt = now
                if (GuidedSetupLockStore.shouldSendTamperAlert(this, missing)) {
                    val appContainer = (application as GuardianApplication).container
                    val missingCopy = missing.toList()
                    serviceScope.launch(Dispatchers.IO) {
                        runCatching {
                            appContainer.api.reportTamperAlert(TamperAlertRequest(missingCopy))
                            GuidedSetupLockStore.markTamperAlertSent(
                                this@GuardianAccessibilityService,
                                missingCopy,
                            )
                        }
                    }
                }
                Log.d(
                    BLOCK_LOG_TAG,
                    "GuidedSetupLock triggering pkg=$rawPackage missing=$missing",
                )
                val setupIntent = Intent(this, GuidedSetupLockActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT,
                )
                runCatching { startActivity(setupIntent) }
                    .onFailure { error ->
                        Log.w(
                            BLOCK_LOG_TAG,
                            "GuidedSetupLock startActivity failed: ${error.javaClass.simpleName}",
                        )
                    }
                postSetupLockFallbackNotification(missing, setupIntent)
                return
            }
        }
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
        val homePkg = UsageCollector.homeLauncherPackage(this)
        val focusEndsAt = FocusSessionStore.activeEndsAtMillis(this, childUserId)
        val rootPackage = rootInActiveWindow?.packageName?.toString()?.takeIf(String::isNotBlank)
        if (focusEndsAt != null &&
            isScreenInteractiveAndUnlocked() &&
            lastKnownForegroundPackage != packageName &&
            (rootPackage == null || rootPackage == targetPackage) &&
            isLaunchableUserApp(targetPackage, homePkg) &&
            !FocusSessionStore.isFocusExemptPackage(targetPackage, packageName, homePkg)
        ) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastFocusRedirectAt >= FOCUS_REDIRECT_DEBOUNCE_MS) {
                lastFocusRedirectAt = now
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
            }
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

    private fun scheduleActiveAppPush(nextPackage: String?) {
        if (nextPackage == lastReportedActivePackage) return
        activeAppPushJob?.cancel()
        activeAppPushJob = serviceScope.launch {
            delay(ACTIVE_APP_DEBOUNCE_MS)
            if (nextPackage == lastReportedActivePackage) return@launch
            try {
                UsageSyncRepository.syncActiveApp(this@GuardianAccessibilityService, nextPackage)
                lastReportedActivePackage = nextPackage
                Log.d(BLOCK_LOG_TAG, "Pushed active app update: pkg=${nextPackage ?: "IDLE"}")
            } catch (error: Exception) {
                Log.d(BLOCK_LOG_TAG, "Skipped active app push: ${error.javaClass.simpleName}")
            }
        }
    }

    private fun postSetupLockFallbackNotification(missing: List<String>, setupIntent: Intent) {
        val enabled = try {
            NotificationManagerCompat.from(this).areNotificationsEnabled()
        } catch (_: SecurityException) {
            false
        }
        if (!enabled) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NOTIFICATION_SERVICE) as? NotificationManager
            val channel = NotificationChannel(
                SETUP_LOCK_CHANNEL_ID,
                "Safety Setup Alerts",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Prompts to re-enable missing OS safety permissions."
            }
            manager?.createNotificationChannel(channel)
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            SETUP_LOCK_NOTIFICATION_ID,
            setupIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val summary = GuidedSetupLockStore.formatMissingSummary(missing)
        val notification = NotificationCompat.Builder(this, SETUP_LOCK_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("Safety Setup Needed")
            .setContentText("Please turn on: $summary")
            .setStyle(NotificationCompat.BigTextStyle().bigText("Please turn on: $summary"))
            .setColor(0xFFDC2626.toInt())
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        try {
            NotificationManagerCompat.from(this).notify(SETUP_LOCK_NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            Log.d(BLOCK_LOG_TAG, "GuidedSetupLock fallback notification blocked by permission.")
        }
    }

    private fun isScreenInteractiveAndUnlocked(): Boolean {
        val powerManager = getSystemService(POWER_SERVICE) as? PowerManager
        val keyguardManager = getSystemService(KEYGUARD_SERVICE) as? KeyguardManager
        val interactive = powerManager?.isInteractive != false
        val locked = keyguardManager?.isKeyguardLocked == true
        return interactive && !locked
    }

    private fun isLaunchableUserApp(pkg: String, homePkg: String?): Boolean {
        if (pkg.isBlank() || pkg == packageName || pkg == homePkg) return false
        if (pkg in FocusSessionStore.IGNORED_SYSTEM_PACKAGES) return false
        if (pkg in imePackages()) return false
        return try {
            packageManager.getLaunchIntentForPackage(pkg) != null
        } catch (_: Exception) {
            false
        }
    }

    private fun imePackages(): Set<String> = try {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.enabledInputMethodList?.map { it.packageName }.orEmpty().toSet()
    } catch (_: Exception) {
        emptySet()
    }

    override fun onInterrupt() = Unit

    private fun ensurePolicySignalObserver() {
        if (policySignalJob?.isActive == true) return
        policySignalJob = serviceScope.launch {
            PolicyRefreshSignal.events.collect {
                val activePkg = rootInActiveWindow?.packageName?.toString()?.takeIf(String::isNotBlank)
                    ?: lastKnownForegroundPackage
                    ?: UsageCollector.foregroundPackage(this@GuardianAccessibilityService)
                if (!activePkg.isNullOrBlank() &&
                    activePkg != packageName &&
                    activePkg != "com.android.systemui"
                ) {
                    lastKnownForegroundPackage = activePkg
                    Log.d(BLOCK_LOG_TAG, "PolicyRefreshSignal re-checking fg pkg=$activePkg")
                    enforcePolicy(activePkg)
                }
            }
        }
    }

    override fun onDestroy() {
        activeAppPushJob?.cancel()
        policySignalJob?.cancel()
        ruleObserverJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val TAG = "GuardianAccessibility"
        private const val BLOCK_LOG_TAG = "GuardianBlock"
        const val EVENT_DEBOUNCE_MS = 1_000L
        private const val FOCUS_REDIRECT_DEBOUNCE_MS = 1_000L
        private const val SETUP_LOCK_DEBOUNCE_MS = 1_500L
        private const val ACTIVE_APP_DEBOUNCE_MS = 3_000L
        private const val SETUP_LOCK_CHANNEL_ID = "guardian_setup_lock_alerts"
        private const val SETUP_LOCK_NOTIFICATION_ID = 9401

        @Volatile
        private var lastSetupLockPromptAt: Long = 0L

        @Volatile
        private var lastFocusRedirectAt: Long = 0L

        @Volatile
        var lastKnownForegroundPackage: String? = null
            private set
    }
}
