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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    val className: String? = null,
)

internal data class DailyUsageBucket(
    val packageName: String,
    val firstTimeStamp: Long,
    val totalTimeInForeground: Long,
)

private data class TodayUsageMetrics(
    val foregroundMillisByPackage: Map<String, Long>,
    val launchCountsByPackage: Map<String, Int>,
    val launchCountsAvailable: Boolean,
    val unlockCount: Int?,
)

data class ActiveAppStatus(
    val packageName: String,
    val appName: String,
    val activeSinceEpochMillis: Long,
)

object UsageCollector {
    fun foregroundPackage(context: Context, lookbackMs: Long): String? {
        return activeAppStatus(context, lookbackMs)?.packageName
    }

    fun activeAppStatus(context: Context, lookbackMs: Long): ActiveAppStatus? {
        if (lookbackMs <= 0L || !UsageAccess.isGranted(context)) return null
        val manager = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val query = manager.queryEvents((now - lookbackMs).coerceAtLeast(0L), now)
        val events = mutableListOf<ForegroundUsageEvent>()
        val event = UsageEvents.Event()
        while (query.hasNextEvent()) {
            query.getNextEvent(event)
            val type = eventType(event.eventType) ?: continue
            events += ForegroundUsageEvent(
                packageName = event.packageName,
                timestampMs = event.timeStamp,
                type = type,
                className = event.className,
            )
        }
        val launcherPackage = homeLauncherPackage(context)
        return activeAppStatusFromEvents(
            events,
            (context.getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive,
            buildSet {
                add(context.packageName)
                addAll(SYSTEM_PACKAGES)
                launcherPackage?.let(::add)
            },
        ) { packageName ->
            try {
                context.packageManager.getApplicationLabel(
                    context.packageManager.getApplicationInfo(packageName, 0),
                ).toString()
            } catch (_: Exception) {
                packageName
            }
        }
    }

    fun foregroundPackage(context: Context): String? {
        return foregroundPackage(context, ACTIVE_APP_LOOKBACK_MS)
    }

    fun activeAppStatus(context: Context): ActiveAppStatus? {
        return activeAppStatus(context, ACTIVE_APP_LOOKBACK_MS)
    }

    internal fun activeAppStatusFromEvents(
        events: List<ForegroundUsageEvent>,
        screenInteractiveNow: Boolean,
        excludedPackages: Set<String>,
        appNameForPackage: (String) -> String = { it },
    ): ActiveAppStatus? {
        var foreground: ForegroundUsageEvent? = null
        var screenOn = screenInteractiveNow
        events.sortedBy { it.timestampMs }.forEach { usageEvent ->
            when (usageEvent.type) {
                ForegroundUsageEventType.RESUMED -> {
                    screenOn = true
                    foreground = usageEvent
                }
                ForegroundUsageEventType.PAUSED,
                ForegroundUsageEventType.STOPPED,
                -> {
                    val activeEvent = foreground
                    val sameActivity = usageEvent.className == null ||
                        activeEvent?.className == null ||
                        usageEvent.className == activeEvent.className
                    if (usageEvent.packageName == activeEvent?.packageName && sameActivity) {
                        foreground = null
                    }
                }
                ForegroundUsageEventType.SCREEN_NON_INTERACTIVE -> {
                    screenOn = false
                    foreground = null
                }
                ForegroundUsageEventType.SCREEN_INTERACTIVE -> screenOn = true
                ForegroundUsageEventType.KEYGUARD_SHOWN,
                ForegroundUsageEventType.DEVICE_SHUTDOWN,
                -> {
                    foreground = null
                    screenOn = false
                }
                else -> Unit
            }
        }
        val active = foreground ?: return null
        val packageName = active.packageName ?: return null
        if (!screenInteractiveNow || !screenOn || packageName in excludedPackages) return null
        return ActiveAppStatus(
            packageName = packageName,
            appName = appNameForPackage(packageName),
            activeSinceEpochMillis = active.timestampMs,
        )
    }

    private fun eventType(eventType: Int): ForegroundUsageEventType? =
        when (eventType) {
            UsageEvents.Event.ACTIVITY_RESUMED -> ForegroundUsageEventType.RESUMED
            UsageEvents.Event.ACTIVITY_PAUSED -> ForegroundUsageEventType.PAUSED
            UsageEvents.Event.ACTIVITY_STOPPED -> ForegroundUsageEventType.STOPPED
            UsageEvents.Event.SCREEN_INTERACTIVE -> ForegroundUsageEventType.SCREEN_INTERACTIVE
            UsageEvents.Event.SCREEN_NON_INTERACTIVE ->
                ForegroundUsageEventType.SCREEN_NON_INTERACTIVE
            UsageEvents.Event.KEYGUARD_SHOWN -> ForegroundUsageEventType.KEYGUARD_SHOWN
            UsageEvents.Event.KEYGUARD_HIDDEN -> ForegroundUsageEventType.KEYGUARD_HIDDEN
            UsageEvents.Event.DEVICE_SHUTDOWN -> ForegroundUsageEventType.DEVICE_SHUTDOWN
            else -> {
                @Suppress("DEPRECATION")
                when (eventType) {
                    UsageEvents.Event.MOVE_TO_FOREGROUND -> ForegroundUsageEventType.RESUMED
                    UsageEvents.Event.MOVE_TO_BACKGROUND -> ForegroundUsageEventType.PAUSED
                    else -> null
                }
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
        var activeClassName: String? = null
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
            activeClassName = null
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
                        val packageName = usageEvent.packageName
                        if (packageName == null) {
                            closeActiveSession(timestampMs)
                            return@forEach
                        }
                        if (packageName in excludedPackages) {
                            closeActiveSession(timestampMs)
                            screenOn = true
                            return@forEach
                        }

                        screenOn = true
                        keyguardShown = false
                        if (packageName == activePackage) {
                            activeClassName = usageEvent.className
                        } else {
                            closeActiveSession(timestampMs)
                            activePackage = packageName
                            activeClassName = usageEvent.className
                            activeSinceMs = maxOf(startOfDayMs, timestampMs)
                        }
                    }
                    ForegroundUsageEventType.PAUSED,
                    ForegroundUsageEventType.STOPPED,
                    -> {
                        val sameActivity = usageEvent.className == null ||
                            activeClassName == null ||
                            usageEvent.className == activeClassName
                        if (usageEvent.packageName == activePackage && sameActivity) {
                            closeActiveSession(timestampMs)
                        }
                    }
                    ForegroundUsageEventType.SCREEN_NON_INTERACTIVE,
                    ForegroundUsageEventType.KEYGUARD_SHOWN,
                    ForegroundUsageEventType.DEVICE_SHUTDOWN,
                    ForegroundUsageEventType.DEVICE_STARTUP,
                    -> {
                        closeActiveSession(timestampMs)
                        screenOn = false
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

    internal fun calculateTodayLaunchCounts(
        events: List<ForegroundUsageEvent>,
        startOfDayMs: Long,
        nowMs: Long,
        excludedPackages: Set<String>,
    ): Map<String, Int> {
        val counts = mutableMapOf<String, Int>()
        var previousForegroundPackage: String? = null
        events.asSequence()
            .filter { it.timestampMs in startOfDayMs..nowMs }
            .sortedBy { it.timestampMs }
            .filter { it.type == ForegroundUsageEventType.RESUMED }
            .forEach { usageEvent ->
                val packageName = usageEvent.packageName ?: return@forEach
                if (packageName != previousForegroundPackage &&
                    packageName !in excludedPackages
                ) {
                    counts[packageName] = (counts[packageName] ?: 0) + 1
                }
                previousForegroundPackage = packageName
            }
        return counts
    }

    internal fun calculateTodayUnlockCount(
        events: List<ForegroundUsageEvent>,
        startOfDayMs: Long,
        nowMs: Long,
    ): Int = events.count {
        it.type == ForegroundUsageEventType.KEYGUARD_HIDDEN &&
            it.timestampMs in startOfDayMs..nowMs
    }

    suspend fun collectToday(context: Context, database: TelemetryDatabase): Int {
        return withContext(Dispatchers.IO) {
            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)
            val startOfDay = today.atStartOfDay(zone).toInstant().toEpochMilli()
            val now = System.currentTimeMillis()
            val metrics = todayUsageMetrics(context, startOfDay, now)
            val dayKey = today.toString()
            val dao = database.telemetryDao()
            val existingEvents = dao.eventsForDay(dayKey).associateBy { it.packageName }
            val existingSnapshots = dao.snapshotsForDay(dayKey).associateBy { it.packageName }

            database.withTransaction {
                if (metrics.unlockCount != null) {
                    dao.saveDailyDeviceStat(
                        DailyDeviceStatEntity(
                            dayKey = dayKey,
                            unlockCount = metrics.unlockCount,
                            updatedAt = now,
                        ),
                    )
                }
                val packageNames = metrics.foregroundMillisByPackage.keys +
                    metrics.launchCountsByPackage.keys +
                    existingEvents.keys +
                    existingSnapshots.keys
                for (packageName in packageNames) {
                    val cumulativeTime = metrics.foregroundMillisByPackage[packageName] ?: 0L
                    val totalMinutes = roundedUsageMinutes(cumulativeTime)
                    val launchCount = if (metrics.launchCountsAvailable) {
                        metrics.launchCountsByPackage[packageName] ?: 0
                    } else {
                        existingEvents[packageName]?.launchCount
                    }
                    val previousSnapshot = existingSnapshots[packageName]
                    if (totalMinutes == 0 && (launchCount ?: 0) == 0) {
                        dao.deleteDailyEvent(packageName, dayKey)
                        dao.deleteSnapshot(packageName, dayKey)
                        continue
                    }

                    val snapshot = snapshotForCollection(
                        packageName = packageName,
                        dayKey = dayKey,
                        cumulativeTimeMs = cumulativeTime,
                        previous = previousSnapshot,
                    )
                    if (snapshot != previousSnapshot) {
                        dao.saveSnapshot(snapshot)
                    }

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
                                it.launchCount == launchCount &&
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
                            launchCount = launchCount,
                            recordedAt = now,
                            dayKey = dayKey,
                        ),
                    )
                }
            }
            totalUsageMinutes(dao.eventsForDay(dayKey))
        }
    }

