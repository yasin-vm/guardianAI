package com.guardianai.app.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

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
)

@Serializable
data class UsageSyncRequest(
    val device_id: Int,
    val entries: List<UsageSyncEntryDto>,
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
)

@Serializable
data class UsageSummaryDto(
    val child_user_id: Int,
    val total_mins: Int,
    val entries: List<UsageEntryDto>,
)

@Serializable
data class LocationUpdateRequest(
    val device_id: Int,
    val latitude: Double,
    val longitude: Double,
    val battery_level: Int,
)

@Serializable
data class LocationUpdateResponse(
    val device_id: Int,
    val latest_lat: Double,
    val latest_lng: Double,
    val battery_level: Int,
    val last_seen_at: String,
)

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
    val is_blocked: Boolean = false,
)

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

fun hasGrantedConsent(
    consents: List<ConsentPermissionDto>,
    permission: ConsentType,
): Boolean = consents.any {
    it.permission_type == permission && it.status == ConsentStatus.GRANTED
}
