package com.guardianai.app.data

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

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

    fun containsPoint(lat: Double, lng: Double, geofence: GeofenceDto): Boolean {
        if (
            !lat.isFinite() || lat !in -90.0..90.0 ||
            !lng.isFinite() || lng !in -180.0..180.0 ||
            !geofence.is_active
        ) {
            return false
        }

        val points = geofence.polygon_points
        if (isValidPolygon(points)) {
            return isPointInPolygon(lat, lng, points!!)
        }
        if (geofence.radius_meters <= 0) return false
        return haversineMeters(
            lat,
            lng,
            geofence.latitude,
            geofence.longitude,
        ) <= geofence.radius_meters
    }

    private fun isPointInPolygon(
        lat: Double,
        lng: Double,
        points: List<List<Double>>,
    ): Boolean {
        var inside = false
        var previous = points.last()
        for (current in points) {
            val currentLng = unwrapLongitude(current[1], lng)
            val previousLng = unwrapLongitude(previous[1], lng)
            if (isOnSegment(lng, lat, previousLng, previous[0], currentLng, current[0])) {
                return true
            }
            val crossesLatitude = (current[0] > lat) != (previous[0] > lat)
            if (crossesLatitude) {
                val intersectionLng = (previousLng - currentLng) *
                    (lat - current[0]) / (previous[0] - current[0]) + currentLng
                if (lng < intersectionLng) inside = !inside
            }
            previous = current
        }
        return inside
    }

    private fun isOnSegment(
        x: Double,
        y: Double,
        x1: Double,
        y1: Double,
        x2: Double,
        y2: Double,
    ): Boolean {
        val cross = (x - x1) * (y2 - y1) - (y - y1) * (x2 - x1)
        if (kotlin.math.abs(cross) > 1e-10) return false
        return x in minOf(x1, x2) - 1e-10..maxOf(x1, x2) + 1e-10 &&
            y in minOf(y1, y2) - 1e-10..maxOf(y1, y2) + 1e-10
    }

    private fun unwrapLongitude(vertexLng: Double, referenceLng: Double): Double =
        vertexLng + round((referenceLng - vertexLng) / 360.0) * 360.0

    private fun haversineMeters(
        lat1: Double,
        lng1: Double,
        lat2: Double,
        lng2: Double,
    ): Double {
        if (
            !lat2.isFinite() || lat2 !in -90.0..90.0 ||
            !lng2.isFinite() || lng2 !in -180.0..180.0
        ) {
            return Double.POSITIVE_INFINITY
        }
        val latDelta = Math.toRadians(lat2 - lat1)
        val lngDelta = Math.toRadians(lng2 - lng1)
        val originLat = Math.toRadians(lat1)
        val targetLat = Math.toRadians(lat2)
        val a = sin(latDelta / 2).pow(2) +
            cos(originLat) * cos(targetLat) * sin(lngDelta / 2).pow(2)
        val boundedA = a.coerceIn(0.0, 1.0)
        return 2 * EARTH_RADIUS_METERS * atan2(sqrt(boundedA), sqrt(1 - boundedA))
    }

    private const val EARTH_RADIUS_METERS = 6_371_000.0
}
