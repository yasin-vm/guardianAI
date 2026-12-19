package com.guardianai.app.ui

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.guardianai.app.data.GeofenceDto
import com.guardianai.app.data.LocationHistoryEntryDto
import com.guardianai.app.data.LocationDeviceDto
import com.guardianai.app.ui.theme.GuardianCard
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.Polyline
import kotlin.math.cos
import kotlin.math.sin

private fun geofenceCirclePoints(center: GeoPoint, radiusMeters: Double): List<GeoPoint> {
    val earthRadiusMeters = 6_371_000.0
    val angularDistance = radiusMeters / earthRadiusMeters
    val lat1 = Math.toRadians(center.latitude)
    val lon1 = Math.toRadians(center.longitude)
    return (0 until 64).map { index ->
        val bearing = Math.toRadians(index * 360.0 / 64)
        val lat2 = kotlin.math.asin(
            sin(lat1) * cos(angularDistance) +
                cos(lat1) * sin(angularDistance) * cos(bearing),
        )
        val lon2 = lon1 + kotlin.math.atan2(
            sin(bearing) * sin(angularDistance) * cos(lat1),
            cos(angularDistance) - sin(lat1) * sin(lat2),
        )
        GeoPoint(
            Math.toDegrees(lat2),
            Math.toDegrees(lon2),
        )
    }
}

@Composable
fun GuardianMapCard(
    liveDevices: List<LocationDeviceDto>,
    geofences: List<GeofenceDto>,
    historyEntries: List<LocationHistoryEntryDto>,
    historyPaused: Boolean,
    onMapTap: ((latitude: Double, longitude: Double) -> Unit)? = null,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mapView = remember(context) {
        Configuration.getInstance().apply {
            userAgentValue = context.packageName
        }
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            controller.setZoom(15.0)
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onDetach()
        }
    }

    GuardianCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp),
                factory = { mapView },
                update = { view ->
                    view.overlays.clear()

                    liveDevices.firstNotNullOfOrNull { device ->
                        val lat = device.latest_lat
                        val lng = device.latest_lng
                        if (lat != null && lng != null) GeoPoint(lat, lng) else null
                    }?.let { point ->
                        view.controller.setCenter(point)
                        view.overlays.add(
                            Marker(view).apply {
                                position = point
                                title = "Latest child location"
                            },
                        )
                    }

                    geofences.forEach { zone ->
                        val restricted = zone.zone_type.uppercase() == "RESTRICTED"
                        val fillColor = if (restricted) 0x33FF0000 else 0x332E7D32
                        val strokeColor = if (restricted) 0xFFFF0000 else 0xFF2E7D32
                        view.overlays.add(
                            Polygon(view).apply {
                                points = geofenceCirclePoints(
                                    GeoPoint(zone.latitude, zone.longitude),
                                    zone.radius_meters.toDouble(),
                                )
                                fillPaint.color = fillColor.toInt()
                                outlinePaint.color = strokeColor.toInt()
                                outlinePaint.strokeWidth = 3f
                                title = "${zone.zone_type} zone: ${zone.name}"
                            },
                        )
                    }

                    if (historyEntries.isNotEmpty()) {
                        val ordered = historyEntries.sortedBy { it.recorded_at }
                        val route = Polyline(view).apply {
                            setPoints(
                                ordered.map { entry ->
                                    GeoPoint(entry.latitude, entry.longitude)
                                },
                            )
                            outlinePaint.strokeWidth = 5f
                        }
                        view.overlays.add(route)
                        historyEntries.filter { it.is_mock }.forEach { entry ->
                            view.overlays.add(
                                Marker(view).apply {
                                    position = GeoPoint(entry.latitude, entry.longitude)
                                    title = "Mock-GPS reported"
                                },
                            )
                        }
                    }
                    if (onMapTap != null) {
                        view.overlays.add(
                            object : org.osmdroid.views.overlay.Overlay() {
                                override fun onSingleTapConfirmed(
                                    e: android.view.MotionEvent,
                                    mapView: MapView,
                                ): Boolean {
                                    val geoPoint =
                                        mapView.projection.fromPixels(e.x.toInt(), e.y.toInt()) as GeoPoint
                                    onMapTap(geoPoint.latitude, geoPoint.longitude)
                                    return true
                                }
                            },
                        )
                    }
                    view.invalidate()
                },
            )
            if (historyPaused) {
                Text(
                    "24h history paused by child",
                    modifier = Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                "© OpenStreetMap contributors",
                modifier = Modifier.padding(top = 6.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
