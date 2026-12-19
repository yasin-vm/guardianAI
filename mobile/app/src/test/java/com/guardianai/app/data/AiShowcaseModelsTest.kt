package com.guardianai.app.data

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import com.guardianai.app.ui.formatAppDuration
import com.guardianai.app.ui.formatClockTime12h
import com.guardianai.app.ui.studyDayModeLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiShowcaseModelsTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun deserializesHybridAiFieldsAndSupportsMissingOptionalFields() {
        val biomarkersWithHybridFields = json.decodeFromString<DigitalBiomarkersDto>(
            """
            {
              "summary_date":"2026-12-19",
              "study_mins":80,
              "entertainment_mins":45,
              "other_mins":10,
              "baseline_avg_mins":120,
              "baseline_study_avg_mins":70,
              "baseline_entertainment_avg_mins":40,
              "baseline_other_avg_mins":10,
              "baseline_days_available":12,
              "late_night_ratio":0.1,
              "late_night_data_available":true,
              "late_night_data_note":"recorded_at proxy",
              "entertainment_spike_ratio":1.1,
              "digital_fatigue_index":32,
              "anomaly_detected":true,
              "anomaly_explanation":"A notable change.",
              "risk_score":14,
              "risk_breakdown":[],
              "predicted_next_day_mins":115,
              "summary_text":"Today's app totals.",
              "recommendation":"Keep a balanced routine.",
              "generated_at":"2026-12-19T10:00:00Z",
              "detection_method":"isolation_forest",
              "anomaly_score":-0.142,
              "training_days_used":18
            }
            """.trimIndent(),
        )
        val biomarkersWithoutHybridFields = json.decodeFromString<DigitalBiomarkersDto>(
            biomarkersWithHybridFieldsBaseJson(),
        )
        val studyWithHybridFields = json.decodeFromString<StudyPlanDto>(
            """
            {
              "local_date":"2026-12-19",
              "age_group":"PRETEEN_11_14",
              "focus_block_mins":30,
              "break_mins":8,
              "blocks":[{"block_number":1,"start_time":"16:00","end_time":"16:30","focus":"Read"}],
              "recent_usage_study_mins":80,
              "recent_usage_entertainment_mins":45,
              "recent_usage_other_mins":10,
              "recent_usage_days_available":3,
              "encouraging_tip":"Try one small goal.",
              "ai_source":"gemini",
              "coaching_note":"Try one calm focus block.",
              "day_mode":"weekend_light",
              "plan_label":"Today's light plan",
              "is_weekend":true
            }
            """.trimIndent(),
        )
        val studyWithoutHybridFields = json.decodeFromString<StudyPlanDto>(
            """
            {
              "local_date":"2026-12-19",
              "age_group":"PRETEEN_11_14",
              "focus_block_mins":30,
              "break_mins":8,
              "blocks":[{"block_number":1,"start_time":"16:00","end_time":"16:30","focus":"Read"}],
              "recent_usage_study_mins":80,
              "recent_usage_entertainment_mins":45,
              "recent_usage_other_mins":10,
              "recent_usage_days_available":3,
              "encouraging_tip":"Try one small goal."
            }
            """.trimIndent(),
        )
        val notificationWithLayer = json.decodeFromString<NotificationScreenResponse>(
            """{"status":"screened","flagged":true,"screening_layer":"gemini_layer2"}""",
        )
        val notificationWithoutLayer = json.decodeFromString<NotificationScreenResponse>(
            """{"status":"screened","flagged":false}""",
        )

        assertEquals("isolation_forest", biomarkersWithHybridFields.detection_method)
        assertEquals(-0.142, biomarkersWithHybridFields.anomaly_score ?: 0.0, 0.001)
        assertEquals(18, biomarkersWithHybridFields.training_days_used)
        assertEquals("statistical_baseline", biomarkersWithoutHybridFields.detection_method)
        assertNull(biomarkersWithoutHybridFields.anomaly_score)
        assertEquals(0, biomarkersWithoutHybridFields.training_days_used)

        assertEquals("gemini", studyWithHybridFields.ai_source)
        assertEquals("Try one calm focus block.", studyWithHybridFields.coaching_note)
        assertEquals("weekend_light", studyWithHybridFields.day_mode)
        assertEquals("Today's light plan", studyWithHybridFields.plan_label)
        assertTrue(studyWithHybridFields.is_weekend)
        assertEquals("rule_fallback", studyWithoutHybridFields.ai_source)
        assertNull(studyWithoutHybridFields.coaching_note)
        assertEquals("weekday_after_school", studyWithoutHybridFields.day_mode)
        assertEquals("Today's plan", studyWithoutHybridFields.plan_label)
        assertEquals(false, studyWithoutHybridFields.is_weekend)

        assertEquals("gemini_layer2", notificationWithLayer.screening_layer)
        assertEquals("keyword_rules", notificationWithoutLayer.screening_layer)
        assertEquals("ML (IsolationForest)", detectionMethodLabel("isolation_forest"))
        assertEquals("14-day baseline", detectionMethodLabel("statistical_baseline"))
        assertEquals("Gemini Flash", studyPlanSourceLabel("gemini"))
        assertEquals("Built-in planner", studyPlanSourceLabel("rule_fallback"))
    }

    @Test
    fun formatsUsageDurationsAndStudyPlanTimes() {
        assertEquals("<1m", formatAppDuration(0, 2))
        assertEquals("0m", formatAppDuration(0, 0))
        assertEquals("1h 5m", formatAppDuration(65, 3))

        assertEquals("4:30 PM", formatClockTime12h("16:30"))
        assertEquals("9:05 AM", formatClockTime12h("09:05"))
        assertEquals("not-a-time", formatClockTime12h("not-a-time"))

        assertEquals("Weekend light", studyDayModeLabel("weekend_light"))
        assertEquals("Rest tonight", studyDayModeLabel("rest_tonight"))
        assertEquals("After school", studyDayModeLabel("weekday_after_school"))
        assertEquals("After school", studyDayModeLabel("unexpected"))
    }

    private fun biomarkersWithHybridFieldsBaseJson(): String =
        """
        {
          "summary_date":"2026-12-19",
          "study_mins":80,
          "entertainment_mins":45,
          "other_mins":10,
          "baseline_avg_mins":120,
          "baseline_study_avg_mins":70,
          "baseline_entertainment_avg_mins":40,
          "baseline_other_avg_mins":10,
          "baseline_days_available":12,
          "late_night_ratio":0.1,
          "late_night_data_available":true,
          "late_night_data_note":"recorded_at proxy",
          "entertainment_spike_ratio":1.1,
          "digital_fatigue_index":32,
          "anomaly_detected":false,
          "anomaly_explanation":"No notable change.",
          "risk_score":14,
          "risk_breakdown":[],
          "predicted_next_day_mins":115,
          "summary_text":"Today's app totals.",
          "recommendation":"Keep a balanced routine.",
          "generated_at":"2026-12-19T10:00:00Z"
        }
        """.trimIndent()

    @Test
    fun deserializesShowcaseResponsesWithBackendFieldNames() {
        val biomarkers = json.decodeFromString<DigitalBiomarkersDto>(
            """
            {
              "summary_date":"2026-12-19",
              "study_mins":80,
              "entertainment_mins":45,
              "other_mins":10,
              "baseline_avg_mins":120,
              "baseline_study_avg_mins":70,
              "baseline_entertainment_avg_mins":40,
              "baseline_other_avg_mins":10,
              "baseline_days_available":12,
              "late_night_ratio":0.1,
              "late_night_data_available":true,
              "late_night_data_note":"recorded_at proxy",
              "entertainment_spike_ratio":1.1,
              "digital_fatigue_index":32,
              "anomaly_detected":false,
              "anomaly_explanation":"No notable change.",
              "risk_score":14,
              "risk_breakdown":[{"factor":"late_night_usage","contribution":14,"explanation":"Small signal."}],
              "predicted_next_day_mins":115,
              "summary_text":"Today's app totals.",
              "recommendation":"Keep a balanced routine.",
              "generated_at":"2026-12-19T10:00:00Z"
            }
            """.trimIndent(),
        )
        val glassbox = json.decodeFromString<GlassboxRequestDto>(
            """{"created_at":"2026-12-19T10:00:00Z","payload":{"contents":[{"parts":[{"text":"Aggregate only"}]}]}}""",
        )
        val studyPlan = json.decodeFromString<StudyPlanDto>(
            """
            {
              "local_date":"2026-12-19",
              "age_group":"PRETEEN_11_14",
              "focus_block_mins":30,
              "break_mins":8,
              "blocks":[
                {"block_number":1,"start_time":"16:00","end_time":"16:30","focus":"Read"},
                {"block_number":2,"start_time":"16:38","end_time":"17:08","focus":"Review"},
                {"block_number":3,"start_time":"17:16","end_time":"17:46","focus":"Practice"}
              ],
              "recent_usage_study_mins":80,
              "recent_usage_entertainment_mins":45,
              "recent_usage_other_mins":10,
              "recent_usage_days_available":3,
              "encouraging_tip":"Try one small goal."
            }
            """.trimIndent(),
        )
        val recommendation = json.decodeFromString<List<AiRecommendationDto>>(
            """
            [{
              "action_type":"SET_TIME_LIMIT",
              "label":"Review a daily limit",
              "reason":"The app has high recent use.",
              "parameters":{
                "method":"PUT",
                "path":"/policies/7",
                "body":{
                  "package_name":"org.example.video",
                  "app_name":"Video",
                  "time_limit_mins":60,
                  "is_blocked":false
                }
              },
              "requires_parent_confirmation":true
            }]
            """.trimIndent(),
        ).single()

        assertEquals(14, biomarkers.risk_breakdown.single().contribution)
        assertEquals(
            "Aggregate only",
            glassbox.payload["contents"]!!.jsonArray[0]
                .jsonObject["parts"]!!.jsonArray[0]
                .jsonObject["text"]!!.jsonPrimitive.content,
        )
        assertEquals(3, studyPlan.blocks.size)
        assertEquals(30, studyPlan.focus_block_mins)
        assertTrue(recommendation.requires_parent_confirmation)
        assertEquals("SET_TIME_LIMIT", recommendation.action_type)
    }

    @Test
    fun parsesOnlySupportedConfirmationActionsForTheSelectedChild() {
        val setLimit = json.decodeFromString<AiRecommendationDto>(
            """
            {
              "action_type":"SET_TIME_LIMIT",
              "label":"Limit Video",
              "reason":"Recent use is elevated.",
              "parameters":{
                "method":"PUT",
                "path":"/policies/12",
                "body":{"package_name":"org.example.video","app_name":"Video","time_limit_mins":60,"is_blocked":false}
              },
              "requires_parent_confirmation":true
            }
            """.trimIndent(),
        )
        val bedtime = json.decodeFromString<AiRecommendationDto>(
            """
            {
              "action_type":"CREATE_BEDTIME",
              "label":"Add bedtime",
              "reason":"A wind-down routine may help.",
              "parameters":{
                "method":"POST",
                "path":"/policies/schedules/12",
                "body":{
                  "schedule_type":"BEDTIME",
                  "days_of_week":[0,1,2,3,4,5,6],
                  "start_time":"21:00:00",
                  "end_time":"07:00:00",
                  "enabled":true,
                  "allowed_packages":[]
                }
              },
              "requires_parent_confirmation":true
            }
            """.trimIndent(),
        )

        val limitAction = parseAiRecommendationAction(setLimit, childUserId = 12)
        assertTrue(limitAction is AiRecommendationAction.SetTimeLimit)
        assertEquals(
            PolicyWriteRequest(
                package_name = "org.example.video",
                app_name = "Video",
                time_limit_mins = 60,
                is_blocked = false,
            ),
            (limitAction as AiRecommendationAction.SetTimeLimit).request,
        )
        val bedtimeAction = parseAiRecommendationAction(bedtime, childUserId = 12)
        assertTrue(bedtimeAction is AiRecommendationAction.CreateBedtime)
        assertEquals(
            listOf(0, 1, 2, 3, 4, 5, 6),
            (bedtimeAction as AiRecommendationAction.CreateBedtime).request.days_of_week,
        )
        assertNull(parseAiRecommendationAction(setLimit, childUserId = 13))
    }

    @Test
    fun labelsScheduleDaysAndDetectsExactDuplicates() {
        val schedule = ScheduleDto(
            id = 4,
            child_user_id = 12,
            schedule_type = "BEDTIME",
            days_of_week = listOf(0, 1, 2, 3, 4),
            start_time = "21:00:00",
            end_time = "07:00:00",
        )

        assertEquals("Daily", scheduleDaysLabel((0..6).toList()))
        assertEquals("Weekdays", scheduleDaysLabel((0..4).toList()))
        assertEquals("Weekends", scheduleDaysLabel(listOf(5, 6)))
        assertEquals("Mon · Wed · Fri", scheduleDaysLabel(listOf(4, 0, 2)))
        assertTrue(
            isDuplicateSchedule(
                listOf(schedule),
                "BEDTIME",
                listOf(4, 3, 2, 1, 0),
                "21:00",
                "07:00",
            ),
        )
        assertTrue(
            !isDuplicateSchedule(
                listOf(schedule),
                "SCHOOL",
                listOf(0, 1, 2, 3, 4),
                "21:00",
                "07:00",
            ),
        )
    }
}