    private fun todayForegroundMillisByPackage(
        context: Context,
        startOfDayMs: Long = LocalDate.now(ZoneId.systemDefault())
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli(),
        nowMs: Long = System.currentTimeMillis(),
    ): Map<String, Long> {
        return todayUsageMetrics(context, startOfDayMs, nowMs).foregroundMillisByPackage
    }

    private fun todayUsageMetrics(
        context: Context,
        startOfDayMs: Long,
        nowMs: Long,
    ): TodayUsageMetrics {
        if (!UsageAccess.isGranted(context)) {
            return TodayUsageMetrics(
                foregroundMillisByPackage = emptyMap(),
                launchCountsByPackage = emptyMap(),
                launchCountsAvailable = false,
                unlockCount = null,
            )
        }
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
                        className = event.className,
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
        val launchCounts = calculateTodayLaunchCounts(
            events = foregroundEvents,
            startOfDayMs = startOfDayMs,
            nowMs = nowMs,
            excludedPackages = ignoredPackages,
        )
        val unlockCount = calculateTodayUnlockCount(
            events = foregroundEvents,
            startOfDayMs = startOfDayMs,
            nowMs = nowMs,
        )
        val dailyBuckets = manager.queryUsageStats(
            UsageStatsManager.INTERVAL_DAILY,
            startOfDayMs,
            nowMs,
        ).map { stat ->
            DailyUsageBucket(
                packageName = stat.packageName,
                firstTimeStamp = stat.firstTimeStamp,
                totalTimeInForeground = stat.totalTimeInForeground,
            )
        }
        return TodayUsageMetrics(
            foregroundMillisByPackage = combineTodayForegroundMillis(
                eventTotals = eventTotals,
                dailyBuckets = dailyBuckets,
                startOfDayMs = startOfDayMs,
                nowMs = nowMs,
                excludedPackages = ignoredPackages,
            ),
            launchCountsByPackage = launchCounts,
            launchCountsAvailable = true,
            unlockCount = unlockCount,
        )
    }

