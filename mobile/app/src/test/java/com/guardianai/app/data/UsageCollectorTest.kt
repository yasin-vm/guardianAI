package com.guardianai.app.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class UsageCollectorTest {
    @Test
    fun localUsageDayKeyChangesAtMidnightWithoutChangingPriorDayKey() {
        val zone = ZoneId.of("Asia/Kolkata")
        val justBeforeMidnight = Instant.parse("2026-12-17T18:29:59Z").toEpochMilli()
        val justAfterMidnight = Instant.parse("2026-12-17T18:30:00Z").toEpochMilli()

        assertEquals("2026-12-17", UsageCollector.localDayKey(justBeforeMidnight, zone))
        assertEquals("2026-12-18", UsageCollector.localDayKey(justAfterMidnight, zone))
    }

    @Test
    fun activeAppStatusKeepsExactTimestampFromLastResumedEventAndLabel() {
        val resumedAt = DAY_START + 17 * MINUTE + 23_456L
        val active = UsageCollector.activeAppStatusFromEvents(
            events = listOf(
                ForegroundUsageEvent(
                    TARGET_PACKAGE,
                    DAY_START + 4 * MINUTE,
                    ForegroundUsageEventType.RESUMED,
                ),
                ForegroundUsageEvent(
                    TARGET_PACKAGE,
                    resumedAt,
                    ForegroundUsageEventType.RESUMED,
                ),
            ),
            screenInteractiveNow = true,
            excludedPackages = IGNORED_PACKAGES,
            appNameForPackage = { "Study" },
        )

        assertEquals(TARGET_PACKAGE, active?.packageName)
        assertEquals("Study", active?.appName)
        assertEquals(resumedAt, active?.activeSinceEpochMillis)
    }

    @Test
    fun foregroundPackageIsNullWhenLatestResumedEventIsHomeOrScreenOff() {
        val launcherEvent = ForegroundUsageEvent(
            LAUNCHER_PACKAGE,
            DAY_START + 3 * MINUTE,
            ForegroundUsageEventType.RESUMED,
        )
        val activeEvent = event(2, ForegroundUsageEventType.RESUMED)

        assertEquals(
            null,
            UsageCollector.activeAppStatusFromEvents(
                listOf(activeEvent, launcherEvent),
                screenInteractiveNow = true,
                excludedPackages = IGNORED_PACKAGES,
            ),
        )
        assertEquals(
            null,
            UsageCollector.activeAppStatusFromEvents(
                listOf(
                    activeEvent,
                    screenEvent(3, ForegroundUsageEventType.SCREEN_NON_INTERACTIVE),
                ),
                screenInteractiveNow = false,
                excludedPackages = IGNORED_PACKAGES,
            ),
        )
    }

    @Test
    fun resumedAndPausedEventsCountWithoutScreenInteractiveEvent() {
        val totals = UsageCollector.calculateTodayForegroundMillis(
            events = listOf(
                event(atMinute = 5, type = ForegroundUsageEventType.RESUMED),
                event(atMinute = 6, type = ForegroundUsageEventType.PAUSED),
            ),
            startOfDayMs = DAY_START,
            nowMs = DAY_START + 10 * MINUTE,
            excludedPackages = IGNORED_PACKAGES,
            isInteractiveNow = false,
        )

        assertEquals(MINUTE, totals[TARGET_PACKAGE])
    }

    @Test
    fun partialMinuteUsageRoundsAtThirtySeconds() {
        assertEquals(1, UsageCollector.roundedUsageMinutes(59 * 1_000L))
        assertEquals(1, UsageCollector.roundedUsageMinutes(30 * 1_000L))
        assertEquals(0, UsageCollector.roundedUsageMinutes(29 * 1_000L))
    }

    @Test
    fun changedRoundedDailyTotalMarksItsSnapshotForUpload() {
        val previous = UsageSnapshot(
            packageName = TARGET_PACKAGE,
            dayKey = "2026-12-16",
            cumulativeTimeMs = 3 * MINUTE,
            uploaded = true,
        )

        val updated = UsageCollector.snapshotForCollection(
            packageName = TARGET_PACKAGE,
            dayKey = previous.dayKey,
            cumulativeTimeMs = MINUTE,
            previous = previous,
        )

        assertEquals(MINUTE, updated.cumulativeTimeMs)
        assertEquals(false, updated.uploaded)
    }

    @Test
    fun usageMatchesForegroundEventsFromMidnightToNow() {
        val totals = UsageCollector.calculateTodayForegroundMillis(
            events = listOf(
                event(atMinute = -10, type = ForegroundUsageEventType.RESUMED),
                event(atMinute = 20, type = ForegroundUsageEventType.PAUSED),
                event(atMinute = 30, type = ForegroundUsageEventType.RESUMED),
                event(atMinute = 50, type = ForegroundUsageEventType.PAUSED),
                event(atMinute = 55, type = ForegroundUsageEventType.RESUMED),
            ),
            startOfDayMs = DAY_START,
            nowMs = DAY_START + 40 * MINUTE,
            excludedPackages = IGNORED_PACKAGES,
            isInteractiveNow = true,
        )

        assertEquals(30 * MINUTE, totals[TARGET_PACKAGE])
    }

    @Test
    fun activeForegroundSessionCountsWithoutPauseEvent() {
        val now = DAY_START + 35 * MINUTE
        val totals = UsageCollector.calculateTodayForegroundMillis(
            events = listOf(
                screenEvent(atMinute = 0, type = ForegroundUsageEventType.SCREEN_INTERACTIVE),
                event(atMinute = 5, type = ForegroundUsageEventType.RESUMED),
            ),
            startOfDayMs = DAY_START,
            nowMs = now,
            excludedPackages = IGNORED_PACKAGES,
            isInteractiveNow = true,
        )

        assertEquals(30 * MINUTE, totals[TARGET_PACKAGE])
    }

    @Test
    fun sessionCrossingMidnightCountsOnlyTimeFromToday() {
        val totals = UsageCollector.calculateTodayForegroundMillis(
            events = listOf(
                screenEvent(atMinute = -11, type = ForegroundUsageEventType.SCREEN_INTERACTIVE),
                ForegroundUsageEvent(
                    packageName = TARGET_PACKAGE,
                    timestampMs = DAY_START - 10 * MINUTE,
                    type = ForegroundUsageEventType.RESUMED,
                ),
            ),
            startOfDayMs = DAY_START,
            nowMs = DAY_START + 10 * MINUTE,
            excludedPackages = IGNORED_PACKAGES,
            isInteractiveNow = true,
        )

        assertEquals(10 * MINUTE, totals[TARGET_PACKAGE])
    }

    @Test
    fun completedAndLiveSessionsReevaluateTheDailyLimit() {
        val now = DAY_START + 40 * MINUTE
        val totals = UsageCollector.calculateTodayForegroundMillis(
            events = listOf(
                screenEvent(atMinute = 0, type = ForegroundUsageEventType.SCREEN_INTERACTIVE),
                event(atMinute = 5, type = ForegroundUsageEventType.RESUMED),
                event(atMinute = 15, type = ForegroundUsageEventType.PAUSED),
                event(atMinute = 20, type = ForegroundUsageEventType.RESUMED),
            ),
            startOfDayMs = DAY_START,
            nowMs = now,
            excludedPackages = IGNORED_PACKAGES,
            isInteractiveNow = true,
        )
        val liveMillis = totals[TARGET_PACKAGE] ?: 0L
        val liveMinutes = (liveMillis / MINUTE).toInt()
        val policy = CachedPolicyEntity(
            childUserId = 1,
            packageName = TARGET_PACKAGE,
            appName = "Example",
            timeLimitMins = 30,
            isBlocked = false,
            updatedAt = "2026-12-13T00:00:00Z",
        )

        assertEquals(30 * MINUTE, liveMillis)
        assertEquals(null, AppPolicyEnforcement.reason(policy, liveMinutes - 1))
        assertEquals(
            PolicyBlockReason.TIME_LIMIT_REACHED,
            AppPolicyEnforcement.reason(policy, liveMinutes),
        )
    }

    @Test
    fun guardianAppAndPreviousDayUsageAreExcludedFromTodayTotals() {
        val totals = UsageCollector.calculateTodayForegroundMillis(
            events = listOf(
                ForegroundUsageEvent(
                    packageName = TARGET_PACKAGE,
                    timestampMs = DAY_START - 2 * MINUTE,
                    type = ForegroundUsageEventType.RESUMED,
                ),
                event(atMinute = 10, type = ForegroundUsageEventType.PAUSED),
                ForegroundUsageEvent(
                    packageName = GUARDIAN_PACKAGE,
                    timestampMs = DAY_START + 12 * MINUTE,
                    type = ForegroundUsageEventType.RESUMED,
                ),
                ForegroundUsageEvent(
                    packageName = LAUNCHER_PACKAGE,
                    timestampMs = DAY_START + 13 * MINUTE,
                    type = ForegroundUsageEventType.RESUMED,
                ),
                ForegroundUsageEvent(
                    packageName = "com.android.systemui",
                    timestampMs = DAY_START + 14 * MINUTE,
                    type = ForegroundUsageEventType.RESUMED,
                ),
                ForegroundUsageEvent(
                    packageName = "android",
                    timestampMs = DAY_START + 15 * MINUTE,
                    type = ForegroundUsageEventType.RESUMED,
                ),
            ),
            startOfDayMs = DAY_START,
            nowMs = DAY_START + 20 * MINUTE,
            excludedPackages = IGNORED_PACKAGES,
            isInteractiveNow = true,
        )

        assertEquals(10 * MINUTE, totals[TARGET_PACKAGE])
        assertEquals(false, totals.containsKey(GUARDIAN_PACKAGE))
        assertEquals(false, totals.containsKey(LAUNCHER_PACKAGE))
        assertEquals(false, totals.containsKey("com.android.systemui"))
        assertEquals(false, totals.containsKey("android"))
    }

    @Test
    fun dailyUsageBucketsRejectYesterdayAndMergeWithEventTotals() {
        val now = DAY_START + 60 * MINUTE
        val totals = UsageCollector.combineTodayForegroundMillis(
            eventTotals = mapOf(
                TARGET_PACKAGE to 12 * MINUTE,
                "com.example.events_only" to 45 * MINUTE,
            ),
            dailyBuckets = listOf(
                DailyUsageBucket(
                    packageName = TARGET_PACKAGE,
                    firstTimeStamp = DAY_START - MINUTE,
                    totalTimeInForeground = 20 * MINUTE,
                ),
                DailyUsageBucket(
                    packageName = "com.example.yesterday",
                    firstTimeStamp = DAY_START - MINUTE - 1L,
                    totalTimeInForeground = 50 * MINUTE,
                ),
                DailyUsageBucket(
                    packageName = "com.example.today",
                    firstTimeStamp = DAY_START,
                    totalTimeInForeground = 90 * MINUTE,
                ),
                DailyUsageBucket(
                    packageName = GUARDIAN_PACKAGE,
                    firstTimeStamp = DAY_START,
                    totalTimeInForeground = MINUTE,
                ),
            ),
            startOfDayMs = DAY_START,
            nowMs = now,
            excludedPackages = IGNORED_PACKAGES,
        )

        assertEquals(
            mapOf(
                TARGET_PACKAGE to 20 * MINUTE,
                "com.example.events_only" to 45 * MINUTE,
                "com.example.today" to 60 * MINUTE,
            ),
            totals,
        )
    }

    @Test
    fun multiDayIntervalBucketNeverLeaksYesterdayMinutesIntoToday() {
        val now = DAY_START + 30 * MINUTE
        val totals = UsageCollector.combineTodayForegroundMillis(
            eventTotals = mapOf(TARGET_PACKAGE to 5 * MINUTE),
            dailyBuckets = listOf(
                DailyUsageBucket(
                    packageName = TARGET_PACKAGE,
                    firstTimeStamp = DAY_START - 2 * 60 * MINUTE,
                    totalTimeInForeground = 120 * MINUTE,
                ),
                DailyUsageBucket(
                    packageName = "com.example.yesterday_heavy",
                    firstTimeStamp = DAY_START - 60 * MINUTE,
                    totalTimeInForeground = 240 * MINUTE,
                ),
            ),
            startOfDayMs = DAY_START,
            nowMs = now,
            excludedPackages = IGNORED_PACKAGES,
        )

        assertEquals(mapOf(TARGET_PACKAGE to 5 * MINUTE), totals)
    }

    @Test
    fun childAndParentTotalsMatchThePersistedRoundedAppRows() {
        val todayRows = listOf(
            LocalUsageEvent(
                appName = "Study",
                packageName = TARGET_PACKAGE,
                category = "productivity",
                durationMins = UsageCollector.roundedUsageMinutes(29 * MINUTE + 30_000L),
                recordedAt = DAY_START,
                dayKey = "1970-01-04",
            ),
            LocalUsageEvent(
                appName = "Video",
                packageName = "com.example.video",
                category = "entertainment",
                durationMins = UsageCollector.roundedUsageMinutes(30 * MINUTE + 30_000L),
                recordedAt = DAY_START,
                dayKey = "1970-01-04",
            ),
        )

        val childTotal = UsageCollector.totalUsageMinutes(todayRows)
        val parentTotal = todayRows.sumOf { it.durationMins }

        assertEquals(61, childTotal)
        assertEquals(parentTotal, childTotal)
    }

    @Test
    fun screenBecomingNonInteractiveStopsTheForegroundTimer() {
        val totals = UsageCollector.calculateTodayForegroundMillis(
            events = listOf(
                event(atMinute = 5, type = ForegroundUsageEventType.RESUMED),
                screenEvent(atMinute = 15, type = ForegroundUsageEventType.SCREEN_NON_INTERACTIVE),
            ),
            startOfDayMs = DAY_START,
            nowMs = DAY_START + 60 * MINUTE,
            excludedPackages = IGNORED_PACKAGES,
            isInteractiveNow = false,
        )

        assertEquals(10 * MINUTE, totals[TARGET_PACKAGE])
    }

    @Test
    fun resumingAnotherAppClosesThePreviousAppsTimer() {
        val secondPackage = "com.example.second"
        val totals = UsageCollector.calculateTodayForegroundMillis(
            events = listOf(
                screenEvent(atMinute = 0, type = ForegroundUsageEventType.SCREEN_INTERACTIVE),
                event(atMinute = 5, type = ForegroundUsageEventType.RESUMED),
                ForegroundUsageEvent(
                    packageName = secondPackage,
                    timestampMs = DAY_START + 15 * MINUTE,
                    type = ForegroundUsageEventType.RESUMED,
                ),
            ),
            startOfDayMs = DAY_START,
            nowMs = DAY_START + 25 * MINUTE,
            excludedPackages = IGNORED_PACKAGES,
            isInteractiveNow = true,
        )

        assertEquals(10 * MINUTE, totals[TARGET_PACKAGE])
        assertEquals(10 * MINUTE, totals[secondPackage])
    }

    @Test
    fun delayedTeardownFromPreviousPackageDoesNotCloseNewAppsTimer() {
        listOf(
            ForegroundUsageEventType.PAUSED,
            ForegroundUsageEventType.STOPPED,
        ).forEach { teardownType ->
            val firstPackage = TARGET_PACKAGE
            val secondPackage = "com.example.second"
            val totals = UsageCollector.calculateTodayForegroundMillis(
                events = listOf(
                    event(atMinute = 5, type = ForegroundUsageEventType.RESUMED),
                    ForegroundUsageEvent(
                        packageName = secondPackage,
                        timestampMs = DAY_START + 15 * MINUTE,
                        type = ForegroundUsageEventType.RESUMED,
                    ),
                    ForegroundUsageEvent(
                        packageName = firstPackage,
                        timestampMs = DAY_START + 16 * MINUTE,
                        type = teardownType,
                    ),
                ),
                startOfDayMs = DAY_START,
                nowMs = DAY_START + 25 * MINUTE,
                excludedPackages = IGNORED_PACKAGES,
                isInteractiveNow = true,
            )

            assertEquals(10 * MINUTE, totals[TARGET_PACKAGE])
            assertEquals(10 * MINUTE, totals[secondPackage])
        }
    }

    @Test
    fun delayedTeardownFromPreviousActivityKeepsSameAppSessionContinuous() {
        listOf(
            ForegroundUsageEventType.PAUSED,
            ForegroundUsageEventType.STOPPED,
        ).forEach { teardownType ->
            val totals = UsageCollector.calculateTodayForegroundMillis(
                events = listOf(
                    event(
                        atMinute = 5,
                        type = ForegroundUsageEventType.RESUMED,
                        className = "ActivityOne",
                    ),
                    event(
                        atMinute = 15,
                        type = ForegroundUsageEventType.RESUMED,
                        className = "ActivityTwo",
                    ),
                    event(
                        atMinute = 16,
                        type = teardownType,
                        className = "ActivityOne",
                    ),
                ),
                startOfDayMs = DAY_START,
                nowMs = DAY_START + 25 * MINUTE,
                excludedPackages = IGNORED_PACKAGES,
                isInteractiveNow = true,
            )

            assertEquals(20 * MINUTE, totals[TARGET_PACKAGE])
        }
    }

    @Test
    fun appResumeAfterKeyguardShownStartsANewSessionWithoutKeyguardHidden() {
        val totals = UsageCollector.calculateTodayForegroundMillis(
            events = listOf(
                event(atMinute = 5, type = ForegroundUsageEventType.RESUMED),
                screenEvent(atMinute = 10, type = ForegroundUsageEventType.KEYGUARD_SHOWN),
                event(atMinute = 15, type = ForegroundUsageEventType.RESUMED),
            ),
            startOfDayMs = DAY_START,
            nowMs = DAY_START + 25 * MINUTE,
            excludedPackages = IGNORED_PACKAGES,
            isInteractiveNow = true,
        )

        assertEquals(15 * MINUTE, totals[TARGET_PACKAGE])
    }

    @Test
    fun screenOffAfterKeyguardDoesNotCountLockedIdleTime() {
        val totals = UsageCollector.calculateTodayForegroundMillis(
            events = listOf(
                event(atMinute = 5, type = ForegroundUsageEventType.RESUMED),
                screenEvent(atMinute = 10, type = ForegroundUsageEventType.KEYGUARD_SHOWN),
                screenEvent(atMinute = 15, type = ForegroundUsageEventType.SCREEN_NON_INTERACTIVE),
            ),
            startOfDayMs = DAY_START,
            nowMs = DAY_START + 60 * MINUTE,
            excludedPackages = IGNORED_PACKAGES,
            isInteractiveNow = false,
        )

        assertEquals(5 * MINUTE, totals[TARGET_PACKAGE])
    }

    @Test
    fun activeAppStatusIgnoresDelayedPauseFromPreviousActivity() {
        val active = UsageCollector.activeAppStatusFromEvents(
            events = listOf(
                event(
                    atMinute = 5,
                    type = ForegroundUsageEventType.RESUMED,
                    className = "ActivityOne",
                ),
                event(
                    atMinute = 15,
                    type = ForegroundUsageEventType.RESUMED,
                    className = "ActivityTwo",
                ),
                event(
                    atMinute = 16,
                    type = ForegroundUsageEventType.PAUSED,
                    className = "ActivityOne",
                ),
            ),
            screenInteractiveNow = true,
            excludedPackages = IGNORED_PACKAGES,
        )

        assertEquals(TARGET_PACKAGE, active?.packageName)
        assertEquals(DAY_START + 15 * MINUTE, active?.activeSinceEpochMillis)
    }

    @Test
    fun screenOffBeforeMidnightCannotAccumulateUsageAcrossTheNextDay() {
        val totals = UsageCollector.calculateTodayForegroundMillis(
            events = listOf(
                screenEvent(atMinute = -30, type = ForegroundUsageEventType.SCREEN_INTERACTIVE),
                ForegroundUsageEvent(
                    packageName = TARGET_PACKAGE,
                    timestampMs = DAY_START - 20 * MINUTE,
                    type = ForegroundUsageEventType.RESUMED,
                ),
                screenEvent(atMinute = 5, type = ForegroundUsageEventType.SCREEN_NON_INTERACTIVE),
            ),
            startOfDayMs = DAY_START,
            nowMs = DAY_START + 23 * 60 * MINUTE,
            excludedPackages = IGNORED_PACKAGES,
            isInteractiveNow = false,
        )

        assertEquals(5 * MINUTE, totals[TARGET_PACKAGE])
    }

    @Test
    fun currentPowerStateAllowsCountingAnOpenForegroundSession() {
        val totals = UsageCollector.calculateTodayForegroundMillis(
            events = listOf(event(atMinute = 5, type = ForegroundUsageEventType.RESUMED)),
            startOfDayMs = DAY_START,
            nowMs = DAY_START + 35 * MINUTE,
            excludedPackages = IGNORED_PACKAGES,
            isInteractiveNow = true,
        )

        assertEquals(30 * MINUTE, totals[TARGET_PACKAGE])
    }

    private fun event(
        atMinute: Int,
        type: ForegroundUsageEventType,
        className: String? = null,
    ) = ForegroundUsageEvent(
        packageName = TARGET_PACKAGE,
        timestampMs = DAY_START + atMinute * MINUTE,
        type = type,
        className = className,
    )

    private fun screenEvent(
        atMinute: Int,
        type: ForegroundUsageEventType,
    ) = ForegroundUsageEvent(
        packageName = null,
        timestampMs = DAY_START + atMinute * MINUTE,
        type = type,
    )

    private companion object {
        const val TARGET_PACKAGE = "com.example.app"
        const val GUARDIAN_PACKAGE = "com.guardianai.app"
        const val LAUNCHER_PACKAGE = "com.mi.android.globallauncher"
        const val MINUTE = 60_000L
        const val DAY_START = 3 * 24 * 60 * 60 * 1000L
        val IGNORED_PACKAGES = setOf(
            GUARDIAN_PACKAGE,
            LAUNCHER_PACKAGE,
            "com.android.systemui",
            "android",
        )
    }
}
