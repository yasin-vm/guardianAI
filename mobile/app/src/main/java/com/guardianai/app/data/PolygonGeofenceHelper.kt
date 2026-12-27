package com.guardianai.app.data

/**
 * Helper utilities for custom polygon geofence zones on Android.
 * Keeps existing circular geofence logic unchanged.
 */
object PolygonGeofenceHelper {
    const val MIN_POINTS = 3
    const val MAX_POINTS = 30

    fun isValidPolygon(points: List<List<Double>>?): Boolean {
        if (points == null || points.size < MIN_POINTS || points.size > MAX_POINTS) {
            return false
        }
        return points.all { pair ->
            pair.size == 2 &&
                pair[0].isFinite() && pair[0] in -90.0..90.0 &&
                pair[1].isFinite() && pair[1] in -180.0..180.0
        }
    }

    fun centroid(points: List<List<Double>>): Pair<Double, Double>? {
        if (points.isEmpty()) return null
        val valid = points.filter {
            it.size == 2 && it[0].isFinite() && it[1].isFinite()
        }
        if (valid.isEmpty()) return null
        val avgLat = valid.sumOf { it[0] } / valid.size
        val avgLon = valid.sumOf { it[1] } / valid.size
        return avgLat to avgLon
    }

    fun shapeSummary(radiusMeters: Int, polygonPoints: List<List<Double>>?): String =
        if (isValidPolygon(polygonPoints)) {
            "Custom shape (${polygonPoints!!.size} points)"
        } else {
            "$radiusMeters m radius"
        }
}
