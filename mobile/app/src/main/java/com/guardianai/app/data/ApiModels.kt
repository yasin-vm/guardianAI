package com.guardianai.app.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

@Serializable
enum class UserRole {
    PARENT,
    CHILD,
    ADMIN,
}

@Serializable
enum class ConsentType {
    @SerialName("usage_summary")
    USAGE_SUMMARY,

    @SerialName("flagged_searches")
    FLAGGED_SEARCHES,

    @SerialName("live_location")
    LIVE_LOCATION,

    @SerialName("location_history")
    LOCATION_HISTORY,

    @SerialName("notifications")
    NOTIFICATIONS,

    @SerialName("notification_content")
    NOTIFICATION_CONTENT,
}

@Serializable
enum class ConsentStatus {
    GRANTED,
    REVOKED,
}

@Serializable
enum class AuditResult {
    ALLOWED,
    DENIED,
}

@Serializable
data class UserDto(
    val id: Int,
    val family_id: Int? = null,
    val role: UserRole,
    val name: String,
    val email: String,
    val created_at: String,
)

@Serializable
data class AuthResponse(
    val access_token: String,
    val refresh_token: String,
    val token_type: String,
    val user: UserDto,
)

@Serializable
data class LoginRequest(
    val email: String,
    val password: String,
)

@Serializable
data class RegisterRequest(
    val name: String,
    val email: String,
    val password: String,
    val role: UserRole,
    val family_name: String? = null,
)

@Serializable
data class RefreshRequest(
    val refresh_token: String,
)

@Serializable
data class PairDeviceRequest(
    val pairing_code: String,
    val device_name: String,
    val os_type: String = "android",
)

@Serializable
data class PairDeviceResponse(
    val family_id: Int,
    val family_name: String,
    val device_id: Int,
    val device_name: String,
    val os_type: String,
)

@Serializable
data class PairingCodeDto(
    val family_id: Int,
    val family_name: String,
    val pairing_code: String,
    val expires_at: String,
)

@Serializable
data class ConsentPermissionDto(
    val permission_type: ConsentType,
    val status: ConsentStatus,
    val updated_at: String,
)

@Serializable
data class ConsentUpdateRequest(
    val status: ConsentStatus,
)

@Serializable
data class AuditEntryDto(
    val id: Int,
    val actor_user_id: Int,
    val actor_name: String,
    val actor_role: UserRole,
    val child_user_id: Int? = null,
    val action: String,
    val resource: String,
    val result: AuditResult,
    val created_at: String,
)

@Serializable
data class FamilyMemberDto(
    val id: Int,
    val name: String,
    val role: UserRole,
    val age_group: String = "PRETEEN_11_14",
    val instant_locked: Boolean = false,
    val created_at: String,
)

@Serializable
data class FamilyDeviceDto(
    val id: Int,
    val child_user_id: Int,
    val device_name: String,
    val os_type: String,
    val last_seen_at: String? = null,
)

@Serializable
data class FamilyDetailsDto(
    val id: Int,
    val family_name: String,
    val created_at: String,
    val members: List<FamilyMemberDto>,
    val devices: List<FamilyDeviceDto>,
)

@Serializable
data class UsageSyncEntryDto(
    val app_name: String,
    val package_name: String,
    val category: String,
    val duration_mins: Int,
    val recorded_at: String,
    val usage_date: String,
    val launch_count: Int? = null,
)

@Serializable
@OptIn(ExperimentalSerializationApi::class)
data class UsageSyncRequest(
    val device_id: Int,
    val entries: List<UsageSyncEntryDto>,
    val sync_date: String? = null,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val active_package: String? = null,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val active_app_name: String? = null,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val active_since: String? = null,
    val unlock_count: Int? = null,
)

@Serializable
data class UsageSyncResponse(
    val device_id: Int,
    val accepted_count: Int,
)

