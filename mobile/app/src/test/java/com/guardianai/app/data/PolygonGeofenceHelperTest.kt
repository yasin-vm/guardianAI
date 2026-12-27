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
}