    internal fun combineTodayForegroundMillis(
        eventTotals: Map<String, Long>,
        dailyBuckets: List<DailyUsageBucket>,
        startOfDayMs: Long,
        nowMs: Long,
        excludedPackages: Set<String>,
    ): Map<String, Long> {
        val maxTodayMillis = (nowMs - startOfDayMs).coerceAtLeast(0L)
        val dailyBucketTotals = mutableMapOf<String, Long>()
        dailyBuckets.asSequence()
            .filter { it.firstTimeStamp >= startOfDayMs - MINUTE_MS }
            .filterNot { it.packageName in excludedPackages }
            .forEach { bucket ->
                val duration = bucket.totalTimeInForeground.coerceAtLeast(0L)
                dailyBucketTotals[bucket.packageName] =
                    ((dailyBucketTotals[bucket.packageName] ?: 0L) + duration)
                        .coerceAtMost(maxTodayMillis)
            }

        return (eventTotals.keys + dailyBucketTotals.keys)
            .asSequence()
            .filterNot { it in excludedPackages }
            .associateWith { packageName ->
                maxOf(
                    eventTotals[packageName] ?: 0L,
                    dailyBucketTotals[packageName] ?: 0L,
                ).coerceAtMost(maxTodayMillis)
            }
            .filterValues { it > 0L }
    }

