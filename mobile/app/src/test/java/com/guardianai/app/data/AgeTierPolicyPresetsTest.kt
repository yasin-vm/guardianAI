package com.guardianai.app.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.int
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgeTierPolicyPresetsTest {
    @Test
    fun allAgeTierPayloadsIncludeEveryRequiredPolicyField() {
        val apps = listOf(
            app("com.example.social", "Social", "social"),
            app("com.example.video", "Video", "entertainment"),
            app("com.example.game", "Game", "game"),
            app("com.example.notes", "Notes", "productivity"),
            app("invalid.package", "   ", "social"),
        )
        val json = Json { explicitNulls = true }

        listOf("KIDS_6_10", "PRETEEN_11_14", "TEEN_15_17").forEach { tier ->
            val requests = AgeTierPolicyPresets.policyRequests(tier, apps)
            assertTrue("Expected installed preset apps for $tier", requests.isNotEmpty())
            requests.forEach { request ->
                val payload = json.encodeToJsonElement(PolicyWriteRequest.serializer(), request)
                    .let { it as kotlinx.serialization.json.JsonObject }
                assertEquals(
                    setOf("package_name", "app_name", "time_limit_mins", "is_blocked"),
                    payload.keys,
                )
                assertEquals(JsonPrimitive(request.package_name), payload["package_name"])
                assertEquals(JsonPrimitive(request.app_name), payload["app_name"])
                assertTrue((payload["time_limit_mins"] as JsonPrimitive).int > 0)
                assertEquals(JsonPrimitive(false), payload["is_blocked"])
            }
        }
    }

    @Test
    fun presetSkipsUnsupportedTiersAndMalformedAppNames() {
        assertTrue(AgeTierPolicyPresets.policyRequests("UNKNOWN", listOf(app("x.y", "X", "social"))).isEmpty())
        assertTrue(
            AgeTierPolicyPresets.policyRequests(
                "KIDS_6_10",
                listOf(app("com.example.social", " ", "social")),
            ).isEmpty(),
        )
    }

    private fun app(packageName: String, appName: String, category: String) =
        ParentInstalledAppDto(
            package_name = packageName,
            app_name = appName,
            category = category,
            is_blocked = false,
        )
}
