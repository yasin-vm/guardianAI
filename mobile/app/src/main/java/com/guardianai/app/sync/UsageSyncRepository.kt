package com.guardianai.app.sync

import android.content.Context
import com.guardianai.app.GuardianApplication
import com.guardianai.app.data.ConsentType
import com.guardianai.app.data.UsageCollector
import com.guardianai.app.data.UsageSyncEntryDto
import com.guardianai.app.data.UsageSyncRequest
import com.guardianai.app.data.UserRole
import com.guardianai.app.data.hasGrantedConsent
import java.io.IOException

data class UsageSyncResult(
    val consentGranted: Boolean,
    val syncedApps: Int,
)

object UsageSyncRepository {
    suspend fun collectAndSync(context: Context): UsageSyncResult =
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
            if (!hasGrantedConsent(consents, ConsentType.USAGE_SUMMARY)) {
                return@withUsageSyncLock UsageSyncResult(
                    consentGranted = false,
                    syncedApps = 0,
                )
            }

            val dao = container.database.telemetryDao()
            val pending = dao.pendingEvents(BATCH_LIMIT)
            if (pending.isEmpty()) {
                return@withUsageSyncLock UsageSyncResult(
                    consentGranted = true,
                    syncedApps = 0,
                )
            }

            val response = container.api.syncUsage(
                UsageSyncRequest(
                    device_id = deviceId,
                    entries = pending.map {
                        UsageSyncEntryDto(
                            app_name = it.appName,
                            package_name = it.packageName,
                            category = it.category,
                            duration_mins = it.durationMins,
                            recorded_at = UsageCollector.recordedAtIso(it.recordedAt),
                            usage_date = it.dayKey,
                        )
                    },
                ),
            )
            if (response.accepted_count != pending.size) {
                throw IOException(
                    "Usage sync accepted ${response.accepted_count} of ${pending.size} app totals.",
                )
            }
            dao.markSynced(pending.map { it.id })
            pending.forEach { dao.markSnapshotUploaded(it.packageName, it.dayKey) }
            UsageSyncResult(consentGranted = true, syncedApps = pending.size)
        }

    private const val BATCH_LIMIT = 500
}
