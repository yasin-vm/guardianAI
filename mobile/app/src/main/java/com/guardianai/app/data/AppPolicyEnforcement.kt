package com.guardianai.app.data

import android.content.ComponentName
import android.content.Context
import android.provider.Settings

enum class PolicyBlockReason {
    APP_BLOCKED,
    TIME_LIMIT_REACHED,
}

object AppPolicyEnforcement {
    fun reason(
        policy: CachedPolicyEntity?,
        todayMinutes: Int,
    ): PolicyBlockReason? {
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
