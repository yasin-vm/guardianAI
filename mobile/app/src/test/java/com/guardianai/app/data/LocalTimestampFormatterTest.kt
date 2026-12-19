package com.guardianai.app.data

import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class LocalTimestampFormatterTest {
    @Test
    fun formatsIsoTimestampInTheRequestedLocalTimeZone() {
        assertEquals(
            "19 Dec, 3:05 PM",
            formatLocalTimestamp(
                "2026-12-19T09:35:00Z",
                ZoneId.of("Asia/Kolkata"),
                Locale.US,
            ),
        )
    }

    @Test
    fun formatsOffsetTimestampsAndHandlesInvalidValues() {
        assertEquals(
            "19 Dec, 3:05 PM",
            formatLocalTimestamp(
                "2026-12-19T15:05:00+05:30",
                ZoneId.of("Asia/Kolkata"),
                Locale.US,
            ),
        )
        assertEquals(
            "Unknown time",
            formatLocalTimestamp("not-a-timestamp", ZoneId.of("UTC"), Locale.US),
        )
    }
}