    internal fun totalUsageMinutes(events: List<LocalUsageEvent>): Int =
        events.sumOf { it.durationMins }

    @Suppress("DEPRECATION")
    internal fun homeLauncherPackage(context: Context): String? {
        val now = System.currentTimeMillis()
        if (cachedLauncherPackageAt > 0L && now - cachedLauncherPackageAt < LAUNCHER_CACHE_TTL_MS) {
            return cachedLauncherPackage
        }
        val resolved = context.packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            PackageManager.MATCH_DEFAULT_ONLY,
        )?.activityInfo?.packageName
        cachedLauncherPackage = resolved
        cachedLauncherPackageAt = now
        return resolved
    }

    fun recordedAtIso(epochMillis: Long): String = Instant.ofEpochMilli(epochMillis).toString()

    internal fun localDayKey(epochMillis: Long, zoneId: ZoneId): String =
        Instant.ofEpochMilli(epochMillis).atZone(zoneId).toLocalDate().toString()

    internal fun roundedUsageMinutes(durationMs: Long): Int {
        val nonNegativeMillis = durationMs.coerceAtLeast(0L)
        val wholeMinutes = nonNegativeMillis / MINUTE_MS
        val hasRoundedMinute = nonNegativeMillis % MINUTE_MS >= MINUTE_MS / 2
        return (wholeMinutes + if (hasRoundedMinute) 1 else 0)
            .coerceAtMost(Int.MAX_VALUE.toLong())
            .toInt()
    }

    internal fun snapshotForCollection(
        packageName: String,
        dayKey: String,
        cumulativeTimeMs: Long,
        previous: UsageSnapshot?,
    ): UsageSnapshot {
        val total = cumulativeTimeMs.coerceAtLeast(0L)
        val uploaded = if (previous == null || roundedUsageMinutes(total) !=
            roundedUsageMinutes(previous.cumulativeTimeMs)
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
    private const val ACTIVE_APP_LOOKBACK_MS = 2 * 60 * 1000L
    private const val LAUNCHER_CACHE_TTL_MS = 5 * 60 * 1000L
    @Volatile private var cachedLauncherPackage: String? = null
    @Volatile private var cachedLauncherPackageAt = 0L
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
