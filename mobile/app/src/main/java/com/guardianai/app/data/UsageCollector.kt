package com.guardianai.app.data

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.app.usage.UsageEvents
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.PowerManager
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

internal enum class ForegroundUsageEventType {
    RESUMED,
    PAUSED,
    STOPPED,
    SCREEN_INTERACTIVE,
    SCREEN_NON_INTERACTIVE,
    KEYGUARD_SHOWN,
    KEYGUARD_HIDDEN,
    DEVICE_SHUTDOWN,
    DEVICE_STARTUP,
}

internal data class ForegroundUsageEvent(
    val packageName: String?,
    val timestampMs: Long,
    val type: ForegroundUsageEventType,
)

object UsageCollector {
    fun foregroundPackage(context: Context): String? {
        val manager = context.getSystemService(Context.USAGE_STATS_SERVICE)
            as UsageStatsManager
        val now = System.currentTimeMillis()
        val events = manager.queryEvents(now - FOREGROUND_LOOKBACK_MS, now)
        val event = UsageEvents.Event()
        var foregroundPackage: String? = null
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
                }
                isBackground && event.packageName == foregroundPackage -> {
                    foregroundPackage = null
                }
            }
        }
        return foregroundPackage?.takeIf {
            it != context.packageName
        }
    }

    fun todayMinutesForPackage(context: Context, packageName: String): Int {
        if (packageName.isBlank()) return 0
        val totalMillis = todayForegroundMillisByPackage(context)[packageName] ?: 0L
        return (totalMillis / MINUTE_MS)
            .coerceAtMost(Int.MAX_VALUE.toLong())
            .toInt()
    }

    internal fun calculateTodayForegroundMillis(
        events: List<ForegroundUsageEvent>,
        startOfDayMs: Long,
        nowMs: Long,
        excludedPackages: Set<String>,
        isInteractiveNow: Boolean,
    ): Map<String, Long> {
        val eventWindowStart = maxOf(0L, startOfDayMs - FOREGROUND_LOOKBACK_MS)
        val totals = mutableMapOf<String, Long>()
        var activePackage: String? = null
        var activeSinceMs: Long? = null
        var screenOn = isInteractiveNow
        var keyguardShown = false

        fun closeActiveSession(timestampMs: Long) {
            val packageName = activePackage ?: return
            val startedAt = activeSinceMs ?: return
            val endedAt = timestampMs.coerceIn(startOfDayMs, nowMs)
            if (endedAt > startedAt) {
                totals[packageName] = (totals[packageName] ?: 0L) + endedAt - startedAt
            }
            activePackage = null
            activeSinceMs = null
        }

        events.asSequence()
            .sortedBy { it.timestampMs }
            .forEach { usageEvent ->
                val timestampMs = usageEvent.timestampMs
                if (timestampMs !in eventWindowStart..nowMs) {
                    return@forEach
                }
                when (usageEvent.type) {
                    ForegroundUsageEventType.RESUMED -> {
                        closeActiveSession(timestampMs)
                        val packageName = usageEvent.packageName ?: return@forEach
                        screenOn = true
                        if (!keyguardShown && packageName !in excludedPackages) {
                            activePackage = packageName
                            activeSinceMs = maxOf(startOfDayMs, timestampMs)
                        }
                    }
                    ForegroundUsageEventType.PAUSED,
                    ForegroundUsageEventType.STOPPED,
                    ForegroundUsageEventType.SCREEN_NON_INTERACTIVE,
                    ForegroundUsageEventType.KEYGUARD_SHOWN,
                    ForegroundUsageEventType.DEVICE_SHUTDOWN,
                    ForegroundUsageEventType.DEVICE_STARTUP,
                    -> {
                        closeActiveSession(timestampMs)
                        when (usageEvent.type) {
                            ForegroundUsageEventType.SCREEN_NON_INTERACTIVE,
                            ForegroundUsageEventType.KEYGUARD_SHOWN,
                            ForegroundUsageEventType.DEVICE_SHUTDOWN,
                            ForegroundUsageEventType.DEVICE_STARTUP,
                            -> screenOn = false
                            else -> Unit
                        }
                        if (usageEvent.type == ForegroundUsageEventType.KEYGUARD_SHOWN) {
                            keyguardShown = true
                        }
                        if (usageEvent.type == ForegroundUsageEventType.DEVICE_STARTUP) {
                            keyguardShown = false
                        }
                    }
                    ForegroundUsageEventType.SCREEN_INTERACTIVE -> {
                        screenOn = true
                    }
                    ForegroundUsageEventType.KEYGUARD_HIDDEN -> {
                        keyguardShown = false
                    }
                }
            }

        val openPackage = activePackage
        val openSince = activeSinceMs
        if (openPackage != null && openSince != null &&
            screenOn && isInteractiveNow && !keyguardShown
        ) {
            val elapsedMs = (nowMs - openSince).coerceAtLeast(0L)
            if (elapsedMs > 0L) {
                totals[openPackage] = (totals[openPackage] ?: 0L) + elapsedMs
            }
        }
        val maxTodayMillis = (nowMs - startOfDayMs).coerceAtLeast(0L)
        return totals.mapValues { (_, milliseconds) ->
            milliseconds.coerceAtMost(maxTodayMillis)
        }.filterValues { it > 0L }
    }

    suspend fun collectToday(context: Context, database: TelemetryDatabase): Int {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val startOfDay = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val now = System.currentTimeMillis()
        val todayUsageMillis = todayForegroundMillisByPackage(context, startOfDay, now)
        val dayKey = today.toString()
        val dao = database.telemetryDao()
        val existingEvents = dao.eventsForDay(dayKey).associateBy { it.packageName }
        val existingSnapshots = dao.snapshotsForDay(dayKey).associateBy { it.packageName }
        val effectiveUsageMillis = todayUsageMillis.toMutableMap()
        existingSnapshots.forEach { (packageName, snapshot) ->
            effectiveUsageMillis[packageName] = maxOf(
                effectiveUsageMillis[packageName] ?: 0L,
                snapshot.cumulativeTimeMs,
            )
        }
        var savedCount = 0

        database.withTransaction {
            for ((packageName, cumulativeTime) in effectiveUsageMillis) {
                if (cumulativeTime <= 0) continue

                val totalMinutes = roundedUsageMinutes(cumulativeTime)
                val previousSnapshot = existingSnapshots[packageName]
                if (previousSnapshot == null ||
                    cumulativeTime > previousSnapshot.cumulativeTimeMs
                ) {
                    dao.saveSnapshot(
                        snapshotForCollection(
                            packageName = packageName,
                            dayKey = dayKey,
                            cumulativeTimeMs = cumulativeTime,
                            previous = previousSnapshot,
                        ),
                    )
                }
                if (totalMinutes == 0) continue

                val appInfo = try {
                    context.packageManager.getApplicationInfo(packageName, 0)
                } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
                    null
                }
                val appName = appInfo?.let(context.packageManager::getApplicationLabel)
                    ?.toString()
                    ?: packageName
                val category = appInfo?.category?.toUsageCategory() ?: "other"
                if (existingEvents[packageName]?.let {
                        it.durationMins == totalMinutes &&
                            it.appName == appName &&
                            it.category == category
                    } == true
                ) {
                    continue
                }
                dao.upsertDailyEvent(
                    LocalUsageEvent(
                        appName = appName,
                        packageName = packageName,
                        category = category,
                        durationMins = totalMinutes,
                        recordedAt = now,
                        dayKey = dayKey,
                    ),
                )
                savedCount += 1
            }
        }
        return savedCount
    }

    private fun todayForegroundMillisByPackage(
        context: Context,
        startOfDayMs: Long = LocalDate.now(ZoneId.systemDefault())
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli(),
        nowMs: Long = System.currentTimeMillis(),
    ): Map<String, Long> {
        if (!UsageAccess.isGranted(context)) return emptyMap()
        val manager = context.getSystemService(Context.USAGE_STATS_SERVICE)
            as UsageStatsManager
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val eventWindowStart = maxOf(0L, startOfDayMs - FOREGROUND_LOOKBACK_MS)
        val ignoredPackages = buildSet {
            add(context.packageName)
            addAll(SYSTEM_PACKAGES)
            homeLauncherPackage(context)?.let(::add)
        }
        val usageEvents = manager.queryEvents(eventWindowStart, nowMs)
        val event = UsageEvents.Event()
        val foregroundEvents = buildList<ForegroundUsageEvent> {
            while (usageEvents.hasNextEvent()) {
                usageEvents.getNextEvent(event)
                val type = when (event.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> ForegroundUsageEventType.RESUMED
                    UsageEvents.Event.ACTIVITY_PAUSED -> ForegroundUsageEventType.PAUSED
                    UsageEvents.Event.ACTIVITY_STOPPED -> ForegroundUsageEventType.STOPPED
                    UsageEvents.Event.SCREEN_INTERACTIVE ->
                        ForegroundUsageEventType.SCREEN_INTERACTIVE
                    UsageEvents.Event.SCREEN_NON_INTERACTIVE ->
                        ForegroundUsageEventType.SCREEN_NON_INTERACTIVE
                    UsageEvents.Event.KEYGUARD_SHOWN ->
                        ForegroundUsageEventType.KEYGUARD_SHOWN
                    UsageEvents.Event.KEYGUARD_HIDDEN ->
                        ForegroundUsageEventType.KEYGUARD_HIDDEN
                    UsageEvents.Event.DEVICE_SHUTDOWN ->
                        ForegroundUsageEventType.DEVICE_SHUTDOWN
                    UsageEvents.Event.DEVICE_STARTUP ->
                        ForegroundUsageEventType.DEVICE_STARTUP
                    else -> {
                        @Suppress("DEPRECATION")
                        when (event.eventType) {
                            UsageEvents.Event.MOVE_TO_FOREGROUND ->
                                ForegroundUsageEventType.RESUMED
                            UsageEvents.Event.MOVE_TO_BACKGROUND ->
                                ForegroundUsageEventType.PAUSED
                            else -> continue
                        }
                    }
                }
                add(
                    ForegroundUsageEvent(
                        packageName = event.packageName,
                        timestampMs = event.timeStamp,
                        type = type,
                    ),
                )
            }
        }
        val eventTotals = calculateTodayForegroundMillis(
            events = foregroundEvents,
            startOfDayMs = startOfDayMs,
            nowMs = nowMs,
            excludedPackages = ignoredPackages,
            isInteractiveNow = powerManager.isInteractive,
        )
        val aggregateTotals = manager.queryAndAggregateUsageStats(startOfDayMs, nowMs)
            .values
            .asSequence()
            .filter { it.packageName !in ignoredPackages }
            .associate { it.packageName to it.totalTimeInForeground.coerceAtLeast(0L) }
        return mergeUsageSources(
            eventTotals = eventTotals,
            aggregateTotals = aggregateTotals,
            elapsedSinceMidnightMs = (nowMs - startOfDayMs).coerceAtLeast(0L),
        )
    }

    @Suppress("DEPRECATION")
    private fun homeLauncherPackage(context: Context): String? =
        context.packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            PackageManager.MATCH_DEFAULT_ONLY,
        )?.activityInfo?.packageName

    fun recordedAtIso(epochMillis: Long): String = Instant.ofEpochMilli(epochMillis).toString()

    internal fun roundedUsageMinutes(durationMs: Long): Int {
        val nonNegativeMillis = durationMs.coerceAtLeast(0L)
        val wholeMinutes = nonNegativeMillis / MINUTE_MS
        val hasRoundedMinute = nonNegativeMillis % MINUTE_MS >= MINUTE_MS / 2
        return (wholeMinutes + if (hasRoundedMinute) 1 else 0)
            .coerceAtMost(Int.MAX_VALUE.toLong())
            .toInt()
    }

    internal fun mergeUsageSources(
        eventTotals: Map<String, Long>,
        aggregateTotals: Map<String, Long>,
        elapsedSinceMidnightMs: Long,
    ): Map<String, Long> {
        val packageNames = eventTotals.keys + aggregateTotals.keys
        val elapsedToday = elapsedSinceMidnightMs.coerceAtLeast(0L)
        return packageNames.associateWith { packageName ->
            maxOf(
                eventTotals[packageName] ?: 0L,
                aggregateTotals[packageName] ?: 0L,
            ).coerceAtMost(elapsedToday)
        }.filterValues { it > 0L }
    }

    internal fun snapshotForCollection(
        packageName: String,
        dayKey: String,
        cumulativeTimeMs: Long,
        previous: UsageSnapshot?,
    ): UsageSnapshot {
        val total = maxOf(cumulativeTimeMs, previous?.cumulativeTimeMs ?: 0L)
        val uploaded = if (
            previous == null ||
            roundedUsageMinutes(total) > roundedUsageMinutes(previous.cumulativeTimeMs)
        ) {
            false
        } else {
            previous.uploaded
        }
        return UsageSnapshot(
            packageName = packageName,
            dayKey = dayKey,
            cumulativeTimeMs = total,
            uploaded = uploaded,
        )
    }

    private const val FOREGROUND_LOOKBACK_MS = 24 * 60 * 60 * 1000L
    private const val MINUTE_MS = 60_000L
    private val SYSTEM_PACKAGES = setOf("com.android.systemui", "android")

    private fun Int.toUsageCategory(): String = when (this) {
        ApplicationInfo.CATEGORY_GAME -> "game"
        ApplicationInfo.CATEGORY_SOCIAL -> "social"
        ApplicationInfo.CATEGORY_PRODUCTIVITY -> "productivity"
        ApplicationInfo.CATEGORY_VIDEO -> "entertainment"
        else -> "other"
    }
}
