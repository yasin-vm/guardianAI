package com.guardianai.app.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.guardianai.app.GuardianApplication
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
            syncChildPoliciesToCache(
                container.api,
                dao,
                session.userId,
                minIntervalMs = POLICY_SYNC_INTERVAL_MS,
            )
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
