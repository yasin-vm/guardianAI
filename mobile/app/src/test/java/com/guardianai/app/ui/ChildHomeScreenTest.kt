package com.guardianai.app.ui

import com.guardianai.app.data.AppPolicyDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChildHomeScreenTest {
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

        assertEquals(
            "3 min 12 sec",
            formatElapsedFocusDuration("2026-12-27T08:00:00Z", "2026-12-27T08:03:12Z"),
        )
        assertEquals(
            "25 min",
            formatElapsedFocusDuration("2026-12-27T08:00:00Z", "2026-12-27T08:25:00Z"),
        )
        assertNull(formatElapsedFocusDuration("2026-12-27T08:00:00Z", null))

        assertTrue(com.guardianai.app.data.FocusSessionStore.isFocusExemptPackage("com.guardianai.app"))
        assertTrue(com.guardianai.app.data.FocusSessionStore.isFocusExemptPackage("com.google.android.dialer"))
        assertTrue(com.guardianai.app.data.FocusSessionStore.isFocusExemptPackage("com.android.incallui"))
        assertTrue(com.guardianai.app.data.FocusSessionStore.isFocusExemptPackage("com.android.server.telecom"))
        assertTrue(com.guardianai.app.data.FocusSessionStore.isFocusExemptPackage("com.android.systemui"))
        assertFalse(com.guardianai.app.data.FocusSessionStore.isFocusExemptPackage("com.instagram.android"))
        assertFalse(com.guardianai.app.data.FocusSessionStore.isFocusExemptPackage("com.google.android.youtube"))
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
