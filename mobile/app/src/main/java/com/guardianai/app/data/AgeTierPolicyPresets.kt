package com.guardianai.app.data

/** Builds complete, schema-valid requests for apps in a tier's preset categories. */
object AgeTierPolicyPresets {
    fun policyRequests(
        ageGroup: String,
        apps: List<ParentInstalledAppDto>,
    ): List<PolicyWriteRequest> {
        val limits = when (ageGroup) {
            "KIDS_6_10" -> mapOf("social" to 30, "entertainment" to 45, "game" to 45)
            "PRETEEN_11_14" -> mapOf("social" to 60, "game" to 90)
            "TEEN_15_17" -> mapOf("social" to 120, "game" to 120, "entertainment" to 120)
            else -> return emptyList()
        }
        return apps.mapNotNull { app ->
            val packageName = app.package_name.trim()
            val appName = app.app_name.trim()
            val timeLimit = limits[app.category.trim().lowercase()] ?: return@mapNotNull null
            if (packageName.isEmpty() || packageName.length > 255 ||
                appName.isEmpty() || appName.length > 200
            ) {
                return@mapNotNull null
            }
            PolicyWriteRequest(
                package_name = packageName,
                app_name = appName,
                time_limit_mins = timeLimit,
                is_blocked = false,
            )
        }
    }
}
