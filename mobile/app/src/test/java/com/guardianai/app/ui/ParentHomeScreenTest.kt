package com.guardianai.app.ui

import com.guardianai.app.data.UsageEntryDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ParentHomeScreenTest {
    @Test
    fun parentHomeForecastTileUsesMergedForecastAndAiLabel() {
        assertEquals("Forecast & AI", FORECAST_AND_AI_TILE_LABEL)
    }

    @Test
    fun notificationPackageIdsUseFriendlyAppNames() {
        assertEquals("WhatsApp", friendlyNotificationAppName("com.whatsapp"))
        assertEquals("Instagram", friendlyNotificationAppName("com.instagram.android"))
        assertEquals("Chrome", friendlyNotificationAppName("com.google.android.chrome"))
        assertEquals("Custom app", friendlyNotificationAppName("Custom app"))
    }

    @Test
    fun usageDonutKeepsTopFourAppsAndCombinesRemainingTimeAsOther() {
        val entries = listOf(
            usageEntry("Phone", 39),
            usageEntry("WhatsApp", 27),
            usageEntry("YouTube", 10),
            usageEntry("Browser", 8),
            usageEntry("Maps", 5),
            usageEntry("Music", 3),
        )

        val slices = parentUsageDonutSlices(entries)

        assertEquals(
            listOf("Phone", "WhatsApp", "YouTube", "Browser", "Other"),
            slices.map { it.label },
        )
        assertEquals(listOf(39, 27, 10, 8, 8), slices.map { it.minutes })
        assertEquals(92, slices.sumOf { it.minutes })
    }

    @Test
    fun usageDonutIgnoresZeroAndNegativeDurations() {
        val slices = parentUsageDonutSlices(
            listOf(usageEntry("No usage", 0), usageEntry("Invalid", -2)),
        )

        assertTrue(slices.isEmpty())
    }

    private fun usageEntry(appName: String, minutes: Int) = UsageEntryDto(
        id = appName.hashCode(),
        device_id = 1,
        app_name = appName,
        package_name = "test.$appName",
        category = "other",
        duration_mins = minutes,
        recorded_at = "2026-01-01T00:00:00Z",
    )
}
