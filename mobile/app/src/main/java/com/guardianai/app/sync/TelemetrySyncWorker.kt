package com.guardianai.app.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.guardianai.app.GuardianApplication
import com.guardianai.app.data.AppPolicyDto
import com.guardianai.app.data.CachedPolicyEntity
import com.guardianai.app.data.ConsentType
import com.guardianai.app.data.InstalledAppCatalog
import com.guardianai.app.data.InstalledAppsSyncRequest
import com.guardianai.app.data.UserRole
import com.guardianai.app.data.UsageSyncEntryDto
import com.guardianai.app.data.UsageSyncRequest
import com.guardianai.app.data.hasGrantedConsent
import com.guardianai.app.data.UsageCollector
import retrofit2.HttpException
import java.io.IOException

class TelemetrySyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as GuardianApplication).container
        val session = container.tokenStore.currentSession() ?: return Result.success()
        if (session.role != UserRole.CHILD || session.deviceId == null) {
            return Result.success()
        }
        val dao = container.database.telemetryDao()

        return try {
            UsageCollector.collectToday(applicationContext, container.database)
            container.api.syncInstalledApps(
                InstalledAppsSyncRequest(
                    apps = InstalledAppCatalog.collect(applicationContext),
                ),
            )
            val policies = container.api.getMyPolicies()
            dao.replacePolicies(
                session.userId,
                policies.toCachedPolicyEntities(session.userId),
            )
            DeviceWatchdog.reportPending(applicationContext, container.api)

            TelemetryWork.withUsageSyncLock {
                val pending = dao.pendingEvents(BATCH_LIMIT)
                if (pending.isEmpty()) return@withUsageSyncLock Result.success()
                val consents = container.api.getConsents()
                if (!hasGrantedConsent(consents, ConsentType.USAGE_SUMMARY)) {
                    return@withUsageSyncLock Result.success()
                }
                val response = container.api.syncUsage(
                    UsageSyncRequest(
                        device_id = session.deviceId,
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
                    return@withUsageSyncLock Result.retry()
                }
                dao.markSynced(pending.map { it.id })
                Result.success()
            }
        } catch (error: HttpException) {
            when {
                error.code() == 403 -> Result.success()
                error.code() >= 500 -> Result.retry()
                else -> Result.failure()
            }
        } catch (_: IOException) {
            Result.retry()
        }
    }

    private companion object {
        const val BATCH_LIMIT = 500
    }
}

internal fun List<AppPolicyDto>.toCachedPolicyEntities(
    childUserId: Int,
): List<CachedPolicyEntity> = map { policy ->
    CachedPolicyEntity(
        childUserId = childUserId,
        packageName = policy.package_name,
        appName = policy.app_name,
        timeLimitMins = policy.time_limit_mins,
        isBlocked = policy.is_blocked,
        updatedAt = policy.updated_at,
    )
}
