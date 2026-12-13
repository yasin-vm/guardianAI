package com.guardianai.app.data

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.app.usage.UsageEvents
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Process
import androidx.room.withTransaction
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

object UsageAccess {
    fun isGranted(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (android.os.Build.VERSION.SDK_INT >= 29) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }
}

object UsageCollector {
    fun foregroundPackage(context: Context): String? {
        val manager = context.getSystemService(Context.USAGE_STATS_SERVICE)
            as UsageStatsManager
        val now = System.currentTimeMillis()
        val events = manager.queryEvents(now - FOREGROUND_LOOKBACK_MS, now)
        val event = UsageEvents.Event()
        var foregroundPackage: String? = null
        var lastForegroundAt = 0L
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val isForeground = if (android.os.Build.VERSION.SDK_INT >= 29) {
                event.eventType == UsageEvents.Event.ACTIVITY_RESUMED
            } else {
                @Suppress("DEPRECATION")
                event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
            }
            val isBackground = if (android.os.Build.VERSION.SDK_INT >= 29) {
                event.eventType == UsageEvents.Event.ACTIVITY_PAUSED
            } else {
                @Suppress("DEPRECATION")
                event.eventType == UsageEvents.Event.MOVE_TO_BACKGROUND
            }
            when {
                isForeground -> {
                    foregroundPackage = event.packageName
                    lastForegroundAt = event.timeStamp
                }
                isBackground && event.packageName == foregroundPackage -> {
                    foregroundPackage = null
                }
            }
        }
        return foregroundPackage?.takeIf {
            now - lastForegroundAt <= FOREGROUND_LOOKBACK_MS &&
                it != context.packageName
        }
    }

    suspend fun collectToday(context: Context, database: TelemetryDatabase): Int {
        val manager = context.getSystemService(Context.USAGE_STATS_SERVICE)
            as UsageStatsManager
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val startOfDay = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val now = System.currentTimeMillis()
        val stats = manager.queryUsageStats(
            UsageStatsManager.INTERVAL_DAILY,
            startOfDay,
            now,
        ).orEmpty()
        val dao = database.telemetryDao()
        var savedCount = 0

        database.withTransaction {
            for (stat in stats) {
                if (stat.packageName == context.packageName) continue
                val cumulativeTime = stat.totalTimeInForeground
                if (cumulativeTime <= 0) continue

                val previous = dao.getSnapshot(stat.packageName, today.toString())
                val previousTime = previous?.cumulativeTimeMs ?: 0L
                val deltaMins = ((cumulativeTime - previousTime).coerceAtLeast(0L) / 60_000L)
                    .toInt()
                dao.saveSnapshot(
                    UsageSnapshot(
                        packageName = stat.packageName,
                        dayKey = today.toString(),
                        cumulativeTimeMs = maxOf(previousTime, cumulativeTime),
                    ),
                )
                if (deltaMins == 0) continue

                val appInfo = try {
                    context.packageManager.getApplicationInfo(stat.packageName, 0)
                } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
                    null
                }
                val appName = appInfo?.let(context.packageManager::getApplicationLabel)
                    ?.toString()
                    ?: stat.packageName
                dao.insertEvent(
                    LocalUsageEvent(
                        appName = appName,
                        packageName = stat.packageName,
                        category = appInfo?.category?.toUsageCategory() ?: "other",
                        durationMins = deltaMins,
                        recordedAt = now,
                    ),
                )
                savedCount += 1
            }
        }
        return savedCount
    }

    fun recordedAtIso(epochMillis: Long): String = Instant.ofEpochMilli(epochMillis).toString()

    private const val FOREGROUND_LOOKBACK_MS = 60_000L

    private fun Int.toUsageCategory(): String = when (this) {
        ApplicationInfo.CATEGORY_GAME -> "game"
        ApplicationInfo.CATEGORY_SOCIAL -> "social"
        ApplicationInfo.CATEGORY_PRODUCTIVITY -> "productivity"
        ApplicationInfo.CATEGORY_VIDEO -> "entertainment"
        else -> "other"
    }
}
