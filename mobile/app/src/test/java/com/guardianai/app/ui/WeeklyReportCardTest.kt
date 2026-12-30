package com.guardianai.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class WeeklyReportCardTest {
    @Test
    fun parsesQuotedCommasAndNewlinesInReportSummary() {
        val rows = parseWeeklyReportCsv(
            """Section,Metric,Value
Usage,Total screen time (7d),120 min
Top apps,WhatsApp,40 min
Summary,AI Executive Summary,"A, supportive highlight.
Keep the routine steady."
""",
        )

        assertEquals(
            listOf(
                WeeklyReportPreviewRow("Usage", "Total screen time (7d)", "120 min"),
                WeeklyReportPreviewRow("Top apps", "WhatsApp", "40 min"),
                WeeklyReportPreviewRow(
                    "Summary",
                    "AI Executive Summary",
                    "A, supportive highlight.\nKeep the routine steady.",
                ),
            ),
            rows,
        )
    }
}
