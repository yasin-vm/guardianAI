package com.guardianai.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeofenceLocationSelectionTest {
    @Test
    fun safeZoneDraftRequiresResolvedValidLocationAndRadius() {
        val location = GeofenceLocation("Hilite Mall", 11.25, 75.78)

        assertTrue(geofenceDraftError("Mall", location, "200") == null)
        assertEquals(
            "Choose a place, current location, or child's last known location first.",
            geofenceDraftError("Mall", null, "200"),
        )
        assertEquals(
            "Enter a radius from 100 to 1,000 metres.",
            geofenceDraftError("Mall", location, "99"),
        )
        assertEquals(
            "Choose a place, current location, or child's last known location first.",
            geofenceDraftError("Mall", GeofenceLocation("Invalid", 91.0, 75.78), "200"),
        )
    }

    @Test
    fun geocoderSelectionReturnsOnlyTheChosenResult() {
        val results = listOf(
            GeofenceLocation("Hilite Mall, Kozhikode", 11.25, 75.78),
            GeofenceLocation("Hilite Business Park, Kozhikode", 11.24, 75.77),
        )

        assertEquals(results[1], selectGeocoderResult(results, 1))
        assertNull(selectGeocoderResult(results, -1))
        assertNull(selectGeocoderResult(results, results.size))
    }
}
