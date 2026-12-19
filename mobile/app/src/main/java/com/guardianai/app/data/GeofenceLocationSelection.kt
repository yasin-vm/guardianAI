package com.guardianai.app.data

data class GeofenceLocation(
    val label: String,
    val latitude: Double,
    val longitude: Double,
)

fun selectGeocoderResult(
    results: List<GeofenceLocation>,
    selectedIndex: Int,
): GeofenceLocation? = results.getOrNull(selectedIndex)

fun geofenceDraftError(
    name: String,
    location: GeofenceLocation?,
    radiusText: String,
): String? {
    if (location == null || !location.latitude.isFinite() || location.latitude !in -90.0..90.0 ||
        !location.longitude.isFinite() || location.longitude !in -180.0..180.0
    ) {
        return "Choose a place, current location, or child's last known location first."
    }
    if (name.isBlank()) return "Enter a name for this safe zone."
    val radius = radiusText.toIntOrNull()
    if (radius == null || radius !in 100..1_000) {
        return "Enter a radius from 100 to 1,000 metres."
    }
    return null
}
