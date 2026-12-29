package com.guardianai.app.sync

import android.content.Context
import android.os.SystemClock
import com.guardianai.app.data.AccessibilityMonitor
import com.guardianai.app.data.UsageAccess
import com.guardianai.app.data.WatchdogReportRequest
import com.guardianai.app.network.ApiService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.ZoneId
import kotlin.math.abs

data class PendingWatchdogEvent(
    val eventType: String,
    val details: String,
)

object DeviceWatchdog {
    private const val PREFERENCES = "guardian_device_watchdog"
    private const val CLOCK_TAMPER_THRESHOLD_MS = 120_000L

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
            preferences.edit().remove(pendingKey(event.eventType)).apply()
        }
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
        if (!preferences.contains(pendingKey(event.eventType))) {
            preferences.edit()
                .putString(pendingKey(event.eventType), event.details)
                .apply()
        }
    }

    private fun pendingEvents(
        preferences: android.content.SharedPreferences,
    ): List<PendingWatchdogEvent> = EVENT_TYPES.mapNotNull { eventType ->
        preferences.getString(pendingKey(eventType), null)?.let { details ->
            PendingWatchdogEvent(eventType, details)
        }
    }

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