@Serializable
data class UsageEntryDto(
    val id: Int,
    val device_id: Int,
    val app_name: String,
    val package_name: String,
    val category: String,
    val duration_mins: Int,
    val recorded_at: String,
    val launch_count: Int? = null,
)

@Serializable
data class UsageSummaryDto(
    val child_user_id: Int,
    val total_mins: Int,
    val entries: List<UsageEntryDto>,
    val active_app: ActiveAppDto? = null,
    val unlock_count_today: Int? = null,
    val unlock_count_avg_14d: Double? = null,
    val checkin_signal: String? = null,
)

@Serializable
data class AppUsageDayDto(
    val date: String,
    val label: String,
    val duration_mins: Int,
    val launch_count: Int? = null,
    val is_today: Boolean,
)

@Serializable
data class AppUsageHistoryDto(
    val package_name: String,
    val app_name: String,
    val category: String,
    val week_start: String,
    val week_end: String,
    val week_offset: Int,
    val total_mins: Int,
    val avg_daily_mins_14d: Double,
    val today_mins: Int,
    val today_launch_count: Int? = null,
    val avg_session_mins: Double? = null,
    val peak_day_date: String? = null,
    val peak_day_mins: Int,
    val days: List<AppUsageDayDto>,
    val has_older_data: Boolean,
    val has_newer_data: Boolean,
)

@Serializable
data class DailyStatsDayDto(
    val date: String,
    val label: String,
    val total_mins: Int,
    val unlock_count: Int? = null,
    val is_today: Boolean,
)

@Serializable
data class DailyStatsWeekDto(
    val week_start: String,
    val week_end: String,
    val week_offset: Int,
    val avg_unlocks_14d: Double? = null,
    val days: List<DailyStatsDayDto>,
    val has_older_data: Boolean,
    val has_newer_data: Boolean,
)

@Serializable
data class ActiveAppDto(
    val package_name: String,
    val app_name: String,
    val started_at: String,
)

@Serializable
data class LocationUpdateRequest(
    val device_id: Int,
    val latitude: Double,
    val longitude: Double,
    val battery_level: Int,
    val is_mock: Boolean = false,
)

@Serializable
data class LocationUpdateResponse(
    val device_id: Int,
    val latest_lat: Double,
    val latest_lng: Double,
    val battery_level: Int,
    val last_seen_at: String,
    val mock_gps_detected: Boolean = false,
)

@Serializable
data class LocationHistoryEntryDto(
    val id: Int,
    val device_id: Int,
    val latitude: Double,
    val longitude: Double,
    val recorded_at: String,
    val is_mock: Boolean = false,
)

@Serializable
data class LocationHistoryResponseDto(
    val child_user_id: Int,
    val entries: List<LocationHistoryEntryDto> = emptyList(),
)

@Serializable
data class SosPinStatusDto(
    val has_pin: Boolean = false,
    val locked_until: String? = null,
    val failed_attempts: Int = 0,
)

@Serializable
data class SosPinSetRequest(
    val pin: String,
    val current_pin: String? = null,
)

@Serializable
data class SosResolveRequest(
    val pin: String? = null,
)

@Serializable
data class SosEventWrite(
    val latitude: Double? = null,
    val longitude: Double? = null,
    val accuracy_meters: Float? = null,
    val note: String? = null,
)

@Serializable
data class SosEventDto(
    val id: Int,
    val family_id: Int,
    val child_user_id: Int,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val accuracy_meters: Float? = null,
    val note: String? = null,
    val resolved: Boolean,
    val created_at: String,
    val resolved_at: String? = null,
)

@Serializable
data class GeofenceWrite(
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val radius_meters: Int,
    val notify_on_entry: Boolean = true,
    val notify_on_exit: Boolean = true,
    val zone_type: String = "SAFE",
    val polygon_points: List<List<Double>>? = null,
)

@Serializable
data class GeofenceUpdate(
    val name: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val radius_meters: Int? = null,
    val notify_on_entry: Boolean? = null,
    val notify_on_exit: Boolean? = null,
    val is_active: Boolean? = null,
    val zone_type: String? = null,
    val polygon_points: List<List<Double>>? = null,
)

