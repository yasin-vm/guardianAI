package com.guardianai.app.ui

import com.guardianai.app.data.AppPolicyDto
import com.guardianai.app.data.AuditEntryDto
import com.guardianai.app.data.AuditResult
import com.guardianai.app.data.UserRole
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChildHomeScreenTest {
    @Test
    fun auditLogTimestampUsesReadableLocalTime() {
        assertEquals(
            "30 Dec, 10:51 pm",
            formatAuditLogTimestamp(
                "2026-12-30T17:21:38.044103Z",
                ZoneId.of("Asia/Kolkata"),
            ),
        )
    }

    @Test
    fun consecutiveAuditEntriesCollapseOnlyWithinSixtySeconds() {
        fun entry(
            id: Int,
            action: String = "READ",
            createdAt: String,
        ) = AuditEntryDto(
            id = id,
            actor_user_id = 7,
            actor_name = "Parent",
            actor_role = UserRole.PARENT,
            action = action,
            resource = "usage summary",
            result = AuditResult.ALLOWED,
            created_at = createdAt,
        )

        val groups = groupAuditEntries(
            listOf(
                entry(1, createdAt = "2026-12-30T17:00:00Z"),
                entry(2, createdAt = "2026-12-30T17:00:45Z"),
                entry(3, createdAt = "2026-12-30T17:01:01Z"),
                entry(4, action = "EXPORT", createdAt = "2026-12-30T17:01:10Z"),
            ),
        )

        assertEquals(listOf(2, 1, 1), groups.map { it.count })
    }

    @Test
    fun familyRulesCardIsHiddenWithoutAnActiveRuleOrInstantLock() {
        assertFalse(GuardianUiState().shouldShowFamilyRules())
        assertFalse(
            GuardianUiState(
                policies = listOf(policy(isBlocked = false, timeLimitMins = null)),
            ).shouldShowFamilyRules(),
        )
    }

    @Test
    fun familyRulesCardIsShownForActiveRulesAndInstantLock() {
        assertTrue(
            GuardianUiState(
                policies = listOf(policy(isBlocked = true, timeLimitMins = null)),
            ).shouldShowFamilyRules(),
        )
        assertTrue(
            GuardianUiState(
                policies = listOf(policy(isBlocked = false, timeLimitMins = 30)),
            ).shouldShowFamilyRules(),
        )
        assertTrue(GuardianUiState(instantLocked = true).shouldShowFamilyRules())
    }

    @Test
    fun studyChatCaptionsAreHumanFriendlyAndHideDirectChat() {
        assertEquals("Hint", studyChatCaption("hint_first", true, false))
        assertEquals("Step-by-step", studyChatCaption("step_by_step", true, false))
        assertEquals("Explanation", studyChatCaption("answer_revealed", true, false))
        assertNull(studyChatCaption("direct_chat", true, false))
        assertNull(studyChatCaption("hint_first", false, false))
        assertEquals("Support", studyChatCaption("direct_chat", true, true))
    }

    @Test
    fun replaceAndUpsertConsentUpdateOnlyTargetedPermission() {
        val initial = listOf(
            com.guardianai.app.data.ConsentPermissionDto(
                permission_type = com.guardianai.app.data.ConsentType.USAGE_SUMMARY,
                status = com.guardianai.app.data.ConsentStatus.REVOKED,
                updated_at = "2026-01-01T00:00:00Z",
            ),
            com.guardianai.app.data.ConsentPermissionDto(
                permission_type = com.guardianai.app.data.ConsentType.LIVE_LOCATION,
                status = com.guardianai.app.data.ConsentStatus.GRANTED,
                updated_at = "2026-01-01T00:00:00Z",
            ),
        )

        val optimistic = replaceConsentStatus(
            consents = initial,
            permission = com.guardianai.app.data.ConsentType.USAGE_SUMMARY,
            status = com.guardianai.app.data.ConsentStatus.GRANTED,
        )
        assertEquals(2, optimistic.size)
        assertEquals(com.guardianai.app.data.ConsentStatus.GRANTED, optimistic[0].status)
        assertEquals(com.guardianai.app.data.ConsentStatus.GRANTED, optimistic[1].status)

        val reverted = replaceConsentStatus(
            consents = optimistic,
            permission = com.guardianai.app.data.ConsentType.USAGE_SUMMARY,
            status = com.guardianai.app.data.ConsentStatus.REVOKED,
        )
        assertEquals(com.guardianai.app.data.ConsentStatus.REVOKED, reverted[0].status)
        assertEquals(com.guardianai.app.data.ConsentStatus.GRANTED, reverted[1].status)

        val added = upsertConsentDto(
            consents = initial,
            saved = com.guardianai.app.data.ConsentPermissionDto(
                permission_type = com.guardianai.app.data.ConsentType.FLAGGED_SEARCHES,
                status = com.guardianai.app.data.ConsentStatus.GRANTED,
                updated_at = "2026-01-02T00:00:00Z",
            ),
        )
        assertEquals(3, added.size)
        assertEquals(com.guardianai.app.data.ConsentType.FLAGGED_SEARCHES, added[2].permission_type)
    }

    @Test
    fun detectsXiaomiRedmiAndPocoDevicesCaseInsensitively() {
        assertTrue(isXiaomiFamilyDevice(manufacturer = "Xiaomi", brand = "Xiaomi"))
        assertTrue(isXiaomiFamilyDevice(manufacturer = "Xiaomi", brand = "POCO"))
        assertTrue(isXiaomiFamilyDevice(manufacturer = "xiaomi", brand = "Redmi"))
        assertTrue(isXiaomiFamilyDevice(manufacturer = "Unknown", brand = "poco"))
        assertFalse(isXiaomiFamilyDevice(manufacturer = "Google", brand = "google"))
        assertFalse(isXiaomiFamilyDevice(manufacturer = "samsung", brand = "samsung"))
    }

    @Test
    fun focusCountdownFormatsAndClampsCleanly() {
        assertEquals("25:00", formatFocusCountdown(1_500L))
        assertEquals("00:59", formatFocusCountdown(59L))
        assertEquals("00:00", formatFocusCountdown(-10L))
        val remaining = remainingFocusSeconds(
            startedAtIso = "2026-12-27T08:00:00Z",
            durationMins = 25,
            nowEpochMillis = java.time.Instant.parse("2026-12-27T08:10:00Z").toEpochMilli(),
        )
        assertEquals(900L, remaining)
    }

    @Test
    fun focusStatusLabelsElapsedTimeAndExemptPackagesWork() {
        assertEquals("Completed", focusStatusLabel("COMPLETED"))
        assertEquals("Ended Early", focusStatusLabel("CANCELLED"))
        assertEquals("Focusing Now", focusStatusLabel("ACTIVE"))
        assertEquals("Expired", focusStatusLabel("ACTIVE", expired = true))

        assertEquals(
            "3 min 12 sec",
            formatElapsedFocusDuration("2026-12-27T08:00:00Z", "2026-12-27T08:03:12Z"),
        )
        assertEquals(
            "25 min",
            formatElapsedFocusDuration("2026-12-27T08:00:00Z", "2026-12-27T08:25:00Z"),
        )
        assertEquals(
            "15 min",
            formatElapsedFocusDuration(
                startedAtIso = "2026-12-27T08:00:00Z",
                endedAtIso = "2026-12-27T09:24:00Z",
                plannedDurationMins = 15,
            ),
        )
        assertTrue(
            isFocusSessionExpired(
                status = "ACTIVE",
                startedAtIso = "2026-12-27T08:00:00Z",
                durationMins = 15,
                nowEpochMillis = java.time.Instant.parse("2026-12-27T08:20:00Z").toEpochMilli(),
            ),
        )
        assertNull(formatElapsedFocusDuration("2026-12-27T08:00:00Z", null))

        assertTrue(com.guardianai.app.data.FocusSessionStore.isFocusExemptPackage("com.guardianai.app"))
        assertTrue(com.guardianai.app.data.FocusSessionStore.isFocusExemptPackage("com.google.android.dialer"))
        assertTrue(com.guardianai.app.data.FocusSessionStore.isFocusExemptPackage("com.android.incallui"))
        assertTrue(com.guardianai.app.data.FocusSessionStore.isFocusExemptPackage("com.android.server.telecom"))
        assertTrue(com.guardianai.app.data.FocusSessionStore.isFocusExemptPackage("com.android.systemui"))
        assertTrue(com.guardianai.app.data.FocusSessionStore.isFocusExemptPackage("com.miui.securitycenter"))
        assertTrue(com.guardianai.app.data.FocusSessionStore.isFocusExemptPackage("com.miui.securityadd"))
        assertTrue(com.guardianai.app.data.FocusSessionStore.isFocusExemptPackage("com.android.settings"))
        assertTrue(com.guardianai.app.data.FocusSessionStore.isFocusExemptPackage("com.google.android.permissioncontroller"))
        assertTrue(com.guardianai.app.data.FocusSessionStore.isFocusExemptPackage("com.android.packageinstaller"))
        assertTrue(
            com.guardianai.app.data.FocusSessionStore.isFocusExemptPackage(
                packageName = "com.miui.home",
                homePackageName = "com.miui.home",
            ),
        )
        assertFalse(com.guardianai.app.data.FocusSessionStore.isFocusExemptPackage("com.instagram.android"))
        assertFalse(com.guardianai.app.data.FocusSessionStore.isFocusExemptPackage("com.google.android.youtube"))
    }

    @Test
    fun weeklyGoalLabelsAndUnitsAreReadable() {
        assertEquals("Focus minutes", weeklyGoalLabel("FOCUS_MINUTES"))
        assertEquals("min", weeklyGoalUnit("FOCUS_MINUTES"))
        assertEquals("Completed sessions", weeklyGoalLabel("COMPLETED_SESSIONS"))
        assertEquals("sessions", weeklyGoalUnit("COMPLETED_SESSIONS"))
    }

    @Test
    fun activeAppRecencyFormatsClearly() {
        val now = java.time.Instant.parse("2026-12-27T10:00:00Z").toEpochMilli()
        assertEquals("Active now", formatActiveAppRecency("2026-12-27T09:59:30Z", now))
        assertEquals("Last seen 5 min ago", formatActiveAppRecency("2026-12-27T09:55:00Z", now))
        assertEquals("Last seen 1 hr ago", formatActiveAppRecency("2026-12-27T09:00:00Z", now))
        assertEquals("Last seen 3 hrs ago", formatActiveAppRecency("2026-12-27T07:00:00Z", now))
    }

    @Test
    fun activeAppUsageDetailMatchesCaseInsensitivelyAndHandlesNullOpens() {
        val entries = listOf(
            com.guardianai.app.data.UsageEntryDto(
                id = 1,
                device_id = 1,
                app_name = "YouTube",
                package_name = "com.google.android.youtube",
                category = "Video",
                duration_mins = 42,
                recorded_at = "2026-12-27T10:00:00Z",
                launch_count = 6,
            ),
            com.guardianai.app.data.UsageEntryDto(
                id = 2,
                device_id = 1,
                app_name = "Notes",
                package_name = "com.example.notes",
                category = "Productivity",
                duration_mins = 10,
                recorded_at = "2026-12-27T10:00:00Z",
                launch_count = null,
            ),
        )
        assertEquals(
            "42m today · 6 opens",
            formatActiveAppUsageDetail("COM.GOOGLE.ANDROID.YOUTUBE", entries),
        )
        assertEquals(
            "10m today",
            formatActiveAppUsageDetail("com.example.notes", entries),
        )
        assertEquals(
            "Just opened",
            formatActiveAppUsageDetail("com.example.newapp", entries),
        )
    }

    @Test
    fun feedbackAutoDismissDurationMatchesTone() {
        assertEquals(2_800L, feedbackAutoDismissMillis(FeedbackTone.SUCCESS))
        assertEquals(2_800L, feedbackAutoDismissMillis(FeedbackTone.INFO))
        assertEquals(4_000L, feedbackAutoDismissMillis(FeedbackTone.ERROR))
    }

    @Test
    fun autonomyTierLabelsAreHumanFriendly() {
        assertEquals("Trusted", autonomyTierLabel("TRUSTED"))
        assertEquals("Steady", autonomyTierLabel("STEADY"))
        assertEquals("Building", autonomyTierLabel("BUILDING"))
    }

    @Test
    fun guidedSetupLockFormatsMissingPermissionsClearly() {
        assertEquals(
            "Usage Access, Location",
            com.guardianai.app.data.GuidedSetupLockStore.formatMissingSummary(
                listOf("Usage Access", "Location"),
            ),
        )
    }

    private fun policy(isBlocked: Boolean, timeLimitMins: Int?) = AppPolicyDto(
        id = 1,
        family_id = 1,
        child_user_id = 1,
        app_name = "Example",
        package_name = "com.example",
        time_limit_mins = timeLimitMins,
        is_blocked = isBlocked,
        updated_at = "",
    )
}
