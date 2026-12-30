package com.guardianai.app.data

import android.content.pm.ApplicationInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class InstalledAppCatalogTest {
    @Test
    fun catalogFiltersSelfDeduplicatesAndSortsByHumanReadableName() {
        val apps = InstalledAppCatalog.toCatalogApps(
            listOf(
                LaunchableAppCandidate("com.example.zulu", "Zulu", ApplicationInfo.CATEGORY_GAME),
                LaunchableAppCandidate(
                    "com.example.beta",
                    "Beta",
                    ApplicationInfo.CATEGORY_SOCIAL,
                ),
                LaunchableAppCandidate(
                    "com.example.beta",
                    "Different duplicate label",
                    ApplicationInfo.CATEGORY_PRODUCTIVITY,
                ),
                LaunchableAppCandidate(
                    "com.guardianai.app",
                    "GuardianAI",
                    ApplicationInfo.CATEGORY_UNDEFINED,
                ),
            ),
            ownPackageName = "com.guardianai.app",
        )

        assertEquals(
            listOf("Beta", "Zulu"),
            apps.map(InstalledAppDto::app_name),
        )
        assertEquals("social", apps.first().category)
        assertEquals(listOf("com.example.beta", "com.example.zulu"), apps.map {
            it.package_name
        })
    }

    @Test
    fun mapsAndroidAppCategoriesToTheCatalogCategories() {
        assertEquals("game", InstalledAppCatalog.categoryFor(ApplicationInfo.CATEGORY_GAME))
        assertEquals("social", InstalledAppCatalog.categoryFor(ApplicationInfo.CATEGORY_SOCIAL))
        assertEquals(
            "entertainment",
            InstalledAppCatalog.categoryFor(ApplicationInfo.CATEGORY_VIDEO),
        )
        assertEquals(
            "productivity",
            InstalledAppCatalog.categoryFor(ApplicationInfo.CATEGORY_PRODUCTIVITY),
        )
        assertEquals("other", InstalledAppCatalog.categoryFor(ApplicationInfo.CATEGORY_UNDEFINED))
    }

    @Test
    fun browsersStayInBrowserCategoryEvenWhenAndroidMarksThemSocial() {
        listOf(
            "com.android.chrome",
            "org.mozilla.firefox",
            "com.microsoft.emmx",
            "com.brave.browser",
        ).forEach { packageName ->
            assertEquals(
                packageName,
                "browser",
                InstalledAppCatalog.categoryFor(
                    packageName,
                    ApplicationInfo.CATEGORY_SOCIAL,
                ),
            )
        }
    }
}
