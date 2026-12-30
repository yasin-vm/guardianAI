package com.guardianai.app.data

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo

data class LaunchableAppCandidate(
    val packageName: String,
    val appName: String,
    val categoryCode: Int,
)

object InstalledAppCatalog {
    fun collect(context: Context): List<InstalledAppDto> {
        val packageManager = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
        val candidates = packageManager.queryIntentActivities(
            launcherIntent,
            0,
        ).mapNotNull { resolved ->
            val activity = resolved.activityInfo ?: return@mapNotNull null
            val applicationInfo = activity.applicationInfo ?: return@mapNotNull null
            LaunchableAppCandidate(
                packageName = activity.packageName,
                appName = packageManager.getApplicationLabel(applicationInfo).toString(),
                categoryCode = applicationInfo.category,
            )
        }
        return toCatalogApps(candidates, context.packageName)
    }

    internal fun toCatalogApps(
        candidates: Iterable<LaunchableAppCandidate>,
        ownPackageName: String,
    ): List<InstalledAppDto> =
        candidates
            .asSequence()
            .filter {
                it.packageName.isNotBlank() &&
                    it.packageName != ownPackageName &&
                    it.appName.isNotBlank()
            }
            .distinctBy(LaunchableAppCandidate::packageName)
            .map {
                InstalledAppDto(
                    package_name = it.packageName,
                    app_name = it.appName.trim(),
                    category = categoryFor(it.packageName, it.categoryCode),
                )
            }
            .sortedWith(
                compareBy<InstalledAppDto, String>(String.CASE_INSENSITIVE_ORDER) {
                    it.app_name
                }
                    .thenBy { it.package_name },
            )
            .toList()

    internal fun categoryFor(category: Int): String = when (category) {
        ApplicationInfo.CATEGORY_GAME -> "game"
        ApplicationInfo.CATEGORY_SOCIAL -> "social"
        ApplicationInfo.CATEGORY_PRODUCTIVITY -> "productivity"
        ApplicationInfo.CATEGORY_VIDEO -> "entertainment"
        else -> "other"
    }

    internal fun categoryFor(packageName: String, category: Int): String =
        if (packageName.lowercase() in BROWSER_PACKAGES) {
            "browser"
        } else {
            categoryFor(category)
        }

    private val BROWSER_PACKAGES = setOf(
        "com.android.chrome",
        "com.google.android.chrome",
        "org.mozilla.firefox",
        "com.microsoft.emmx",
        "com.brave.browser",
        "com.sec.android.app.sbrowser",
        "com.opera.browser",
        "com.opera.mini.native",
        "com.duckduckgo.mobile.android",
    )
}
