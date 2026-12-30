package com.guardianai.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PolygonGeofenceHelperTest {
    @Test
    fun validatesMinimumAndMaximumPoints() {
        assertFalse(PolygonGeofenceHelper.isValidPolygon(null))
        assertFalse(
            PolygonGeofenceHelper.isValidPolygon(
                listOf(listOf(11.25, 75.78), listOf(11.26, 75.79)),
            ),
        )
        assertTrue(
            PolygonGeofenceHelper.isValidPolygon(
                listOf(
                    listOf(11.25, 75.78),
                    listOf(11.26, 75.79),
                    listOf(11.27, 75.78),
                ),
            ),
        )
        val tooMany = List(31) { idx -> listOf(11.0 + idx * 0.001, 75.0) }
        assertFalse(PolygonGeofenceHelper.isValidPolygon(tooMany))
    }

    @Test
    fun computesCentroidAndShapeSummary() {
        val pts = listOf(
            listOf(10.0, 76.0),
            listOf(10.0, 76.2),
            listOf(10.2, 76.2),
            listOf(10.2, 76.0),
        )
        val center = PolygonGeofenceHelper.centroid(pts)
        assertNotNull(center)
        assertEquals(10.1, center!!.first, 0.0001)
        assertEquals(76.1, center.second, 0.0001)
        assertNull(PolygonGeofenceHelper.centroid(emptyList()))

        assertEquals("Custom shape (4 points)", PolygonGeofenceHelper.shapeSummary(200, pts))
        assertEquals("250 m radius", PolygonGeofenceHelper.shapeSummary(250, null))
    }

    @Test
    fun containsPointsWithinCircleAndPolygonZones() {
        val circle = geofence(latitude = 11.25, longitude = 75.78, radiusMeters = 500)
        assertTrue(PolygonGeofenceHelper.containsPoint(11.25, 75.78, circle))
        assertFalse(PolygonGeofenceHelper.containsPoint(11.30, 75.78, circle))

        val polygon = geofence(
            polygonPoints = listOf(
                listOf(11.0, 75.0),
                listOf(11.0, 76.0),
                listOf(12.0, 76.0),
                listOf(12.0, 75.0),
            ),
        )
        assertTrue(PolygonGeofenceHelper.containsPoint(11.5, 75.5, polygon))
        assertFalse(PolygonGeofenceHelper.containsPoint(12.5, 75.5, polygon))
    }

    @Test
    fun ignoresInactiveZonesAndIncludesPolygonBoundary() {
        val inactive = geofence(isActive = false)
        assertFalse(PolygonGeofenceHelper.containsPoint(11.25, 75.78, inactive))

        val polygon = geofence(
            polygonPoints = listOf(
                listOf(11.0, 75.0),
                listOf(11.0, 76.0),
                listOf(12.0, 76.0),
                listOf(12.0, 75.0),
            ),
        )
        assertTrue(PolygonGeofenceHelper.containsPoint(11.5, 75.0, polygon))
    }

    private fun geofence(
        latitude: Double = 11.25,
        longitude: Double = 75.78,
        radiusMeters: Int = 250,
        isActive: Boolean = true,
        polygonPoints: List<List<Double>>? = null,
    ) = GeofenceDto(
        id = 1,
        family_id = 1,
        child_user_id = 1,
        name = "Home",
        latitude = latitude,
        longitude = longitude,
        radius_meters = radiusMeters,
        notify_on_entry = true,
        notify_on_exit = true,
        is_active = isActive,
        polygon_points = polygonPoints,
        created_at = "2024-01-01T00:00:00Z",
    )
}
