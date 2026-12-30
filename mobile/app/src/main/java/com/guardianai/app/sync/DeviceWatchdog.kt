package com.guardianai.app.sync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.guardianai.app.R
import com.guardianai.app.data.AccessibilityMonitor
import com.guardianai.app.data.UsageAccess
import com.guardianai.app.data.WatchdogReportRequest
import com.guardianai.app.network.ApiService
import com.guardianai.app.ui.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.ZoneId
import kotlin.math.abs

data class PendingWatchdogEvent(
    val eventType: String,
    val details: String,
    val storageKey: String? = null,
)

object DeviceWatchdog {
    private const val TAG = "GuardianWatchdog"
    private const val PREFERENCES = "guardian_device_watchdog"
    private const val CLOCK_TAMPER_THRESHOLD_MS = 120_000L
    private const val ACCESSIBILITY_PAUSED_AT = "accessibility_paused_at"
    private const val ESCALATED_EVENT_QUEUED = "accessibility_escalated_event_queued"
    private const val PENDING_ESCALATED_EVENT = "pending_accessibility_escalated"
    private const val REMINDER_2_MINUTES_SENT = "accessibility_reminder_2_sent"
    private const val REMINDER_5_MINUTES_SENT = "accessibility_reminder_5_sent"
    private const val REMINDER_15_MINUTES_SENT = "accessibility_reminder_15_sent"
    private const val PAUSED_NOTIFICATION_ID = 9402
    private const val PAUSED_CHANNEL_ID = "guardian_protection_paused"
    private const val PAUSED_NOTIFICATION_REQUEST_CODE = 9402
    private val REMINDER_STAGES_MINUTES = listOf(2, 5, 15)

    fun checkNow(context: Context) {
        val appContext = context.applicationContext
        inspect(appContext)
        TelemetryWork.syncNow(appContext)
    }

    fun inspect(context: Context): List<PendingWatchdogEvent> {
        val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        val usageEnabled = UsageAccess.isGranted(context)
        val accessibilityEnabled = AccessibilityMonitor.isEnabled(context)
        recordPermissionState(
            preferences,
            "usage_access",
            usageEnabled,
            "USAGE_ACCESS_DISABLED",
            "Usage Access is disabled in Android settings.",
            "USAGE_ACCESS_RESTORED",
            "Usage Access has been restored in Android settings.",
        )
        recordPermissionState(
            preferences,
            "accessibility",
            accessibilityEnabled,
            "ACCESSIBILITY_DISABLED",
            "GuardianAI Accessibility Service is disabled in Android settings.",
            "ACCESSIBILITY_RESTORED",
            "GuardianAI Accessibility Service has been restored in Android settings.",
        )
        reconcileAccessibilityPause(context, preferences, accessibilityEnabled)

        val wallTime = System.currentTimeMillis()
        val elapsedTime = SystemClock.elapsedRealtime()
        val zoneId = ZoneId.systemDefault().id
        val previousWallTime = preferences.getLong(KEY_WALL_TIME, 0L)
        val previousElapsedTime = preferences.getLong(KEY_ELAPSED_TIME, 0L)
        val previousZoneId = preferences.getString(KEY_ZONE_ID, null)
        if (previousWallTime > 0L && previousElapsedTime > 0L) {
            val wallDelta = wallTime - previousWallTime
            val elapsedDelta = elapsedTime - previousElapsedTime
            if (previousZoneId != zoneId ||
                (elapsedDelta >= 0L &&
                    abs(wallDelta - elapsedDelta) > CLOCK_TAMPER_THRESHOLD_MS)
            ) {
                queueEvent(
                    preferences,
                    PendingWatchdogEvent(
                        eventType = "CLOCK_TAMPERED",
                        details = "The device clock or time zone changed unexpectedly.",
                    ),
                )
                preferences.edit().putLong(KEY_LAST_CLOCK_ALERT, wallTime).apply()
            }
        }
        preferences.edit()
            .putLong(KEY_WALL_TIME, wallTime)
            .putLong(KEY_ELAPSED_TIME, elapsedTime)
            .putString(KEY_ZONE_ID, zoneId)
            .apply()

        return pendingEvents(preferences)
    }

