package com.guardianai.app.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.guardianai.app.GuardianApplication
import com.guardianai.app.data.AppPolicyDto
import com.guardianai.app.data.CachedPolicyEntity
import com.guardianai.app.data.FamilyRuleCache
import com.guardianai.app.data.InstalledAppCatalog
import com.guardianai.app.data.InstalledAppsSyncRequest
import com.guardianai.app.data.UserRole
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
            container.api.syncInstalledApps(
                InstalledAppsSyncRequest(
                    apps = InstalledAppCatalog.collect(applicationContext),
                ),
            )
            val policies = container.api.getMyPolicies()
            replaceCachedPolicySnapshot(
                session.userId,
                policies.effectivePolicies,
                dao::replacePolicies,
            )
            dao.saveFamilyRules(FamilyRuleCache.fromResponse(policies, session.userId))
            DeviceWatchdog.reportPending(applicationContext, container.api)
            UsageSyncRepository.collectAndSync(applicationContext)
            Result.success()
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

internal suspend fun replaceCachedPolicySnapshot(
    childUserId: Int,
    policies: List<AppPolicyDto>,
    replace: suspend (Int, List<CachedPolicyEntity>) -> Unit,
) {
    replace(childUserId, policies.toCachedPolicyEntities(childUserId))
}
