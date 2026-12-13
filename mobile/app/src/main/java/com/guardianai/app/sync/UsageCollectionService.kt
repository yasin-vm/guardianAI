package com.guardianai.app.sync

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.guardianai.app.GuardianApplication
import com.guardianai.app.R
import com.guardianai.app.data.AccessibilityMonitor
import com.guardianai.app.data.AppPolicyEnforcement
import com.guardianai.app.data.InstalledAppCatalog
import com.guardianai.app.data.InstalledAppsSyncRequest
import com.guardianai.app.data.TelemetryDatabase
import com.guardianai.app.data.UsageAccess
import com.guardianai.app.data.UsageCollector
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
import java.time.LocalDate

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
            var lastWatchdogReportAt = 0L
            var lastInstalledAppsSyncAt = 0L
            var blockedPackage: String? = null
            while (isActive) {
                DeviceWatchdog.inspect(this@UsageCollectionService)
                val now = System.currentTimeMillis()
                if (now - lastInstalledAppsSyncAt >= INSTALLED_APPS_SYNC_INTERVAL_MS) {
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
                    lastInstalledAppsSyncAt = now
                }
                if (now - lastWatchdogReportAt >= WATCHDOG_REPORT_INTERVAL_MS) {
                    try {
                        DeviceWatchdog.reportPending(this@UsageCollectionService, container.api)
                    } catch (error: HttpException) {
                        Log.w(TAG, "Watchdog report failed with HTTP ${error.code()}.")
                    } catch (error: IOException) {
                        Log.w(TAG, "Watchdog report is waiting for network access.")
                    } catch (_: SerializationException) {
                        Log.w(TAG, "Watchdog report returned an unexpected response.")
                    }
                    lastWatchdogReportAt = now
                }
                if (!UsageAccess.isGranted(this@UsageCollectionService)) {
                    stopSelf()
                    break
                }
                if (now - lastCollectionAt >= COLLECTION_INTERVAL_MS) {
                    UsageCollector.collectToday(this@UsageCollectionService, database)
                    lastCollectionAt = now
                }
                if (!AccessibilityMonitor.isEnabled(this@UsageCollectionService)) {
                    val foregroundPackage = UsageCollector.foregroundPackage(this@UsageCollectionService)
                    if (foregroundPackage != blockedPackage) {
                        blockedPackage = null
                        if (foregroundPackage != null && enforcePolicy(foregroundPackage, database)) {
                            blockedPackage = foregroundPackage
                        }
                    }
                } else {
                    blockedPackage = null
                }
                delay(POLICY_POLL_INTERVAL_MS)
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
    ): Boolean {
        val dao = database.telemetryDao()
        val childUserId = (application as GuardianApplication)
            .container.tokenStore.currentSession()?.userId ?: return false
        val policy = dao.getPolicy(childUserId, targetPackage) ?: return false
        val minutes = (dao.getSnapshot(targetPackage, LocalDate.now().toString())
            ?.cumulativeTimeMs ?: 0L)
            .div(60_000L)
            .toInt()
        val reason = AppPolicyEnforcement.reason(policy, minutes) ?: return false
        startActivity(
            Intent(this, BlockedAppActivity::class.java)
                .putExtra(BlockedAppActivity.EXTRA_REASON, reason.name)
                .putExtra(BlockedAppActivity.EXTRA_APP_NAME, policy.appName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )
        return true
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
        const val COLLECTION_INTERVAL_MS = 60 * 1000L
        const val INSTALLED_APPS_SYNC_INTERVAL_MS = 15 * 60 * 1000L
        const val POLICY_POLL_INTERVAL_MS = 5 * 1000L
        const val WATCHDOG_REPORT_INTERVAL_MS = 60 * 1000L
    }
}
