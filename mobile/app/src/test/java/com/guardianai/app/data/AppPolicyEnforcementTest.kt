package com.guardianai.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class AppPolicyEnforcementTest {
    @Test
    fun explicitBlockTakesPrecedenceOverTimeLimit() {
        val policy = policy(timeLimitMins = 60, isBlocked = true)

        assertEquals(
            PolicyBlockReason.APP_BLOCKED,
            AppPolicyEnforcement.reason(policy, todayMinutes = 0),
        )
    }

    @Test
    fun timeLimitBlocksAtTheExactConfiguredMinute() {
        val policy = policy(timeLimitMins = 30)

        assertNull(AppPolicyEnforcement.reason(policy, todayMinutes = 29))
        assertEquals(
            PolicyBlockReason.TIME_LIMIT_REACHED,
            AppPolicyEnforcement.reason(policy, todayMinutes = 30),
        )
    }

    @Test
    fun missingPolicyDoesNotBlock() {
        assertNull(AppPolicyEnforcement.reason(policy = null, todayMinutes = 100))
    }

    @Test
    fun activeSchoolWindowBlocksNonWhitelistedAppsButAllowsStudyPackages() {
        val rules = CachedFamilyRules(
            schedules = listOf(
                CachedScheduleRule(
                    scheduleType = "SCHOOL",
                    daysOfWeek = listOf(0, 1, 2, 3, 4),
                    startTime = "09:00:00",
                    endTime = "15:00:00",
                    allowedPackages = listOf("com.example.study"),
                ),
            ),
        )
        val now = Instant.parse("2026-12-14T10:00:00Z").toEpochMilli()

        assertEquals(
            PolicyBlockReason.SCHEDULE,
            AppPolicyEnforcement.reason(
                policy = null,
                todayMinutes = 0,
                packageName = "com.example.video",
                familyRules = rules,
                nowEpochMillis = now,
                zoneId = ZoneId.of("UTC"),
            ),
        )
        assertNull(
            AppPolicyEnforcement.reason(
                policy = policy(isBlocked = true),
                todayMinutes = 100,
                packageName = "com.example.study",
                familyRules = rules,
                nowEpochMillis = now,
                zoneId = ZoneId.of("UTC"),
            ),
        )
    }

    @Test
    fun instantLockKeepsEmergencyAccessAndExpiresExceptionsExactly() {
        val now = Instant.parse("2026-12-14T10:00:00Z").toEpochMilli()
        val lockedRules = CachedFamilyRules(instantLocked = true)
        assertEquals(
            PolicyBlockReason.INSTANT_LOCK,
            AppPolicyEnforcement.reason(
                policy = null,
                todayMinutes = 0,
                packageName = "com.example.video",
                familyRules = lockedRules,
                nowEpochMillis = now,
                zoneId = ZoneId.of("UTC"),
            ),
        )
        assertNull(
            AppPolicyEnforcement.reason(
                policy = policy(isBlocked = true),
                todayMinutes = 100,
                packageName = "com.android.dialer",
                familyRules = lockedRules,
                nowEpochMillis = now,
                zoneId = ZoneId.of("UTC"),
            ),
        )

        val scheduled = CachedFamilyRules(
            schedules = listOf(
                CachedScheduleRule(
                    scheduleType = "BEDTIME",
                    daysOfWeek = (0..6).toList(),
                    startTime = "00:00",
                    endTime = "23:59",
                ),
            ),
            smartExceptions = listOf(
                CachedSmartException(
                    packageName = "com.example.video",
                    expiresAt = "2026-12-14T10:00:00Z",
                ),
            ),
        )
        assertNull(
            FamilyRuleEnforcement.reason(
                "com.example.video",
                scheduled,
                now - 1,
                ZoneId.of("UTC"),
            ),
        )
        assertEquals(
            PolicyBlockReason.SCHEDULE,
            FamilyRuleEnforcement.reason(
                "com.example.video",
                scheduled,
                now,
                ZoneId.of("UTC"),
            ),
        )
    }

    @Test
    fun essentialAllowlistIsExactAndResolvedHomePackagePasses() {
        val locked = CachedFamilyRules(instantLocked = true)

        assertNull(
            AppPolicyEnforcement.reason(
                policy = policy(isBlocked = true),
                todayMinutes = 0,
                packageName = "com.google.android.dialer",
                familyRules = locked,
            ),
        )
        assertNull(
            AppPolicyEnforcement.reason(
                policy = policy(isBlocked = true),
                todayMinutes = 0,
                packageName = "com.android.incallui",
                familyRules = locked,
            ),
        )
        assertNull(
            AppPolicyEnforcement.reason(
                policy = policy(isBlocked = true),
                todayMinutes = 0,
                packageName = "com.android.server.telecom",
                familyRules = locked,
            ),
        )
        assertNull(
            AppPolicyEnforcement.reason(
                policy = policy(isBlocked = true),
                todayMinutes = 0,
                packageName = "com.example.my-dialer",
                familyRules = locked,
                homePackageName = "com.example.my-dialer",
            ),
        )
        assertEquals(
            PolicyBlockReason.INSTANT_LOCK,
            AppPolicyEnforcement.reason(
                policy = null,
                todayMinutes = 0,
                packageName = "com.example.dialer-helper",
                familyRules = locked,
            ),
        )
        val schedule = CachedFamilyRules(
            schedules = listOf(
                CachedScheduleRule(
                    scheduleType = "BEDTIME",
                    daysOfWeek = listOf(0),
                    startTime = "00:00",
                    endTime = "23:59",
                ),
            ),
        )
        assertNull(
            FamilyRuleEnforcement.reason(
                packageName = "com.oem.launcher",
                rules = schedule,
                nowEpochMillis = Instant.parse("2026-12-14T10:00:00Z").toEpochMilli(),
                zoneId = ZoneId.of("UTC"),
                homePackageName = "com.oem.launcher",
            ),
        )
    }

    @Test
    fun corruptedFamilyRuleCacheThrowsAndUsesFailClosedFallback() {
        val corrupt = CachedFamilyRulesEntity(
            childUserId = 1,
            schedulesJson = "{",
            smartExceptionsJson = "[]",
            instantLocked = false,
            ageGroup = "PRETEEN_11_14",
            updatedAt = 0,
        )

        org.junit.Assert.assertThrows(
            CorruptedFamilyRulesCacheException::class.java,
        ) { FamilyRuleCache.decode(corrupt) }
        var reported = false
        val fallback = FamilyRuleCache.decodeFailClosed(corrupt) { reported = true }
        assertTrue(reported)
        assertTrue(fallback.instantLocked)
        assertEquals(
            PolicyBlockReason.INSTANT_LOCK,
            FamilyRuleEnforcement.reason(
                "com.example.app",
                fallback,
                nowEpochMillis = 0,
                zoneId = ZoneId.of("UTC"),
            ),
        )
    }

    @Test
    fun smartExceptionExpiryDeadlineCanScheduleExactRecheck() {
        val expiresAt = Instant.parse("2026-12-14T10:00:00Z").toEpochMilli()
        val rules = CachedFamilyRules(
            smartExceptions = listOf(
                CachedSmartException(
                    packageName = "com.example.app",
                    expiresAt = "2026-12-14T10:00:00Z",
                ),
            ),
        )

        assertEquals(
            expiresAt,
            FamilyRuleEnforcement.nextSmartExceptionExpiryMillis(
                "com.example.app",
                rules,
                expiresAt - 1,
            ),
        )
        assertNull(
            FamilyRuleEnforcement.nextSmartExceptionExpiryMillis(
                "com.example.app",
                rules,
                expiresAt,
            ),
        )
    }

    private fun policy(
        timeLimitMins: Int? = null,
        isBlocked: Boolean = false,
    ) = CachedPolicyEntity(
        childUserId = 1,
        packageName = "com.example.app",
        appName = "Example",
        timeLimitMins = timeLimitMins,
        isBlocked = isBlocked,
        updatedAt = "2026-12-11T00:00:00Z",
    )
}
