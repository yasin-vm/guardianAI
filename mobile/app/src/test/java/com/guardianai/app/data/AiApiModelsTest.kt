package com.guardianai.app.data

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiApiModelsTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun parsesChildAndParentHabitResponsesAndNotificationAlert() {
        val child = json.decodeFromString<ChildHabitInsightDto>(
            """{"summary_date":"2026-12-17","study_mins":40,"entertainment_mins":20,"other_mins":5,"focus_score":62,"coaching_tip":"Take a break.","generated_at":"2026-12-17T10:00:00Z"}""",
        )
        val parent = json.decodeFromString<ParentHabitInsightDto>(
            """{"summary_date":"2026-12-17","study_mins":40,"entertainment_mins":20,"other_mins":5,"focus_score":62,"parent_insight":"Study time led today.","generated_at":"2026-12-17T10:00:00Z"}""",
        )
        val alert = json.decodeFromString<FlaggedNotificationDto>(
            """{"id":3,"source_app":"Chat","scrubbed_excerpt":"[name] was insulted","severity":"MEDIUM","category":"harassment","confidence":0.82,"parent_ack":false,"created_at":"2026-12-17T10:00:00Z"}""",
        )
        val screened = json.decodeFromString<NotificationScreenResponse>(
            """{"status":"screened","flagged":true,"alert_id":3,"severity":"MEDIUM","category":"harassment","confidence":0.82}""",
        )

        assertEquals(62, child.focus_score)
        assertEquals("Study time led today.", parent.parent_insight)
        assertEquals(NotificationSeverityDto.MEDIUM, alert.severity)
        assertEquals(3, screened.alert_id)
        assertEquals(NotificationSeverityDto.MEDIUM, screened.severity)
    }

    @Test
    fun parsesIgnoredNotificationResponseDefaults() {
        val response = json.decodeFromString<NotificationScreenResponse>("""{"status":"ignored"}""")

        assertEquals("ignored", response.status)
        assertTrue(!response.flagged)
        assertNull(response.alert_id)
        assertNull(response.severity)
    }

    @Test
    fun mapsForbiddenAiReadsToPrivacyHiddenState() {
        assertEquals(
            ConsentGatedAccess.HIDDEN_BY_PRIVACY,
            consentGatedAccessForHttpCode(403),
        )
        assertEquals(ConsentGatedAccess.AVAILABLE, consentGatedAccessForHttpCode(200))
        assertEquals(ConsentGatedAccess.ERROR, consentGatedAccessForHttpCode(503))
    }
}
