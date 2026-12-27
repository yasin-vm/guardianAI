package com.guardianai.app.sync

import android.content.Context
import com.guardianai.app.GuardianApplication
import com.guardianai.app.data.ActiveAppStatus
import com.guardianai.app.data.ConsentType
import com.guardianai.app.data.FocusSessionStore
import com.guardianai.app.data.LocalUsageEvent
import com.guardianai.app.data.UsageCollector
import com.guardianai.app.data.UsageSyncEntryDto
import com.guardianai.app.data.UsageSyncRequest
import com.guardianai.app.data.UserRole
import com.guardianai.app.data.hasGrantedConsent
import com.guardianai.app.network.ApiService
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class UsageSyncResult(
    val consentGranted: Boolean,
    val syncedApps: Int,
)

object UsageSyncRepository {
    suspend fun collectAndSync(context: Context): UsageSyncResult = withContext(Dispatchers.IO) {
        TelemetryWork.withUsageSyncLock {
            val container = (context.applicationContext as GuardianApplication).container
            val session = container.tokenStore.currentSession()
            if (session?.role != UserRole.CHILD) {
                return@withUsageSyncLock UsageSyncResult(
                    consentGranted = false,
                    syncedApps = 0,
                )
            }

            UsageCollector.collectToday(context.applicationContext, container.database)
            val deviceId = session.deviceId ?: return@withUsageSyncLock UsageSyncResult(
                consentGranted = false,
                syncedApps = 0,
            )
            val consents = container.api.getConsents()
            if (!UsageSyncPolicy.shouldUploadToServer(
                    role = session.role,
                    deviceId = deviceId,
                    sharingConsentGranted = hasGrantedConsent(consents, ConsentType.USAGE_SUMMARY),
                )
            ) {
                return@withUsageSyncLock UsageSyncResult(
                    consentGranted = false,
                    syncedApps = 0,
                )
            }

            val dao = container.database.telemetryDao()
            val todayDayKey = LocalDate.now(ZoneId.systemDefault()).toString()
            val unlockCount = dao.dailyDeviceStatForDay(todayDayKey)?.unlockCount
            val priorPending = dao.pendingEvents(BATCH_LIMIT)
                .filter { it.dayKey != todayDayKey }
            val todayEvents = dao.eventsForDay(todayDayKey)
            val activeApp = UsageCollector.activeAppStatus(
                context.applicationContext,
                ACTIVE_APP_LOOKBACK_MS,
            )

            if (priorPending.isNotEmpty()) {
                syncBatches(
                    api = container.api,
                    deviceId = deviceId,
                    events = priorPending,
                    syncDate = null,
                    activeApp = activeApp,
                    unlockCount = null,
                )
                dao.markSynced(priorPending.map { it.id })
                priorPending.forEach {
                    dao.markSnapshotUploaded(it.packageName, it.dayKey)
                }
            }

            syncBatches(
                api = container.api,
                deviceId = deviceId,
                events = todayEvents,
                syncDate = if (todayEvents.size <= BATCH_LIMIT) todayDayKey else null,
                activeApp = activeApp,
                unlockCount = unlockCount,
            )
            if (todayEvents.isNotEmpty()) {
                dao.markSynced(todayEvents.map { it.id })
                todayEvents.forEach {
                    dao.markSnapshotUploaded(it.packageName, it.dayKey)
                }
            }

            UsageSyncResult(
                consentGranted = true,
                syncedApps = priorPending.size + todayEvents.size,
            )
        }
    }

    private suspend fun syncBatches(
        api: ApiService,
        deviceId: Int,
        events: List<LocalUsageEvent>,
        syncDate: String?,
        activeApp: ActiveAppStatus?,
        unlockCount: Int?,
    ) {
        val batches = if (events.isEmpty()) listOf(emptyList()) else events.chunked(BATCH_LIMIT)
        batches.forEachIndexed { index, batch ->
            val response = api.syncUsage(
                UsageSyncRequest(
                    device_id = deviceId,
                    entries = batch.map {
                        UsageSyncEntryDto(
                            app_name = it.appName,
                            package_name = it.packageName,
                            category = it.category,
                            duration_mins = it.durationMins,
                            recorded_at = UsageCollector.recordedAtIso(it.recordedAt),
                            usage_date = it.dayKey,
                            launch_count = it.launchCount,
                        )
                    },
                    sync_date = syncDate,
                    active_package = activeApp?.packageName,
                    active_app_name = activeApp?.appName,
                    active_since = activeApp?.let {
                        UsageCollector.recordedAtIso(it.activeSinceEpochMillis)
                    },
                    unlock_count = if (index == batches.lastIndex) unlockCount else null,
                ),
            )
            if (response.accepted_count != batch.size) {
                throw IOException(
                    "Usage sync accepted ${response.accepted_count} of ${batch.size} app totals.",
                )
            }
        }
    }

    /**
     * Sends a lightweight foreground-app update using the existing POST /usage/sync
     * endpoint with empty usage entries. Passing null clears the active app (e.g. Home/idle).
     */
    suspend fun syncActiveApp(context: Context, packageName: String?) = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val container = (appContext as GuardianApplication).container
        val session = container.tokenStore.currentSession()
        if (session?.role != UserRole.CHILD) return@withContext
        val deviceId = session.deviceId ?: return@withContext
        val consents = container.api.getConsents()
        if (!hasGrantedConsent(consents, ConsentType.USAGE_SUMMARY)) return@withContext

        val cleanPkg = packageName?.takeIf { pkg ->
            pkg.isNotBlank() &&
                pkg !in FocusSessionStore.IGNORED_SYSTEM_PACKAGES &&
                pkg != appContext.packageName &&
                appContext.packageManager.getLaunchIntentForPackage(pkg) != null
        }
        val appLabel = cleanPkg?.let { pkg ->
            try {
                val pm = appContext.packageManager
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                    .takeIf(String::isNotBlank)
            } catch (_: Exception) {
                null
            } ?: pkg
        }
        val activeSinceIso = cleanPkg?.let {
            UsageCollector.recordedAtIso(System.currentTimeMillis())
        }
        container.api.syncUsage(
            UsageSyncRequest(
                device_id = deviceId,
                entries = emptyList(),
                sync_date = null,
                active_package = cleanPkg,
                active_app_name = appLabel,
                active_since = activeSinceIso,
                unlock_count = null,
            ),
        )
    }

    private const val BATCH_LIMIT = 500
    private const val ACTIVE_APP_LOOKBACK_MS = 2 * 60 * 1000L
}

internal object UsageSyncPolicy {
    fun shouldCollectLocally(role: UserRole): Boolean = role == UserRole.CHILD

    fun shouldUploadToServer(
        role: UserRole,
        deviceId: Int?,
        sharingConsentGranted: Boolean,
    ): Boolean = role == UserRole.CHILD && deviceId != null && sharingConsentGranted
}
