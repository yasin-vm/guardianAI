package com.guardianai.app.sync

import com.guardianai.app.data.AppPolicyDto
import com.guardianai.app.data.CachedPolicyEntity
import com.guardianai.app.data.FamilyRuleCache
import com.guardianai.app.data.TelemetryDao
import com.guardianai.app.network.ApiService

internal const val POLICY_SYNC_INTERVAL_MS = 3_000L
internal const val BLOCK_SCREEN_POLICY_SYNC_INTERVAL_MS = 2_000L

internal suspend fun syncChildPoliciesToCache(
    api: ApiService,
    dao: TelemetryDao,
    childUserId: Int,
) {
    val response = api.getMyPolicies()
    replaceCachedPolicySnapshot(
        childUserId,
        response.effectivePolicies,
        dao::replacePolicies,
    )
    dao.saveFamilyRules(FamilyRuleCache.fromResponse(response, childUserId))
}

internal suspend fun replaceCachedPolicySnapshot(
    childUserId: Int,
    policies: List<AppPolicyDto>,
    replace: suspend (Int, List<CachedPolicyEntity>) -> Unit,
) {
    replace(childUserId, policies.toCachedPolicyEntities(childUserId))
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
}
