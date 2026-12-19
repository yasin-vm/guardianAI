package com.guardianai.app.data

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationSafetyModelsTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun parsesSosEventAndGeofenceResponses() {
        val sos = json.decodeFromString<SosEventDto>(
            """{"id":7,"family_id":2,"child_user_id":3,"latitude":47.6,"longitude":-122.3,"accuracy_meters":8.5,"note":"Need help","resolved":false,"created_at":"2026-12-17T10:00:00Z","resolved_at":null}""",
        )
        val geofence = json.decodeFromString<GeofenceDto>(
            """{"id":9,"family_id":2,"child_user_id":3,"name":"Home","latitude":47.6,"longitude":-122.3,"radius_meters":200,"notify_on_entry":true,"notify_on_exit":true,"is_active":true,"created_at":"2026-12-17T10:00:00Z"}""",
        )

        assertEquals(7, sos.id)
        assertEquals(8.5f, sos.accuracy_meters)
        assertEquals(false, sos.resolved)
        assertEquals(200, geofence.radius_meters)
        assertTrue(geofence.notify_on_entry)
    }

    @Test
    fun validatesGeofenceBoundsAndSosSubmissionState() {
        assertTrue(isValidGeofence(GeofenceWrite("Home", 47.6, -122.3, 100)))
        assertTrue(isValidGeofence(GeofenceWrite("School", 47.6, -122.3, 1_000)))
        assertFalse(isValidGeofence(GeofenceWrite(" ", 47.6, -122.3, 200)))
        assertFalse(isValidGeofence(GeofenceWrite("Home", 90.1, -122.3, 200)))
        assertFalse(isValidGeofence(GeofenceWrite("Home", 47.6, -122.3, 99)))
        assertFalse(isValidGeofence(GeofenceWrite("Home", Double.NaN, -122.3, 200)))
        assertFalse(SosTriggerState.SENDING.canSubmit())
        assertTrue(SosTriggerState.READY.canSubmit())
        assertTrue(SosTriggerState.SENT.canSubmit())
    }
}
