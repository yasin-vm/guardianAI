package com.guardianai.app.sync

import android.util.Log
import com.guardianai.app.data.AppPolicyDto
import com.guardianai.app.data.CachedPolicyEntity
import com.guardianai.app.data.FamilyRuleCache
import com.guardianai.app.data.PoliciesMyResponse
import com.guardianai.app.data.TelemetryDao
import com.guardianai.app.network.ApiService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal const val POLICY_SYNC_INTERVAL_MS = 15_000L
internal const val BLOCK_SCREEN_POLICY_SYNC_INTERVAL_MS = 15_000L

internal class PolicySyncGate(
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private val mutex = Mutex()
    private val lastSyncAt = mutableMapOf<Int, Long>()

    suspend fun <T> runIfDue(
        childUserId: Int,
        minIntervalMs: Long,
        sync: suspend () -> T,
    ): T? = mutex.withLock {
        require(minIntervalMs >= 0L)
        val now = nowMillis()
        if (minIntervalMs > 0L &&
            lastSyncAt[childUserId]?.let { now - it < minIntervalMs } == true
        ) {
            return@withLock null
        }
        val result = sync()
        lastSyncAt[childUserId] = nowMillis()
        result
    }
}

private val policySyncGate = PolicySyncGate()

internal suspend fun syncChildPoliciesToCache(
    api: ApiService,
    dao: TelemetryDao,
    childUserId: Int,
    minIntervalMs: Long = 0L,
): PoliciesMyResponse? = policySyncGate.runIfDue(childUserId, minIntervalMs) {
    withContext(Dispatchers.IO) {
        val response = api.getMyPolicies()
        Log.d(
            "GuardianBlock",
            "Synced policies: rules=${response.effectivePolicies.size} instantLocked=${response.instant_locked} schedules=${response.schedules.size}",
        )
        val currentPolicies = dao.policiesForChild(childUserId)
        replaceCachedPolicySnapshot(
            childUserId,
            response.effectivePolicies,
            currentPolicies,
            dao::replacePolicies,
        )
        val familyRules = FamilyRuleCache.fromResponse(response, childUserId)
        val cachedFamilyRules = dao.getFamilyRules(childUserId)
        if (cachedFamilyRules == null ||
            familyRules.copy(updatedAt = cachedFamilyRules.updatedAt) != cachedFamilyRules
        ) {
            dao.saveFamilyRules(familyRules)
        }
        response
    }
}

internal suspend fun replaceCachedPolicySnapshot(
    childUserId: Int,
    policies: List<AppPolicyDto>,
    currentPolicies: List<CachedPolicyEntity>,
    replace: suspend (Int, List<CachedPolicyEntity>) -> Unit,
) {
    val replacement = policies.toCachedPolicyEntities(childUserId)
    if (replacement != currentPolicies) {
        replace(childUserId, replacement)
    }
}

internal fun List<AppPolicyDto>.toCachedPolicyEntities(
    childUserId: Int,
): List<CachedPolicyEntity> = map { policy ->
    CachedPolicyEntity(
        childUserId = childUserId,
        packageName = policy.package_name,
        appName = policy.app_name,
        timeLimitMins = policy.time_limit_mins,
        isBlocked = policy.is_blocked,
        updatedAt = policy.updated_at,
    )
}.sortedBy { it.packageName }
