package com.guardianai.app.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

object TelemetryWork {
    private const val PERIODIC_WORK_NAME = "guardian-usage-sync"
    private const val IMMEDIATE_WORK_NAME = "guardian-usage-sync-now"
    private const val ACCESSIBILITY_REMINDER_WORK_PREFIX = "guardian-accessibility-reminder-"
    internal const val INPUT_ACCESSIBILITY_REMINDER_MINUTES = "accessibility_reminder_minutes"
    private val usageSyncMutex = Mutex()

    suspend fun <T> withUsageSyncLock(action: suspend () -> T): T =
        usageSyncMutex.withLock { action() }

    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<TelemetrySyncWorker>(
            15,
            TimeUnit.MINUTES,
        )
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    fun syncNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<TelemetrySyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            IMMEDIATE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    fun scheduleAccessibilityReminder(
        context: Context,
        stageMinutes: Int,
        delayMillis: Long,
    ) {
        val request = OneTimeWorkRequestBuilder<TelemetrySyncWorker>()
            .setInputData(workDataOf(INPUT_ACCESSIBILITY_REMINDER_MINUTES to stageMinutes))
            .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            ACCESSIBILITY_REMINDER_WORK_PREFIX + stageMinutes,
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    fun cancelAccessibilityReminders(context: Context) {
        listOf(2, 5, 15).forEach { stageMinutes ->
            WorkManager.getInstance(context)
                .cancelUniqueWork(ACCESSIBILITY_REMINDER_WORK_PREFIX + stageMinutes)
        }
    }
}