    fun handleAccessibilityReminder(context: Context, stageMinutes: Int) {
        val appContext = context.applicationContext
        val preferences = appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        if (AccessibilityMonitor.isEnabled(appContext)) {
            reconcileAccessibilityPause(appContext, preferences, enabled = true)
            return
        }
        val pausedAt = preferences.getLong(ACCESSIBILITY_PAUSED_AT, 0L)
        if (pausedAt == 0L) {
            inspect(appContext)
            return
        }
        val reminderKey = reminderPreferenceKey(stageMinutes) ?: return
        val stageDelay = stageMinutes * 60_000L
        val remaining = stageDelay - (System.currentTimeMillis() - pausedAt)
        if (remaining > 0L) {
            TelemetryWork.scheduleAccessibilityReminder(appContext, stageMinutes, remaining)
            return
        }
        if (preferences.getBoolean(reminderKey, false)) return

        preferences.edit().putBoolean(reminderKey, true).apply()
        postProtectionPausedNotification(appContext, stageMinutes)
        if (stageMinutes == 5 && !preferences.getBoolean(ESCALATED_EVENT_QUEUED, false)) {
            val event = PendingWatchdogEvent(
                eventType = "ACCESSIBILITY_DISABLED",
                details = "Accessibility is still disabled after 5 minutes.",
                storageKey = PENDING_ESCALATED_EVENT,
            )
            queueEvent(preferences, event)
            preferences.edit().putBoolean(ESCALATED_EVENT_QUEUED, true).apply()
            TelemetryWork.syncNow(appContext)
        }
    }

    fun message(context: Context): String? {
        val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        val messages = buildList {
            if (!UsageAccess.isGranted(context)) {
                add("Usage Access is off. Your on-device usage collection is paused.")
            }
            if (!AccessibilityMonitor.isEnabled(context)) {
                add("App rules are not being enforced yet. Enable GuardianAI Accessibility in Setup.")
            }
            val lastClockAlert = preferences.getLong(KEY_LAST_CLOCK_ALERT, 0L)
            if (lastClockAlert > 0L &&
                System.currentTimeMillis() - lastClockAlert < CLOCK_ALERT_DISPLAY_MS
            ) {
                add("The device clock or time zone changed. Check that the time is correct.")
            }
        }
        return messages.joinToString(" ").takeIf(String::isNotBlank)
    }

    suspend fun reportPending(context: Context, api: ApiService, inspectFirst: Boolean = true) = withContext(Dispatchers.IO) {
        val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        val events = if (inspectFirst) inspect(context) else pendingEvents(preferences)
        events.forEach { event ->
            api.reportWatchdog(
                WatchdogReportRequest(
                    event_type = event.eventType,
                    details = event.details,
                ),
            )
            preferences.edit()
                .remove(event.storageKey ?: pendingKey(event.eventType))
                .apply()
        }
    }

    private fun reconcileAccessibilityPause(
        context: Context,
        preferences: android.content.SharedPreferences,
        enabled: Boolean,
    ) {
        if (enabled) {
            if (preferences.contains(ACCESSIBILITY_PAUSED_AT)) {
                preferences.edit()
                    .remove(ACCESSIBILITY_PAUSED_AT)
                    .remove(ESCALATED_EVENT_QUEUED)
                    .remove(REMINDER_2_MINUTES_SENT)
                    .remove(REMINDER_5_MINUTES_SENT)
                    .remove(REMINDER_15_MINUTES_SENT)
                    .apply()
                TelemetryWork.cancelAccessibilityReminders(context)
                NotificationManagerCompat.from(context).cancel(PAUSED_NOTIFICATION_ID)
            }
            return
        }

        var pausedAt = preferences.getLong(ACCESSIBILITY_PAUSED_AT, 0L)
        if (pausedAt == 0L) {
            pausedAt = System.currentTimeMillis()
            preferences.edit().putLong(ACCESSIBILITY_PAUSED_AT, pausedAt).apply()
        }
        val currentStage = REMINDER_STAGES_MINUTES.lastOrNull { stage ->
            preferences.getBoolean(reminderPreferenceKey(stage), false)
        } ?: 0
        postProtectionPausedNotification(context, currentStage)
        REMINDER_STAGES_MINUTES.forEach { stage ->
            val key = reminderPreferenceKey(stage) ?: return@forEach
            if (!preferences.getBoolean(key, false)) {
                val remaining = stage * 60_000L - (System.currentTimeMillis() - pausedAt)
                TelemetryWork.scheduleAccessibilityReminder(context, stage, remaining.coerceAtLeast(0L))
            }
        }
    }