@Serializable
data class GeofenceDto(
    val id: Int,
    val family_id: Int,
    val child_user_id: Int,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val radius_meters: Int,
    val notify_on_entry: Boolean,
    val notify_on_exit: Boolean,
    val is_active: Boolean,
    val zone_type: String = "SAFE",
    val polygon_points: List<List<Double>>? = null,
    val created_at: String,
)

enum class SosTriggerState {
    READY,
    SENDING,
    SENT,
    FAILED,
}

fun SosTriggerState.canSubmit(): Boolean = this != SosTriggerState.SENDING

fun isValidSosPin(pin: String): Boolean =
    pin.length in 4..6 && pin.all(Char::isDigit)

fun isValidGeofence(write: GeofenceWrite): Boolean =
    write.name.isNotBlank() &&
        write.latitude.isFinite() && write.latitude in -90.0..90.0 &&
        write.longitude.isFinite() && write.longitude in -180.0..180.0 &&
        write.radius_meters in 100..1_000

@Serializable
data class LocationDeviceDto(
    val device_id: Int,
    val device_name: String,
    val latest_lat: Double? = null,
    val latest_lng: Double? = null,
    val battery_level: Int? = null,
    val last_seen_at: String? = null,
)

@Serializable
data class LiveLocationDto(
    val child_user_id: Int,
    val devices: List<LocationDeviceDto>,
)

@Serializable
data class ChildMapDto(
    val child_user_id: Int,
    val devices: List<LocationDeviceDto> = emptyList(),
    val geofences: List<GeofenceDto> = emptyList(),
    val parent_location: ParentLocationDto? = null,
)

@Serializable
data class ParentLocationDto(
    val lat: Double,
    val lng: Double,
    val updated_at: String,
    val display_name: String,
)

@Serializable
data class ParentLocationSharingDto(
    val enabled: Boolean,
)

@Serializable
data class ParentLocationReportRequest(
    val lat: Double,
    val lng: Double,
)

@Serializable
data class AppPolicyDto(
    val id: Int,
    val family_id: Int,
    val child_user_id: Int,
    val app_name: String,
    val package_name: String,
    val time_limit_mins: Int? = null,
    val is_blocked: Boolean,
    val updated_at: String,
)

@Serializable
data class PoliciesMyResponse(
    val rules: List<AppPolicyDto> = emptyList(),
    val schedules: List<ScheduleDto> = emptyList(),
    val instant_locked: Boolean = false,
    val age_group: String = "PRETEEN_11_14",
    val smart_exceptions: List<SmartExceptionDto> = emptyList(),
) {
    val effectivePolicies: List<AppPolicyDto>
        get() = rules

    val effectiveExceptions: List<SmartExceptionDto>
        get() = smart_exceptions
}

@Serializable
data class ScheduleDto(
    val id: Int = 0,
    val child_user_id: Int = 0,
    val schedule_type: String,
    val days_of_week: List<Int>,
    val start_time: String,
    val end_time: String,
    val allowed_packages: List<String> = emptyList(),
    val enabled: Boolean = true,
) {
    val effectiveDays: List<Int>
        get() = days_of_week

    val effectiveActive: Boolean
        get() = enabled
}

@Serializable
data class SmartExceptionDto(
    val package_name: String,
    val expires_at: String,
    val id: Int? = null,
    val granted_mins: Int,
)

@Serializable
data class ExtraTimeRequest(
    val app_name: String,
    val package_name: String,
    val requested_mins: Int,
    val reason: String? = null,
)

@Serializable
data class ExtraTimeRequestResponse(
    val id: Int = 0,
    val status: String = "PENDING",
    val message: String? = null,
)

@Serializable
data class FcmTokenRequest(
    val fcm_token: String,
    val device_id: Int? = null,
)

@Serializable
data class AgeGroupUpdateRequest(
    val age_group: String,
)

