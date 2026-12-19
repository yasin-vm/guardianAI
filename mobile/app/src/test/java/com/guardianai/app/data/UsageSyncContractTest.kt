package com.guardianai.app.data

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageSyncContractTest {
    private val json = Json { explicitNulls = true }

    @Test
    fun emptyUsageBatchStillCarriesExplicitNullActiveAppStatus() {
        val payload = json.encodeToJsonElement(
            UsageSyncRequest.serializer(),
            UsageSyncRequest(device_id = 4, entries = emptyList()),
        )

        assertTrue(payload.jsonObject["entries"]!!.jsonArray.isEmpty())
        assertEquals(JsonNull, payload.jsonObject["active_package"])
        assertEquals(JsonNull, payload.jsonObject["active_app_name"])
        assertEquals(JsonNull, payload.jsonObject["active_since"])
    }

    @Test
    fun activeAppMetadataUsesContractFieldNames() {
        val payload = json.encodeToString(
            UsageSyncRequest.serializer(),
            UsageSyncRequest(
                device_id = 4,
                entries = emptyList(),
                active_package = "com.example.study",
                active_app_name = "Study",
                active_since = "2026-12-16T05:30:12Z",
            ),
        )

        assertTrue(payload.contains("\"active_package\":\"com.example.study\""))
        assertTrue(payload.contains("\"active_app_name\":\"Study\""))
        assertTrue(payload.contains("\"active_since\":\"2026-12-16T05:30:12Z\""))
    }

    @Test
    fun syncDateSerializesWhenProvided() {
        val payload = json.encodeToString(
            UsageSyncRequest.serializer(),
            UsageSyncRequest(
                device_id = 4,
                entries = emptyList(),
                sync_date = "2026-12-16",
            ),
        )

        assertTrue(payload.contains("\"sync_date\":\"2026-12-16\""))
    }

    @Test
    fun opensAndUnlockCountsSerializeWithBackendFieldNames() {
        val payload = json.encodeToString(
            UsageSyncRequest.serializer(),
            UsageSyncRequest(
                device_id = 4,
                entries = listOf(
                    UsageSyncEntryDto(
                        app_name = "Study",
                        package_name = "com.example.study",
                        category = "productivity",
                        duration_mins = 30,
                        recorded_at = "2026-12-16T05:30:12Z",
                        usage_date = "2026-12-16",
                        launch_count = 3,
                    ),
                ),
                unlock_count = 42,
            ),
        )

        assertTrue(payload.contains("\"launch_count\":3"))
        assertTrue(payload.contains("\"unlock_count\":42"))
    }
}
