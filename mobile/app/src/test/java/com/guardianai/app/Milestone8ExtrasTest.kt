package com.guardianai.app

import com.guardianai.app.data.LocationHelper
import com.guardianai.app.data.LocationUpdateRequest
import com.guardianai.app.data.LocationUpdateResponse
import com.guardianai.app.data.LocationHistoryResponseDto
import com.guardianai.app.data.SosPinStatusDto
import com.guardianai.app.data.isValidSosPin
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Milestone8ExtrasTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun locationUploadThrottleRequiresTimeOrDistanceThreshold() {
        assertFalse(LocationHelper.shouldUploadLocation(60_000L, 10f))
        assertTrue(LocationHelper.shouldUploadLocation(2 * 60_000L, 10f))
        assertTrue(LocationHelper.shouldUploadLocation(30_000L, 50f))
        assertFalse(LocationHelper.shouldUploadLocation(119_000L, 49f))
    }

    @Test
    fun locationAndHistoryDtosSupportBackwardCompatibleDefaults() {
        val updateRequest = json.decodeFromString<LocationUpdateRequest>(
            """{"device_id":7,"latitude":10.0,"longitude":20.0,"battery_level":80}""",
        )
        assertFalse(updateRequest.is_mock)

        val updateResponse = json.decodeFromString<LocationUpdateResponse>(
            """{"device_id":7,"latest_lat":10.0,"latest_lng":20.0,"battery_level":80,"last_seen_at":"2026-12-20T00:00:00Z"}""",
        )
        assertFalse(updateResponse.mock_gps_detected)

        val history = json.decodeFromString<LocationHistoryResponseDto>(
            """
            {"child_user_id":3,"entries":[
              {"id":1,"device_id":7,"latitude":10.0,"longitude":20.0,"recorded_at":"2026-12-20T00:00:00Z"}
            ]}
            """.trimIndent(),
        )
        assertFalse(history.entries.single().is_mock)

        val pinStatus = json.decodeFromString<SosPinStatusDto>(
            """{"has_pin":true,"failed_attempts":2}""",
        )
        assertTrue(pinStatus.has_pin)
        assertEquals(2, pinStatus.failed_attempts)
        assertEquals(null, pinStatus.locked_until)
    }

    @Test
    fun zoneAndMockFieldsDeserializeWithSafeDefaults() {
        val geofence = json.decodeFromString<com.guardianai.app.data.GeofenceDto>(
            """
            {"id":1,"family_id":2,"child_user_id":3,"name":"Home","latitude":10.0,
             "longitude":20.0,"radius_meters":200,"notify_on_entry":true,
             "notify_on_exit":true,"is_active":true,"created_at":"2026-12-20T00:00:00Z"}
            """.trimIndent(),
        )
        assertEquals("SAFE", geofence.zone_type)

        val mockUpdate = json.decodeFromString<LocationUpdateResponse>(
            """{"device_id":7,"latest_lat":10.0,"latest_lng":20.0,"battery_level":80,"last_seen_at":"2026-12-20T00:00:00Z","mock_gps_detected":true}""",
        )
        assertTrue(mockUpdate.mock_gps_detected)
    }

    @Test
    fun pinValidationAcceptsOnlyFourToSixDigits() {
        assertTrue(isValidSosPin("1234"))
        assertTrue(isValidSosPin("123456"))
        assertFalse(isValidSosPin("123"))
        assertFalse(isValidSosPin("1234567"))
        assertFalse(isValidSosPin("12a4"))
        assertFalse(isValidSosPin(""))
    }
}
