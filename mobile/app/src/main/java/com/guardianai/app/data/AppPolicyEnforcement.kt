package com.guardianai.app.data

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import java.time.ZoneId

enum class PolicyBlockReason {
    APP_BLOCKED,
    TIME_LIMIT_REACHED,
    SCHEDULE,
    INSTANT_LOCK,
}

object AppPolicyEnforcement {
    fun reason(
        policy: CachedPolicyEntity?,
        todayMinutes: Int,
        packageName: String? = null,
        familyRules: CachedFamilyRules = CachedFamilyRules(),
        nowEpochMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        homePackageName: String? = null,
    ): PolicyBlockReason? {
        if (packageName != null) {
            val familyReason = FamilyRuleEnforcement.reason(
                packageName = packageName,
                rules = familyRules,
                nowEpochMillis = nowEpochMillis,
                zoneId = zoneId,
                homePackageName = homePackageName,
            )
            if (familyReason != null) return familyReason
            if (FamilyRuleEnforcement.shouldBypassAppPolicy(
                    packageName,
                    familyRules,
                    nowEpochMillis,
                    zoneId,
                    homePackageName = homePackageName,
                )
            ) return null
        }
        if (policy == null) return null
        if (policy.isBlocked) return PolicyBlockReason.APP_BLOCKED
        if (policy.timeLimitMins != null && todayMinutes >= policy.timeLimitMins) {
            return PolicyBlockReason.TIME_LIMIT_REACHED
        }
        return null
    }
}

object AccessibilityMonitor {
    fun isEnabled(context: Context): Boolean {
        val expected = ComponentName(context, GuardianAccessibilityService::class.java)
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        return enabledServices.split(':').any { entry ->
            ComponentName.unflattenFromString(entry) == expected
        }
    }
}