@Serializable
data class ChildAgeGroupRead(val child_user_id: Int, val age_group: String)

@Serializable
data class InstantLockRead(val child_user_id: Int, val instant_locked: Boolean)

@Serializable
data class RequestResolveWrite(val granted_mins: Int? = null, val status: String? = null)

@Serializable
data class ChildRequestDto(
    val id: Int,
    val child_user_id: Int,
    val app_name: String,
    val package_name: String,
    val requested_mins: Int,
    val granted_mins: Int? = null,
    val reason: String? = null,
    val status: String,
    val created_at: String,
    val decided_by: Int? = null,
    val expires_at: String? = null,
)

@Serializable
data class ScheduleWriteRequest(
    val schedule_type: String,
    val days_of_week: List<Int>,
    val start_time: String,
    val end_time: String,
    val enabled: Boolean = true,
    val allowed_packages: List<String> = emptyList(),
)

@Serializable
data class ScheduleEnabledUpdate(val enabled: Boolean)

@Serializable
data class InstantLockUpdateRequest(
    val instant_locked: Boolean,
)

@Serializable
data class InstalledAppDto(
    val package_name: String,
    val app_name: String,
    val category: String,
)

@Serializable
data class InstalledAppsSyncRequest(
    val apps: List<InstalledAppDto>,
)

@Serializable
data class InstalledAppsSyncResponse(
    val synced_count: Int,
)

@Serializable
data class ParentInstalledAppDto(
    val package_name: String,
    val app_name: String,
    val category: String,
    val is_blocked: Boolean,
    val time_limit_mins: Int? = null,
)

@Serializable
data class PolicyWriteRequest(
    val package_name: String,
    val app_name: String,
    val time_limit_mins: Int? = null,
    val is_blocked: Boolean,
)

sealed class AiRecommendationAction {
    data class SetTimeLimit(
        val childUserId: Int,
        val request: PolicyWriteRequest,
    ) : AiRecommendationAction()

    data class CreateBedtime(
        val childUserId: Int,
        val request: ScheduleWriteRequest,
    ) : AiRecommendationAction()
}

fun parseAiRecommendationAction(
    recommendation: AiRecommendationDto,
    childUserId: Int,
): AiRecommendationAction? {
    if (childUserId <= 0) return null
    val parameters = recommendation.parameters
    val method = parameters["method"].stringValue() ?: return null
    val path = parameters["path"].stringValue() ?: return null
    val body = parameters["body"] as? JsonObject ?: return null

    return when (recommendation.action_type) {
        "SET_TIME_LIMIT" -> {
            if (method != "PUT" || path != "/policies/$childUserId") return null
            val packageName = body["package_name"].stringValue()?.takeIf(String::isNotBlank)
                ?: return null
            val appName = body["app_name"].stringValue()?.takeIf(String::isNotBlank)
                ?: return null
            val timeLimit = body["time_limit_mins"].intValue() ?: return null
            val isBlocked = body["is_blocked"].booleanValue() ?: return null
            if (timeLimit < 0 || isBlocked) return null
            AiRecommendationAction.SetTimeLimit(
                childUserId,
                PolicyWriteRequest(
                    package_name = packageName,
                    app_name = appName,
                    time_limit_mins = timeLimit,
                    is_blocked = false,
                ),
            )
        }

        "CREATE_BEDTIME" -> {
            if (method != "POST" || path != "/policies/schedules/$childUserId") return null
            if (body["schedule_type"].stringValue() != "BEDTIME") return null
            val days = (body["days_of_week"] as? JsonArray)
                ?.map { it.intValue() ?: return null }
                ?: return null
            val start = body["start_time"].stringValue()?.takeIf(::isValidScheduleTime)
                ?: return null
            val end = body["end_time"].stringValue()?.takeIf(::isValidScheduleTime)
                ?: return null
            val enabled = body["enabled"].booleanValue() ?: return null
            val allowedPackages = (body["allowed_packages"] as? JsonArray)
                ?.map { it.stringValue() ?: return null }
                ?: return null
            if (
                days.isEmpty() || days.any { it !in 0..6 } ||
                days.distinct().size != days.size || start == end || !enabled
            ) {
                return null
            }
            AiRecommendationAction.CreateBedtime(
                childUserId,
                ScheduleWriteRequest(
                    schedule_type = "BEDTIME",
                    days_of_week = days,
                    start_time = start,
                    end_time = end,
                    enabled = true,
                    allowed_packages = allowedPackages,
                ),
            )
        }

        else -> null
    }
}

