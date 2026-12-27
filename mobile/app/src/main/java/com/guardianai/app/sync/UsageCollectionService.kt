package com.guardianai.app.sync

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.Context
import android.database.sqlite.SQLiteException
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.app.PendingIntent
import android.util.Log
import androidx.core.app.NotificationCompat
import com.guardianai.app.GuardianApplication
import com.guardianai.app.R
import com.guardianai.app.data.AppPolicyEnforcement
import com.guardianai.app.data.FamilyRuleEnforcement
import com.guardianai.app.data.GuardianAccessibilityService
import com.guardianai.app.data.InstalledAppCatalog
import com.guardianai.app.data.InstalledAppsSyncRequest
import com.guardianai.app.data.TelemetryDatabase
import com.guardianai.app.data.UsageAccess
import com.guardianai.app.data.UsageCollector
import com.guardianai.app.data.UserRole
import com.guardianai.app.data.LocationHelper
import com.guardianai.app.data.LocationUpdateRequest
import com.guardianai.app.data.ConsentType
import com.guardianai.app.data.hasGrantedConsent
import com.guardianai.app.ui.BlockedAppActivity
import kotlinx.serialization.SerializationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import retrofit2.HttpException
import java.io.IOException

class UsageCollectionService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var collectionJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
        val database = (application as GuardianApplication).container.database
        val container = (application as GuardianApplication).container
        collectionJob = serviceScope.launch {
            var lastCollectionAt = 0L
            var lastLocalCollectionAt = 0L
            var usageSyncJob: Job? = null
            var localCollectionJob: Job? = null
            var lastWatchdogReportAt = 0L
            var lastInstalledAppsSyncAt = 0L
            var lastPolicySyncAt = 0L
            var installedAppsSyncJob: Job? = null
            var policySyncJob: Job? = null
            var watchdogReportJob: Job? = null
            var lastWatchdogInspectAt = 0L
            var lastLocationUploadAt = 0L
            var lastSuccessfulLocationUploadAt = 0L
            var lastUploadedLocation: android.location.Location? = null
            var wasProtectionPaused: Boolean? = null
            while (isActive) {
                val now = System.currentTimeMillis()
                val interactive = (getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive
                val usageGranted = UsageAccess.isGranted(this@UsageCollectionService)
                if (now - lastWatchdogInspectAt >= WATCHDOG_REPORT_INTERVAL_MS) {
                    DeviceWatchdog.inspect(this@UsageCollectionService)
                    lastWatchdogInspectAt = now
                }
                if (wasProtectionPaused != (!usageGranted || !com.guardianai.app.data.AccessibilityMonitor.isEnabled(this@UsageCollectionService))) {
                    wasProtectionPaused = !usageGranted || !com.guardianai.app.data.AccessibilityMonitor.isEnabled(this@UsageCollectionService)
                    val manager = getSystemService(NotificationManager::class.java)
                    manager.notify(NOTIFICATION_ID, buildNotification(wasProtectionPaused == true))
                }
                if (!usageGranted && watchdogReportJob?.isActive != true) {
                    watchdogReportJob = serviceScope.launch {
                        try { DeviceWatchdog.reportPending(this@UsageCollectionService, container.api, inspectFirst = false) }
                        catch (error: Exception) { Log.w(TAG, "Immediate watchdog report is pending.", error) }
                    }
                }
                val session = container.tokenStore.currentSession()
                if (session?.role != UserRole.CHILD) {
                    stopSelf()
                    break
                }
                if (now - lastLocationUploadAt >= LOCATION_UPLOAD_CHECK_INTERVAL_MS &&
                    LocationHelper.liveLocationConsentGranted(this@UsageCollectionService) &&
                    LocationHelper.hasLocationPermission(this@UsageCollectionService)
                ) {
                    lastLocationUploadAt = now
                    serviceScope.launch {
                        try {
                            val location = LocationHelper.getBestRecentLocation(
                                this@UsageCollectionService,
                            ) ?: return@launch
                            val distance = lastUploadedLocation?.distanceTo(location) ?: Float.MAX_VALUE
                            val elapsed = if (lastUploadedLocation == null) {
                                LOCATION_UPLOAD_INTERVAL_MS
                            } else {
                                now - lastSuccessfulLocationUploadAt
                            }
                            if (!LocationHelper.shouldUploadLocation(elapsed, distance)) {
                                return@launch
                            }
                            val batteryManager =
                                getSystemService(Context.BATTERY_SERVICE) as android.os.BatteryManager
                            val battery = batteryManager.getIntProperty(
                                android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY,
                            ).takeIf { it in 0..100 } ?: return@launch
                            val deviceId = session.deviceId ?: return@launch
                            container.api.updateLocation(
                                LocationUpdateRequest(
                                    device_id = deviceId,
                                    latitude = location.latitude,
                                    longitude = location.longitude,
                                    battery_level = battery,
                                    is_mock = LocationHelper.isMockLocation(location),
                                ),
                            )
                            lastUploadedLocation = location
                            lastSuccessfulLocationUploadAt = now
                        } catch (_: Exception) {
                            // GPS/upload failures must never interrupt protection service.
                        }
                    }
                }
                if (interactive && now - lastPolicySyncAt >= POLICY_SYNC_INTERVAL_MS &&
                    policySyncJob?.isActive != true
                ) {
                    lastPolicySyncAt = now
                    policySyncJob = serviceScope.launch {
                        try {
                            syncChildPoliciesToCache(
                                container.api,
                                database.telemetryDao(),
                                session.userId,
                                minIntervalMs = POLICY_SYNC_INTERVAL_MS,
                            )
                        } catch (error: HttpException) {
                            Log.w(TAG, "Policy sync failed with HTTP ${error.code()}.")
                        } catch (error: IOException) {
                            Log.w(TAG, "Policy sync is waiting for network access.")
                        } catch (_: SerializationException) {
                            Log.w(TAG, "Policy sync returned an unexpected response.")
                        } catch (error: SQLiteException) {
                            Log.e(TAG, "Policy sync could not update encrypted local storage.", error)
                        }
                    }
                }
                if (UsageSyncPolicy.shouldCollectLocally(session.role) && usageGranted &&
                    now - lastLocalCollectionAt >= LOCAL_COLLECTION_INTERVAL_MS &&
                    localCollectionJob?.isActive != true
                ) {
                    lastLocalCollectionAt = now
                    localCollectionJob = serviceScope.launch {
                        try {
                            UsageCollector.collectToday(this@UsageCollectionService, database)
                        } catch (error: SQLiteException) {
                            Log.e(TAG, "Local usage collection could not update encrypted storage.", error)
                        }
                    }
                }
                val activePackage = if (interactive) currentForegroundPackage(usageGranted) else null
                val nextExceptionExpiry = activePackage?.let {
                    enforcePolicy(it, database)
                }
                if (interactive && usageGranted && now - lastCollectionAt >= USAGE_SYNC_INTERVAL_MS &&
                    usageSyncJob?.isActive != true
                ) {
                    lastCollectionAt = now
                    usageSyncJob = serviceScope.launch {
                        try {
                            UsageSyncRepository.collectAndSync(this@UsageCollectionService)
                        } catch (error: HttpException) {
                            Log.w(TAG, "Usage sync failed with HTTP ${error.code()}.")
                        } catch (error: IOException) {
                            Log.w(TAG, "Usage sync is waiting for network access.")
                        } catch (_: SerializationException) {
                            Log.w(TAG, "Usage sync returned an unexpected response.")
                        } catch (error: SQLiteException) {
                            Log.e(TAG, "Usage sync could not update encrypted local storage.", error)
                        }
                    }
                }

                if (interactive && usageGranted && now - lastInstalledAppsSyncAt >= INSTALLED_APPS_SYNC_INTERVAL_MS &&
                    installedAppsSyncJob?.isActive != true
                ) {
                    lastInstalledAppsSyncAt = now
                    installedAppsSyncJob = serviceScope.launch {
                        try {
                            container.api.syncInstalledApps(
                                InstalledAppsSyncRequest(
                                    apps = InstalledAppCatalog.collect(this@UsageCollectionService),
                                ),
                            )
                        } catch (error: HttpException) {
                            Log.w(TAG, "Installed app catalog sync failed with HTTP ${error.code()}.")
                        } catch (error: IOException) {
                            Log.w(TAG, "Installed app catalog sync is waiting for network access.")
                        } catch (_: SerializationException) {
                            Log.w(TAG, "Installed app catalog sync returned an unexpected response.")
                        }
                    }
                }
                if (now - lastWatchdogReportAt >= WATCHDOG_REPORT_INTERVAL_MS &&
                    watchdogReportJob?.isActive != true
                ) {
                    lastWatchdogReportAt = now
                    watchdogReportJob = serviceScope.launch {
                        try {
                            DeviceWatchdog.reportPending(this@UsageCollectionService, container.api)
                        } catch (error: HttpException) {
                            Log.w(TAG, "Watchdog report failed with HTTP ${error.code()}.")
                        } catch (error: IOException) {
                            Log.w(TAG, "Watchdog report is waiting for network access.")
                        } catch (_: SerializationException) {
                            Log.w(TAG, "Watchdog report returned an unexpected response.")
                        }
                    }
                }
                val delayUntilException = nextExceptionExpiry?.let {
                    (it - System.currentTimeMillis()).coerceAtLeast(1L)
                }
                delay(
                    delayUntilException?.let { minOf(POLICY_ENFORCEMENT_CHECK_INTERVAL_MS, it) }
                        ?: POLICY_ENFORCEMENT_CHECK_INTERVAL_MS,
                )
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        GuardianNotificationListenerService.ensureBound(this)
        return START_STICKY
    }

    override fun onDestroy() {
        collectionJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private suspend fun enforcePolicy(
        targetPackage: String,
        database: TelemetryDatabase,
    ): Long? {
        val dao = database.telemetryDao()
        val childUserId = (application as GuardianApplication)
            .container.tokenStore.currentSession()?.userId ?: return null
        val policy = dao.getPolicy(childUserId, targetPackage)
        val liveTodayMinutes = if (policy?.timeLimitMins != null && !policy.isBlocked) {
            UsageCollector.todayMinutesForPackage(this, targetPackage)
        } else 0
        val rules = com.guardianai.app.data.FamilyRuleCache.decodeFailClosed(
            dao.getFamilyRules(childUserId),
        ) {
            Log.e(TAG, "Cached family rules are corrupted; applying emergency-only fallback.")
        }
        val now = System.currentTimeMillis()
        val reason = AppPolicyEnforcement.reason(
            policy,
            liveTodayMinutes,
            targetPackage,
            rules,
            nowEpochMillis = now,
            homePackageName = UsageCollector.homeLauncherPackage(this),
        )
        if (reason != null &&
            GuardianAccessibilityService.lastKnownForegroundPackage?.let { it == targetPackage } != false
        ) {
            Log.d(
                "GuardianBlock",
                "Service fallback block for pkg=$targetPackage reason=$reason instantLocked=${rules.instantLocked}",
            )
            startActivity(
                Intent(this, BlockedAppActivity::class.java)
                    .putExtra(BlockedAppActivity.EXTRA_REASON, reason.name)
                    .putExtra(BlockedAppActivity.EXTRA_PACKAGE_NAME, targetPackage)
                    .putExtra(BlockedAppActivity.EXTRA_APP_NAME, policy?.appName ?: targetPackage)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            )
        }
        return FamilyRuleEnforcement.nextSmartExceptionExpiryMillis(
            targetPackage,
            rules,
            now,
        )
    }

    private fun currentForegroundPackage(usageGranted: Boolean): String? {
        val homePackage = UsageCollector.homeLauncherPackage(this)
        val windowPackage = GuardianAccessibilityService.lastKnownForegroundPackage
        if (windowPackage == homePackage || windowPackage == packageName ||
            windowPackage == "com.android.systemui"
        ) return null

        val usagePackage = if (usageGranted) {
            UsageCollector.foregroundPackage(this, ACTIVE_APP_LOOKBACK_MS)
        } else null
        return when {
            windowPackage != null && usagePackage == windowPackage -> windowPackage
            windowPackage != null && usagePackage == null -> windowPackage
            windowPackage == null -> usagePackage
            else -> null
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "On-device usage collection",
            NotificationManager.IMPORTANCE_LOW,
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(protectionPaused: Boolean = false): Notification {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        val pendingIntent = launchIntent?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(if (protectionPaused) "Protection paused — open Setup to restore required permissions" else "Usage is saved on this device; sharing follows your consent.")
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    private companion object {
        const val TAG = "GuardianUsageService"
        const val CHANNEL_ID = "guardian-usage-collection"
        const val NOTIFICATION_ID = 2701
        const val USAGE_SYNC_INTERVAL_MS = 60 * 1000L
        const val LOCAL_COLLECTION_INTERVAL_MS = 60 * 1000L
        const val INSTALLED_APPS_SYNC_INTERVAL_MS = 15 * 60 * 1000L
        const val POLICY_ENFORCEMENT_CHECK_INTERVAL_MS = 3_000L
        const val ACTIVE_APP_LOOKBACK_MS = 2 * 60 * 1000L
        const val WATCHDOG_REPORT_INTERVAL_MS = 60 * 1000L
        const val LOCATION_UPLOAD_CHECK_INTERVAL_MS = 60 * 1000L
        const val LOCATION_UPLOAD_INTERVAL_MS = 2 * 60 * 1000L
    }
}
