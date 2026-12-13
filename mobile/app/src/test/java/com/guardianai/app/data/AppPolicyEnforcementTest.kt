package com.guardianai.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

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