private fun JsonElement?.stringValue(): String? =
    (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

private fun JsonElement?.intValue(): Int? =
    (this as? JsonPrimitive)?.intOrNull

private fun JsonElement?.booleanValue(): Boolean? =
    (this as? JsonPrimitive)?.booleanOrNull

private fun isValidScheduleTime(value: String): Boolean =
    value.matches(Regex("(?:[01]\\d|2[0-3]):[0-5]\\d(?::[0-5]\\d)?"))

private val glassboxPayloadJson = Json { prettyPrint = true }

fun formatGlassboxPayload(payload: JsonObject): String =
    glassboxPayloadJson.encodeToString(JsonElement.serializer(), payload)

fun scheduleDaysLabel(days: List<Int>): String {
    val selected = days.toSet()
    return when (selected) {
        (0..6).toSet() -> "Daily"
        (0..4).toSet() -> "Weekdays"
        setOf(5, 6) -> "Weekends"
        else -> days.distinct().sorted().mapNotNull { day ->
            listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").getOrNull(day)
        }.joinToString(" · ")
    }
}

fun isDuplicateSchedule(
    schedules: List<ScheduleDto>,
    scheduleType: String,
    daysOfWeek: List<Int>,
    startTime: String,
    endTime: String,
): Boolean {
    val days = daysOfWeek.toSet()
    if (days.isEmpty()) return false
    return schedules.any { schedule ->
        schedule.schedule_type == scheduleType &&
            schedule.days_of_week.toSet() == days &&
            schedule.start_time.take(5) == startTime.take(5) &&
            schedule.end_time.take(5) == endTime.take(5)
    }
}

@Serializable
data class WatchdogReportRequest(
    val event_type: String,
    val details: String = "",
)

@Serializable
data class AlertDto(
    val id: Int,
    val child_user_id: Int? = null,
    val alert_type: String,
    val severity: String,
    val message: String,
    val is_read: Boolean,
    val created_at: String,
)

@Serializable
data class MarkAllReadResponse(
    val alerts_updated: Int,
    val flagged_notifications_updated: Int,
)

@Serializable
data class ChildHabitInsightDto(
    val summary_date: String,
    val study_mins: Int,
    val entertainment_mins: Int,
    val other_mins: Int,
    val focus_score: Int,
    val coaching_tip: String,
    val generated_at: String,
)

@Serializable
data class ParentHabitInsightDto(
    val summary_date: String,
    val study_mins: Int,
    val entertainment_mins: Int,
    val other_mins: Int,
    val focus_score: Int,
    val parent_insight: String,
    val generated_at: String,
)

@Serializable
data class RiskFactorDto(
    val factor: String,
    val contribution: Int,
    val explanation: String,
)

@Serializable
data class DigitalBiomarkersDto(
    val summary_date: String,
    val study_mins: Int,
    val entertainment_mins: Int,
    val other_mins: Int,
    val baseline_avg_mins: Int,
    val baseline_study_avg_mins: Int,
    val baseline_entertainment_avg_mins: Int,
    val baseline_other_avg_mins: Int,
    val baseline_days_available: Int,
    val late_night_ratio: Double?,
    val late_night_data_available: Boolean,
    val late_night_data_note: String,
    val entertainment_spike_ratio: Double?,
    val digital_fatigue_index: Int,
    val anomaly_detected: Boolean,
    val anomaly_explanation: String,
    val risk_score: Int,
    val risk_breakdown: List<RiskFactorDto>,
    val predicted_next_day_mins: Int,
    val summary_text: String,
    val recommendation: String,
    val generated_at: String,
    val detection_method: String = "statistical_baseline",
    val anomaly_score: Double? = null,
    val training_days_used: Int = 0,
)

@Serializable
data class GlassboxRequestDto(
    val created_at: String,
    val payload: JsonObject,
)

@Serializable
data class StudyPlanBlockDto(
    val block_number: Int,
    val start_time: String,
    val end_time: String,
    val focus: String,
)

@Serializable
data class StudyPlanDto(
    val local_date: String,
    val age_group: String,
    val focus_block_mins: Int,
    val break_mins: Int,
    val blocks: List<StudyPlanBlockDto>,
    val recent_usage_study_mins: Int,
    val recent_usage_entertainment_mins: Int,
    val recent_usage_other_mins: Int,
    val recent_usage_days_available: Int,
    val encouraging_tip: String,
    val ai_source: String = "rule_fallback",
    val coaching_note: String? = null,
    val day_mode: String = "weekday_after_school",
    val plan_label: String = "Today's plan",
    val is_weekend: Boolean = false,
)

@Serializable
data class StudyChatTurnDto(
    val role: String,
    val text: String,
)

@Serializable
data class StudyChatRequest(
    val message: String,
    val history: List<StudyChatTurnDto> = emptyList(),
    val hint_level: Int = 1,
)

@Serializable
data class StudyChatResponse(
    val reply: String,
    val ai_source: String = "rule_fallback",
    val safety_flagged: Boolean = false,
    val tutor_mode: String = "hint_first",
    val next_hint_level: Int = 1,
)

@Serializable
data class StudyBuddyImageRequest(
    val mime_type: String,
    val image_base64: String,
    val prompt: String? = null,
)

@Serializable
data class StudyBuddyImageResponse(
    val reply: String,
    val ai_source: String = "gemini",
)

@Serializable
data class AiRecommendationDto(
    val action_type: String,
    val label: String,
    val reason: String,
    val parameters: JsonObject,
    val requires_parent_confirmation: Boolean,
)

@Serializable
enum class NotificationSeverityDto {
    LOW,
    MEDIUM,
    HIGH,
}

@Serializable
data class NotificationScreenRequest(
    val source_app: String,
    val raw_text: String,
    val ml_tier: String? = null,
)

@Serializable
data class NotificationScreenResponse(
    val status: String,
    val flagged: Boolean = false,
    val alert_id: Int? = null,
    val severity: NotificationSeverityDto? = null,
    val category: String? = null,
    val confidence: Float? = null,
    val screening_layer: String = "keyword_rules",
)

fun detectionMethodLabel(method: String): String =
    if (method == "isolation_forest") "ML (IsolationForest)" else "14-day baseline"

fun studyPlanSourceLabel(source: String): String =
    if (source == "gemini") "AI Plan" else "Built-in planner"

@Serializable
data class FlaggedNotificationDto(
    val id: Int,
    val source_app: String,
    val scrubbed_excerpt: String,
    val severity: NotificationSeverityDto,
    val category: String,
    val confidence: Float,
    val parent_ack: Boolean,
    val created_at: String,
)

enum class ConsentGatedAccess { AVAILABLE, HIDDEN_BY_PRIVACY, ERROR }

fun consentGatedAccessForHttpCode(statusCode: Int): ConsentGatedAccess = when (statusCode) {
    in 200..299 -> ConsentGatedAccess.AVAILABLE
    403 -> ConsentGatedAccess.HIDDEN_BY_PRIVACY
    else -> ConsentGatedAccess.ERROR
}

fun hasGrantedConsent(
    consents: List<ConsentPermissionDto>,
    permission: ConsentType,
): Boolean = consents.any {
    it.permission_type == permission && it.status == ConsentStatus.GRANTED
}

@Serializable
data class FocusSessionStartRequest(
    val duration_mins: Int,
    val blocked_packages: List<String> = emptyList(),
)

@Serializable
data class FocusSessionDto(
    val id: Int,
    val child_user_id: Int,
    val duration_mins: Int,
    val blocked_packages: List<String> = emptyList(),
    val status: String,
    val points_earned: Int = 0,
    val started_at: String,
    val ended_at: String? = null,
    val completed: Boolean = false,
)

@Serializable
data class RewardCreateRequest(
    val title: String,
    val reason: String? = null,
    val bonus_mins: Int = 0,
    val points_cost: Int = 0,
    val auto_approve: Boolean = true,
)

@Serializable
data class RewardDto(
    val id: Int,
    val child_user_id: Int,
    val title: String,
    val reason: String? = null,
    val bonus_mins: Int = 0,
    val points_cost: Int = 0,
    val status: String,
    val granted_by: Int? = null,
    val created_at: String,
    val approved_at: String? = null,
)

@Serializable
data class FocusRewardsSummaryDto(
    val child_user_id: Int,
    val total_points: Int = 0,
    val available_points: Int = 0,
    val completed_sessions_count: Int = 0,
    val active_session: FocusSessionDto? = null,
    val sessions: List<FocusSessionDto> = emptyList(),
    val rewards: List<RewardDto> = emptyList(),
)

@Serializable
data class ContractRuleDto(
    val id: Int,
    val family_id: Int,
    val child_user_id: Int? = null,
    val title: String,
    val category: String = "GENERAL",
    val description: String? = null,
    val is_active: Boolean = true,
    val parent_approved_at: String? = null,
    val agreed_by_child: Boolean = false,
    val child_acknowledged_at: String? = null,
    val created_at: String,
    val updated_at: String,
)

@Serializable
data class ContractRuleCreateRequest(
    val title: String,
    val category: String = "GENERAL",
    val description: String? = null,
    val child_user_id: Int? = null,
)

@Serializable
data class ContractRuleUpdateRequest(
    val title: String? = null,
    val category: String? = null,
    val description: String? = null,
    val is_active: Boolean? = null,
)

@Serializable
data class ContractAcknowledgeRequest(
    val agreed: Boolean = true,
)

@Serializable
data class WeeklyGoalDto(
    val id: Int,
    val child_user_id: Int,
    val week_start: String,
    val goal_type: String,
    val target_value: Int,
    val current_value: Int = 0,
    val progress_percent: Int = 0,
    val completed: Boolean = false,
    val created_at: String,
    val updated_at: String,
)

@Serializable
data class WeeklyGoalCreateRequest(
    val goal_type: String = "FOCUS_MINUTES",
    val target_value: Int,
)

@Serializable
data class DeleteDataRequest(
    val confirm: Boolean = true,
)

@Serializable
data class DeleteDataResponseDto(
    val deleted_usage_logs: Int = 0,
    val deleted_daily_stats: Int = 0,
    val deleted_location_history: Int = 0,
    val deleted_flagged_notifications: Int = 0,
    val cleared_devices: Int = 0,
)

@Serializable
data class AutonomyFactorDto(
    val label: String,
    val points: Int,
    val max_points: Int,
)

@Serializable
data class AutonomyScoreDto(
    val child_user_id: Int,
    val score: Int = 0,
    val tier: String = "BUILDING",
    val factors: List<AutonomyFactorDto> = emptyList(),
    val suggested_perk: String = "",
)

@Serializable
data class SetupLockDto(
    val child_user_id: Int,
    val setup_lock_enabled: Boolean = false,
)

@Serializable
data class SetupLockUpdateRequest(
    val setup_lock_enabled: Boolean,
)

@Serializable
data class TamperAlertRequest(
    val missing_permissions: List<String>,
)

@Serializable
data class TamperAlertResponseDto(
    val created: Boolean = false,
    val deduplicated: Boolean = false,
    val alert_id: Int? = null,
)

@Serializable
data class PaymentRuleDto(
    val child_user_id: Int,
    val mode: String = "APPROVAL_REQUIRED",
    val daily_limit_inr: Int = 0,
    val monthly_limit_inr: Int = 0,
    val currency: String = "INR",
    val block_game_packs: Boolean = true,
    val updated_at: String = "",
)

@Serializable
data class PaymentEventDto(
    val id: Int,
    val child_user_id: Int,
    val source_app: String,
    val event_type: String,
    val amount_inr: Int? = null,
    val note: String? = null,
    val status: String,
    val created_at: String,
)

@Serializable
data class PaymentSummaryDto(
    val rule: PaymentRuleDto,
    val spent_today_inr: Int = 0,
    val spent_month_inr: Int = 0,
    val remaining_today_inr: Int = 0,
    val remaining_month_inr: Int = 0,
    val limit_reached: Boolean = false,
    val events: List<PaymentEventDto> = emptyList(),
)

@Serializable
data class PaymentRuleUpdateRequest(
    val mode: String,
    val daily_limit_inr: Int,
    val monthly_limit_inr: Int,
    val block_game_packs: Boolean,
)

@Serializable
data class PaymentAttemptRequest(
    val source_app: String,
    val amount_inr: Int? = null,
    val note: String? = null,
)

@Serializable
data class PaymentAttemptResponseDto(
    val created: Boolean = false,
    val deduplicated: Boolean = false,
    val event: PaymentEventDto? = null,
)

@Serializable
data class PaymentSpendRequest(
    val child_user_id: Int? = null,
    val amount_inr: Int,
    val source_app: String = "manual",
    val note: String? = null,
)

@Serializable
data class PaymentSpendResponseDto(
    val event: PaymentEventDto,
    val spent_today_inr: Int = 0,
    val spent_month_inr: Int = 0,
    val limit_reached: Boolean = false,
    val limit_alert_created: Boolean = false,
)

@Serializable
data class PaymentDecisionRequest(
    val decision: String,
)

@Serializable
data class SearchScreenRequest(
    val source_app: String,
    val raw_query: String,
)

@Serializable
data class SearchScreenResponse(
    val flagged: Boolean = false,
    val risk_label: String? = null,
    val severity: NotificationSeverityDto? = null,
    val screening_layer: String = "keyword_rules",
)

@Serializable
data class ParentAiAskRequest(
    val child_user_id: Int,
    val question: String = "",
    val mode: String = "CUSTOM",
)

@Serializable
data class ParentAiAskResponse(
    val answer: String,
    val mode: String,
    val source: String = "fallback",
    val generated_at: String = "",
    val proposed_rules: List<ParentProposedRuleDto> = emptyList(),
)

@Serializable
data class ParentProposedRuleDto(
    val action: String,
    val label: String,
    val reason: String,
    val package_name: String? = null,
    val app_name: String? = null,
    val time_limit_mins: Int? = null,
    val name: String? = null,
    val schedule_type: String? = null,
    val start_time: String? = null,
    val end_time: String? = null,
    val days_of_week: List<Int>? = null,
)

data class ParentAiHistoryItem(
    val childUserId: Int,
    val mode: String,
    val question: String,
    val answer: String,
    val source: String,
    val generatedAt: String,
    val proposedRules: List<ParentProposedRuleDto> = emptyList(),
    val rulePlanStatus: String = "PENDING",
    val rulePlanError: String? = null,
)

@Serializable
data class ForecastPointDto(
    val day_offset: Int,
    val predicted_minutes: Int,
    val is_weekend: Boolean = false,
)

@Serializable
data class HabitForecastDto(
    val trend: String = "STEADY",
    val predicted_daily_avg_mins: Int = 0,
    val predicted_focus_score: Int = 0,
    val slope_mins_per_day: Double = 0.0,
    val points: List<ForecastPointDto> = emptyList(),
    val summary: String = "",
    val ai_source: String = "trend_model",
    val history_days: Int = 0,
)
