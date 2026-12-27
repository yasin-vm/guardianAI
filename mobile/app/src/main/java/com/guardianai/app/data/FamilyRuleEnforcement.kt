package com.guardianai.app.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.builtins.ListSerializer
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId

@Serializable
data class CachedScheduleRule(
    val scheduleType: String,
    val daysOfWeek: List<Int>? = null,
    val startTime: String,
    val endTime: String,
    val allowedPackages: List<String> = emptyList(),
    val isActive: Boolean = true,
)

@Serializable
data class CachedSmartException(
    val packageName: String,
    val expiresAt: String,
)

data class CachedFamilyRules(
    val schedules: List<CachedScheduleRule> = emptyList(),
    val instantLocked: Boolean = false,
    val ageGroup: String = "PRETEEN_11_14",
    val smartExceptions: List<CachedSmartException> = emptyList(),
)

class CorruptedFamilyRulesCacheException(cause: SerializationException) :
    IllegalStateException("Cached family rules could not be decoded.", cause)

object FamilyRuleCache {
    private val json = Json { ignoreUnknownKeys = true }

    fun fromResponse(response: PoliciesMyResponse, childUserId: Int): CachedFamilyRulesEntity =
        CachedFamilyRulesEntity(
            childUserId = childUserId,
            schedulesJson = json.encodeToString(
                ListSerializer(CachedScheduleRule.serializer()),
                response.schedules.map {
                    CachedScheduleRule(
                        scheduleType = it.schedule_type,
                        daysOfWeek = it.effectiveDays,
                        startTime = it.start_time,
                        endTime = it.end_time,
                        allowedPackages = it.allowed_packages,
                        isActive = it.effectiveActive,
                    )
                },
            ),
            smartExceptionsJson = json.encodeToString(
                ListSerializer(CachedSmartException.serializer()),
                response.effectiveExceptions.map {
                    CachedSmartException(it.package_name, it.expires_at)
                },
            ),
            instantLocked = response.instant_locked,
            ageGroup = response.age_group,
            updatedAt = System.currentTimeMillis(),
        )

    fun decode(entity: CachedFamilyRulesEntity?): CachedFamilyRules {
        if (entity == null) return CachedFamilyRules()
        return try {
            CachedFamilyRules(
                schedules = json.decodeFromString(
                    ListSerializer(CachedScheduleRule.serializer()),
                    entity.schedulesJson,
                ),
                instantLocked = entity.instantLocked,
                ageGroup = entity.ageGroup,
                smartExceptions = json.decodeFromString(
                    ListSerializer(CachedSmartException.serializer()),
                    entity.smartExceptionsJson,
                ),
            )
        } catch (error: SerializationException) {
            throw CorruptedFamilyRulesCacheException(error)
        }
    }

    fun decodeFailClosed(
        entity: CachedFamilyRulesEntity?,
        onCorrupt: () -> Unit,
    ): CachedFamilyRules =
        try {
            decode(entity)
        } catch (_: CorruptedFamilyRulesCacheException) {
            onCorrupt()
            CachedFamilyRules(instantLocked = true)
        }
}

object FamilyRuleEnforcement {
    fun reason(
        packageName: String,
        rules: CachedFamilyRules,
        nowEpochMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
        appPackageName: String = "com.guardianai.app",
        homePackageName: String? = null,
    ): PolicyBlockReason? {
        if (isEssential(packageName, appPackageName, homePackageName)) return null
        if (rules.instantLocked) return PolicyBlockReason.INSTANT_LOCK

        val now = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowEpochMillis), zoneId)
        if (rules.smartExceptions.any {
                it.packageName == packageName &&
                    (parseInstant(it.expiresAt)?.isAfter(now.atZone(zoneId).toInstant()) == true)
            }
        ) return null

        val activeSchedules = rules.schedules.filter { isActiveNow(it, now) }
        if (activeSchedules.isNotEmpty() &&
            activeSchedules.none { packageName in it.allowedPackages }
        ) {
            return PolicyBlockReason.SCHEDULE
        }
        return null
    }

    fun isActiveNow(schedule: CachedScheduleRule, now: LocalDateTime): Boolean {
        if (!schedule.isActive ||
            schedule.scheduleType.uppercase() !in setOf("BEDTIME", "SCHOOL")
        ) return false
        val start = parseTime(schedule.startTime) ?: return false
        val end = parseTime(schedule.endTime) ?: return false
        val startDay = if (end <= start && now.toLocalTime() < end) {
            now.toLocalDate().minusDays(1)
        } else {
            now.toLocalDate()
        }

        if (!matchesDay(schedule.daysOfWeek, startDay.dayOfWeek)) return false
        val currentTime = now.toLocalTime()
        return if (end > start) {
            !currentTime.isBefore(start) && currentTime.isBefore(end)
        } else {
            !currentTime.isBefore(start) || currentTime.isBefore(end)
        }
    }

    fun shouldBypassAppPolicy(
        packageName: String,
        rules: CachedFamilyRules,
        nowEpochMillis: Long,
        zoneId: ZoneId,
        appPackageName: String = "com.guardianai.app",
        homePackageName: String? = null,
    ): Boolean {
        if (isEssential(packageName, appPackageName, homePackageName) || rules.instantLocked) return true
        val now = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowEpochMillis), zoneId)
        if (rules.smartExceptions.any {
                it.packageName == packageName &&
                    (parseInstant(it.expiresAt)?.isAfter(now.atZone(zoneId).toInstant()) == true)
            }
        ) return true
        val activeSchedules = rules.schedules.filter { isActiveNow(it, now) }
        return activeSchedules.isNotEmpty() &&
            activeSchedules.any { packageName in it.allowedPackages }
    }

    fun nextSmartExceptionExpiryMillis(
        packageName: String,
        rules: CachedFamilyRules,
        nowEpochMillis: Long,
    ): Long? = rules.smartExceptions.asSequence()
        .filter { it.packageName == packageName }
        .mapNotNull { parseInstant(it.expiresAt)?.toEpochMilli() }
        .filter { it > nowEpochMillis }
        .minOrNull()

    private fun matchesDay(days: List<Int>?, dayOfWeek: DayOfWeek): Boolean {
        if (days == null) return true
        if (days.isEmpty()) return false
        return days.contains(dayOfWeek.value - 1)
    }

    private fun parseTime(value: String): LocalTime? =
        try {
            LocalTime.parse(value)
        } catch (_: Exception) {
            null
        }

    private fun parseInstant(value: String): Instant? =
        try {
            Instant.parse(value)
        } catch (_: Exception) {
            try {
                OffsetDateTime.parse(value).toInstant()
            } catch (_: Exception) {
                null
            }
        }

    private fun isEssential(
        packageName: String,
        appPackageName: String,
        homePackageName: String?,
    ): Boolean = packageName == appPackageName ||
        packageName == "com.guardianai.app" ||
        packageName == homePackageName ||
        packageName in ESSENTIAL_PACKAGES

    private val ESSENTIAL_PACKAGES = setOf(
        "com.android.dialer",
        "com.android.emergency",
        "com.android.incallui",
        "com.android.phone",
        "com.android.server.telecom",
        "com.google.android.dialer",
        "com.motorola.dialer",
        "com.samsung.android.dialer",
        "com.samsung.android.incallui",
    )
}