    private fun postProtectionPausedNotification(context: Context, stageMinutes: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(
                NotificationChannel(
                    PAUSED_CHANNEL_ID,
                    "Protection paused",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Quiet reminders when Accessibility protection is paused."
                    setSound(null, null)
                    enableVibration(false)
                },
            )
        }
        val settingsIntent = Intent(context, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_OPEN_ACCESSIBILITY_SETTINGS, true)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP,
            )
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            PAUSED_NOTIFICATION_REQUEST_CODE,
            settingsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val reminder = when (stageMinutes) {
            2 -> "2 minutes paused. Tap to restore app protection."
            5 -> "5 minutes paused. App rules remain paused until restored."
            15 -> "15 minutes paused. Tap to restore app protection."
            else -> "App rules are paused. Tap to restore Accessibility."
        }
        val notification = NotificationCompat.Builder(context, PAUSED_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_shield)
            .setColor(0xFF0F766E.toInt())
            .setContentTitle("Protection paused · Tap to restore")
            .setContentText(reminder)
            .setContentIntent(pendingIntent)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(PAUSED_NOTIFICATION_ID, notification)
        } catch (error: SecurityException) {
            Log.w(TAG, "Protection-paused notification blocked by OS permission.", error)
        }
    }

    private fun reminderPreferenceKey(stageMinutes: Int): String? = when (stageMinutes) {
        2 -> REMINDER_2_MINUTES_SENT
        5 -> REMINDER_5_MINUTES_SENT
        15 -> REMINDER_15_MINUTES_SENT
        else -> null
    }

    private fun recordPermissionState(
        preferences: android.content.SharedPreferences,
        key: String,
        enabled: Boolean,
        eventType: String,
        details: String,
        restoredEventType: String,
        restoredDetails: String,
    ) {
        val wasEnabled = preferences.getBoolean(key, true)
        if (!enabled && wasEnabled) {
            queueEvent(preferences, PendingWatchdogEvent(eventType, details))
        } else if (enabled && !wasEnabled) {
            queueEvent(preferences, PendingWatchdogEvent(restoredEventType, restoredDetails))
        }
        preferences.edit().putBoolean(key, enabled).apply()
    }

    private fun queueEvent(
        preferences: android.content.SharedPreferences,
        event: PendingWatchdogEvent,
    ) {
        val storageKey = event.storageKey ?: pendingKey(event.eventType)
        if (!preferences.contains(storageKey)) {
            preferences.edit()
                .putString(storageKey, event.details)
                .apply()
        }
    }

    private fun pendingEvents(
        preferences: android.content.SharedPreferences,
    ): List<PendingWatchdogEvent> =
        EVENT_TYPES.mapNotNull { eventType ->
            preferences.getString(pendingKey(eventType), null)?.let { details ->
                PendingWatchdogEvent(eventType, details)
            }
        } + preferences.getString(PENDING_ESCALATED_EVENT, null)?.let { details ->
            listOf(
                PendingWatchdogEvent(
                    eventType = "ACCESSIBILITY_DISABLED",
                    details = details,
                    storageKey = PENDING_ESCALATED_EVENT,
                ),
            )
        }.orEmpty()

    private fun pendingKey(eventType: String): String = "pending_$eventType"

    private const val KEY_WALL_TIME = "last_wall_time"
    private const val KEY_ELAPSED_TIME = "last_elapsed_time"
    private const val KEY_ZONE_ID = "last_zone_id"
    private const val KEY_LAST_CLOCK_ALERT = "last_clock_alert"
    private const val CLOCK_ALERT_DISPLAY_MS = 24 * 60 * 60 * 1000L
    private val EVENT_TYPES = listOf(
        "USAGE_ACCESS_DISABLED",
        "USAGE_ACCESS_RESTORED",
        "ACCESSIBILITY_DISABLED",
        "ACCESSIBILITY_RESTORED",
        "CLOCK_TAMPERED",
    )
}
