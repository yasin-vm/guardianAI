package com.guardianai.app.sync

import com.guardianai.app.data.AppPolicyDto
import com.guardianai.app.data.AppPolicyEnforcement
import com.guardianai.app.data.CachedPolicyEntity
import com.guardianai.app.data.PolicyBlockReason
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PolicyCacheSyncTest {
    @Test
    fun policySyncGateSkipsASecondPollInsideTheMinimumInterval() = runBlocking {
        var now = 1_000L
        val gate = PolicySyncGate { now }
        var requestCount = 0

        assertEquals(
            "first",
            gate.runIfDue(CHILD_ID, POLICY_SYNC_INTERVAL_MS) {
                requestCount += 1
                "first"
            },
        )
        now += 3_000L
        assertNull(
            gate.runIfDue(CHILD_ID, POLICY_SYNC_INTERVAL_MS) {
                requestCount += 1
                "duplicate"
            },
        )
        assertEquals(1, requestCount)

        now += POLICY_SYNC_INTERVAL_MS
        assertEquals(
            "next",
            gate.runIfDue(CHILD_ID, POLICY_SYNC_INTERVAL_MS) {
                requestCount += 1
                "next"
            },
        )
        assertEquals(2, requestCount)

        assertEquals(
            "explicit",
            gate.runIfDue(CHILD_ID, minIntervalMs = 0L) {
                requestCount += 1
                "explicit"
            },
        )
        assertEquals(3, requestCount)
    }

    @Test
    fun fifteenSecondPolicySyncReplacementClearsTheCurrentBlockReason() = runBlocking {
        assertEquals(15_000L, POLICY_SYNC_INTERVAL_MS)
        val cache = mutableListOf(
            cachedPolicy(CHILD_ID, "com.android.calculator2", "Calculator", blocked = true),
        )
        assertEquals(
            PolicyBlockReason.APP_BLOCKED,
            AppPolicyEnforcement.reason(
                cache.single(),
                todayMinutes = 0,
                packageName = "com.android.calculator2",
            ),
        )

        replaceCachedPolicySnapshot(CHILD_ID, emptyList(), cache.toList()) { childId, replacement ->
            cache.removeAll { it.childUserId == childId }
            cache.addAll(replacement)
        }

        assertNull(
            AppPolicyEnforcement.reason(
                cache.firstOrNull { it.packageName == "com.android.calculator2" },
                todayMinutes = 0,
                packageName = "com.android.calculator2",
            ),
        )
    }

    @Test
    fun serverSnapshotRemovesDeletedAndAllowedPackages() = runBlocking {
        val cache = mutableListOf(
            cachedPolicy(CHILD_ID, "com.android.calculator2", "Calculator", blocked = true),
            cachedPolicy(CHILD_ID, "com.example.video", "Video", blocked = true),
            cachedPolicy(OTHER_CHILD_ID, "com.android.calculator2", "Calculator", blocked = true),
        )

        replaceCachedPolicySnapshot(
            CHILD_ID,
            listOf(serverPolicy("com.example.video", "Video")),
            cache.filter { it.childUserId == CHILD_ID },
        ) { childId, replacement ->
            cache.removeAll { it.childUserId == childId }
            cache.addAll(replacement)
        }

        assertEquals(
            listOf(
                OTHER_CHILD_ID to "com.android.calculator2",
                CHILD_ID to "com.example.video",
            ),
            cache.map { it.childUserId to it.packageName },
        )
    }

    @Test
    fun emptyServerSnapshotDeletesAllCachedPoliciesForChild() = runBlocking {
        val cache = mutableListOf(
            cachedPolicy(CHILD_ID, "com.android.calculator2", "Calculator", blocked = true),
            cachedPolicy(OTHER_CHILD_ID, "com.example.video", "Video", blocked = true),
        )

        replaceCachedPolicySnapshot(
            CHILD_ID,
            emptyList(),
            cache.filter { it.childUserId == CHILD_ID },
        ) { childId, replacement ->
            cache.removeAll { it.childUserId == childId }
            cache.addAll(replacement)
        }

        assertEquals(
            listOf(OTHER_CHILD_ID to "com.example.video"),
            cache.map { it.childUserId to it.packageName },
        )
    }

    @Test
    fun identicalPolicySnapshotDoesNotRewriteRoomCache() = runBlocking {
        val existing = listOf(cachedPolicy(CHILD_ID, "com.example.video", "Video", blocked = true))
        var replaceCount = 0

        replaceCachedPolicySnapshot(
            CHILD_ID,
            listOf(serverPolicy("com.example.video", "Video")),
            existing,
        ) { _, _ -> replaceCount += 1 }

        assertEquals(0, replaceCount)
    }

    private fun serverPolicy(packageName: String, appName: String) = AppPolicyDto(
        id = 1,
        family_id = 1,
        child_user_id = CHILD_ID,
        app_name = appName,
        package_name = packageName,
        is_blocked = true,
        updated_at = "2026-12-16T00:00:00Z",
    )

    private fun cachedPolicy(
        childId: Int,
        packageName: String,
        appName: String,
        blocked: Boolean,
    ) = CachedPolicyEntity(
        childUserId = childId,
        packageName = packageName,
        appName = appName,
        timeLimitMins = null,
        isBlocked = blocked,
        updatedAt = "2026-12-16T00:00:00Z",
    )

    private companion object {
        const val CHILD_ID = 7
        const val OTHER_CHILD_ID = 8
    }
}
