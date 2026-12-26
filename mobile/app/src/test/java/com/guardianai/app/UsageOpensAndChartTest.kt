package com.guardianai.app

import com.guardianai.app.data.ForegroundUsageEvent
import com.guardianai.app.data.ForegroundUsageEventType
import com.guardianai.app.data.UsageCollector
import com.guardianai.app.data.AppUsageDayDto
import com.guardianai.app.data.UsageEntryDto
import com.guardianai.app.ui.appUsageEntriesToShow
import com.guardianai.app.ui.clampUsageWeekOffset
import com.guardianai.app.ui.formatMinutes
import com.guardianai.app.ui.formatOpens
import com.guardianai.app.ui.formatUsageWeekLabel
import com.guardianai.app.ui.friendlyAppLabel
import com.guardianai.app.ui.usageWeekHasActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageOpensAndChartTest {
    @Test
    fun launchCountsIgnoreDuplicateResumesAndExcludedPackagesButCountSwitchBack() {
        val counts = UsageCollector.calculateTodayLaunchCounts(
            events = listOf(
                resumed(STUDY_APP, DAY_START + 1_000),
                resumed(STUDY_APP, DAY_START + 2_000),
                resumed(SECOND_APP, DAY_START + 3_000),
                resumed(STUDY_APP, DAY_START + 4_000),
                resumed(SYSTEM_UI, DAY_START + 5_000),
                resumed(STUDY_APP, DAY_START + 6_000),
                resumed(LAUNCHER, DAY_START + 7_000),
                resumed(STUDY_APP, DAY_START + 8_000),
                resumed(GUARDIAN, DAY_START + 9_000),
                resumed(STUDY_APP, DAY_START + 10_000),
                resumed(SECOND_APP, DAY_START - 1),
                resumed(SECOND_APP, DAY_START + DAY_MS),
            ),
            startOfDayMs = DAY_START,
            nowMs = DAY_START + DAY_MS - 1,
            excludedPackages = setOf(SYSTEM_UI, LAUNCHER, GUARDIAN, "android"),
        )

        assertEquals(5, counts[STUDY_APP])
        assertEquals(1, counts[SECOND_APP])
        assertFalse(counts.containsKey(SYSTEM_UI))
        assertFalse(counts.containsKey(LAUNCHER))
        assertFalse(counts.containsKey(GUARDIAN))
    }

    @Test
    fun unlockCountIncludesOnlyKeyguardHiddenEventsWithinToday() {
        val unlocks = UsageCollector.calculateTodayUnlockCount(
            events = listOf(
                event(ForegroundUsageEventType.KEYGUARD_HIDDEN, DAY_START - 1),
                event(ForegroundUsageEventType.KEYGUARD_HIDDEN, DAY_START + 1),
                event(ForegroundUsageEventType.KEYGUARD_SHOWN, DAY_START + 2),
                event(ForegroundUsageEventType.KEYGUARD_HIDDEN, DAY_START + 3),
                event(ForegroundUsageEventType.KEYGUARD_HIDDEN, DAY_START + DAY_MS),
            ),
            startOfDayMs = DAY_START,
            nowMs = DAY_START + DAY_MS - 1,
        )

        assertEquals(2, unlocks)
    }

    @Test
    fun usageFormattersHandleUnknownZeroSingularAndPluralValues() {
        assertEquals("— opens", formatOpens(null))
        assertEquals("0 opens", formatOpens(0))
        assertEquals("1 open", formatOpens(1))
        assertEquals("4 opens", formatOpens(4))
        assertEquals("0m", formatMinutes(0))
        assertEquals("59m", formatMinutes(59))
        assertEquals("1h 5m", formatMinutes(65))
    }

    @Test
    fun knownSystemPackagesUseFriendlyAppLabels() {
        assertEquals("Phone Calls", friendlyAppLabel("com.android.incallui", "In-call UI"))
        assertEquals("Phone", friendlyAppLabel("com.google.android.dialer", "Dialer"))
        assertEquals("Settings", friendlyAppLabel("com.android.settings", "Settings app"))
        assertEquals("Camera", friendlyAppLabel("com.android.camera2", "Camera2"))
        assertEquals("Video", friendlyAppLabel("com.example.video", "Video"))
    }

    @Test
    fun parentAppListShowsOverOneMinuteByDefaultAndAllEntriesOnExpand() {
        val overOneMinute = usageEntry("com.example.used", 2)
        val exactlyOneMinute = usageEntry("com.example.brief", 1)
        val underOneMinute = usageEntry("com.example.opened", 0)
        val entries = listOf(overOneMinute, exactlyOneMinute, underOneMinute)

        assertEquals(
            listOf(overOneMinute),
            appUsageEntriesToShow(entries, showAll = false),
        )
        assertEquals(
            entries,
            appUsageEntriesToShow(entries, showAll = true),
        )
    }

    @Test
    fun weekNavigationAndEmptyActivityHelpersAreSafe() {
        assertEquals(0, clampUsageWeekOffset(0, -1))
        assertEquals(12, clampUsageWeekOffset(11, 5))
        assertEquals(7, clampUsageWeekOffset(5, 2))
        assertEquals("This week", formatUsageWeekLabel(null, null, 0))
        assertEquals("Last week", formatUsageWeekLabel(null, null, 1))
        assertEquals(
            "Dec 14 – Dec 20",
            formatUsageWeekLabel("2026-12-14", "2026-12-20", 2),
        )
        assertFalse(usageWeekHasActivity(emptyList()))
        assertFalse(
            usageWeekHasActivity(
                listOf(AppUsageDayDto("2026-12-14", "Mon", 0, null, false)),
            ),
        )
        assertTrue(
            usageWeekHasActivity(
                listOf(AppUsageDayDto("2026-12-14", "Mon", 1, 1, false)),
            ),
        )
    }

    private fun resumed(packageName: String, timestamp: Long) =
        ForegroundUsageEvent(packageName, timestamp, ForegroundUsageEventType.RESUMED)

    private fun event(type: ForegroundUsageEventType, timestamp: Long) =
        ForegroundUsageEvent(null, timestamp, type)

    private fun usageEntry(packageName: String, minutes: Int) = UsageEntryDto(
        id = 1,
        device_id = 1,
        app_name = packageName,
        package_name = packageName,
        category = "OTHER",
        duration_mins = minutes,
        recorded_at = "2026-12-20T00:00:00",
    )

    private companion object {
        const val DAY_MS = 24 * 60 * 60 * 1_000L
        const val DAY_START = 3 * DAY_MS
        const val STUDY_APP = "com.example.study"
        const val SECOND_APP = "com.example.video"
        const val SYSTEM_UI = "com.android.systemui"
        const val LAUNCHER = "com.example.launcher"
        const val GUARDIAN = "com.guardianai.app"
    }
}
