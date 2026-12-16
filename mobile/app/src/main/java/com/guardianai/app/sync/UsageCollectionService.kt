package com.guardianai.app.sync

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.database.sqlite.SQLiteException
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.guardianai.app.GuardianApplication
import com.guardianai.app.R
import com.guardianai.app.data.AppPolicyEnforcement
import com.guardianai.app.data.FamilyRuleEnforcement
import com.guardianai.app.data.InstalledAppCatalog
import com.guardianai.app.data.InstalledAppsSyncRequest
import com.guardianai.app.data.TelemetryDatabase
import com.guardianai.app.data.UsageAccess
import com.guardianai.app.data.UsageCollector
import com.guardianai.app.data.UserRole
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
            var usageSyncJob: Job? = null
            var lastWatchdogReportAt = 0L
            var lastInstalledAppsSyncAt = 0L
            var lastPolicyRefreshAt = 0L
            var policyRefreshJob: Job? = null
            var installedAppsSyncJob: Job? = null
            var watchdogReportJob: Job? = null
            while (isActive) {
                DeviceWatchdog.inspect(this@UsageCollectionService)
                val now = System.currentTimeMillis()
                if (!UsageAccess.isGranted(this@UsageCollectionService)) {
                    stopSelf()
                    break
                }
                val session = container.tokenStore.currentSession()
                if (session?.role != UserRole.CHILD) {
                    stopSelf()
                    break
                }
                val activePackage = UsageCollector.foregroundPackage(this@UsageCollectionService)
                val nextExceptionExpiry = activePackage?.let {
                    enforcePolicy(it, database)
                }
                if (now - lastCollectionAt >= USAGE_SYNC_INTERVAL_MS &&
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

                if (now - lastPolicyRefreshAt >= POLICY_REFRESH_INTERVAL_MS &&
                    policyRefreshJob?.isActive != true
                ) {
                    lastPolicyRefreshAt = now
                    policyRefreshJob = serviceScope.launch {
                        try {
                            val policies = container.api.getMyPolicies()
                            database.telemetryDao().replacePolicies(
                                session.userId,
                                policies.effectivePolicies.toCachedPolicyEntities(session.userId),
                            )
                            database.telemetryDao().saveFamilyRules(
                                com.guardianai.app.data.FamilyRuleCache.fromResponse(
                                    policies,
                                    session.userId,
                                ),
                            )
                        } catch (error: HttpException) {
                            Log.w(TAG, "Policy refresh failed with HTTP ${error.code()}.")
                        } catch (error: IOException) {
                            Log.w(TAG, "Policy refresh is waiting for network access.")
                        } catch (_: SerializationException) {
                            Log.w(TAG, "Policy refresh returned an unexpected response.")
                        } catch (error: SQLiteException) {
                            Log.e(TAG, "Policy refresh could not update the encrypted cache.", error)
                        }
                    }
                }
                if (now - lastInstalledAppsSyncAt >= INSTALLED_APPS_SYNC_INTERVAL_MS &&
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
                    delayUntilException?.let { minOf(POLICY_POLL_INTERVAL_MS, it) }
                        ?: POLICY_POLL_INTERVAL_MS,
                )
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int =
        START_STICKY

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
        val liveTodayMinutes = UsageCollector.todayMinutesForPackage(this, targetPackage)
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
        if (reason != null) {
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

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "On-device usage collection",
            NotificationManager.IMPORTANCE_LOW,
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("Usage is saved on this device; sharing follows your consent.")
            .setOngoing(true)
            .build()

    private companion object {
        const val TAG = "GuardianUsageService"
        const val CHANNEL_ID = "guardian-usage-collection"
        const val NOTIFICATION_ID = 2701
        const val USAGE_SYNC_INTERVAL_MS = 60 * 1000L
        const val POLICY_REFRESH_INTERVAL_MS = 30 * 1000L
        const val INSTALLED_APPS_SYNC_INTERVAL_MS = 15 * 60 * 1000L
        const val POLICY_POLL_INTERVAL_MS = 5 * 1000L
        const val WATCHDOG_REPORT_INTERVAL_MS = 60 * 1000L
    }
}
