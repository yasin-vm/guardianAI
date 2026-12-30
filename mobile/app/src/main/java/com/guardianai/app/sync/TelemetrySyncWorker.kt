package com.guardianai.app.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.guardianai.app.GuardianApplication
import com.guardianai.app.data.FamilyRuleCache
import com.guardianai.app.data.GuidedSetupLockStore
import com.guardianai.app.data.InstalledAppCatalog
import com.guardianai.app.data.InstalledAppsSyncRequest
import com.guardianai.app.data.PaymentGuardStore
import com.guardianai.app.data.TamperAlertRequest
import com.guardianai.app.data.UserRole
import retrofit2.HttpException
import java.io.IOException

class TelemetrySyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val reminderStage = inputData.getInt(
            TelemetryWork.INPUT_ACCESSIBILITY_REMINDER_MINUTES,
            0,
        )
        if (reminderStage > 0) {
            DeviceWatchdog.handleAccessibilityReminder(applicationContext, reminderStage)
            return Result.success()
        }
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
                minIntervalMs = 0L,
            )
            DeviceWatchdog.reportPending(applicationContext, container.api)
            runCatching {
                val lockDto = container.api.getMySetupLock()
                GuidedSetupLockStore.setEnabled(
                    applicationContext,
                    lockDto.child_user_id,
                    lockDto.setup_lock_enabled,
                )
                if (lockDto.setup_lock_enabled) {
                    val missing = GuidedSetupLockStore.missingOsPermissions(applicationContext)
                    if (GuidedSetupLockStore.shouldSendTamperAlert(applicationContext, missing)) {
                        container.api.reportTamperAlert(TamperAlertRequest(missing))
                        GuidedSetupLockStore.markTamperAlertSent(applicationContext, missing)
                    }
                }
            }
            runCatching {
                val paymentSummary = container.api.getMyPaymentLimits()
                PaymentGuardStore.saveSummary(applicationContext, paymentSummary)
            }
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
