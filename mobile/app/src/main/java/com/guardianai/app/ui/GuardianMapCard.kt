package com.guardianai.app.ui

import android.annotation.SuppressLint
import android.view.MotionEvent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.guardianai.app.data.GeofenceDto
import com.guardianai.app.data.LocationDeviceDto
import com.guardianai.app.data.LocationHistoryEntryDto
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

internal fun geofenceCirclePoints(center: GeoPoint, radiusMeters: Double): List<GeoPoint> {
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

@SuppressLint("ClickableViewAccessibility")
@Composable
fun GuardianMapCard(
    liveDevices: List<LocationDeviceDto>,
    geofences: List<GeofenceDto>,
    historyEntries: List<LocationHistoryEntryDto>,
    historyPaused: Boolean,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var initializedCenter by remember { mutableStateOf(false) }

    val mapView = remember(context) {
        Configuration.getInstance().apply {
            userAgentValue = context.packageName
        }
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            controller.setZoom(15.0)
            setOnTouchListener { view, motionEvent ->
                when (motionEvent.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE ->
                        view.parent?.requestDisallowInterceptTouchEvent(true)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                        view.parent?.requestDisallowInterceptTouchEvent(false)
                }
                false
            }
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
                    .height(240.dp),
                factory = { mapView },
                update = { view ->
                    view.overlays.clear()

                    val livePoint = liveDevices.firstNotNullOfOrNull { device ->
                        val lat = device.latest_lat
                        val lng = device.latest_lng
                        if (lat != null && lng != null) GeoPoint(lat, lng) else null
                    }
                    livePoint?.let { point ->
                        view.overlays.add(
                            Marker(view).apply {
                                position = point
                                title = "Latest child location"
                            },
                        )
                    }

                    if (!initializedCenter) {
                        val initialPoint = livePoint
                            ?: geofences.firstOrNull()?.let { GeoPoint(it.latitude, it.longitude) }
                        if (initialPoint != null) {
                            view.controller.setCenter(initialPoint)
                            initializedCenter = true
                        }
                    }

                    geofences.forEach { zone ->
                        val restricted = zone.zone_type.uppercase() == "RESTRICTED"
                        val fillColor = if (restricted) 0x33DC2626 else 0x33059669
                        val strokeColor = if (restricted) 0xFFDC2626 else 0xFF059669
                        val polyPts = zone.polygon_points
                            ?.takeIf { it.size >= 3 }
                            ?.mapNotNull { pair ->
                                if (pair.size == 2 && pair[0].isFinite() && pair[1].isFinite()) {
                                    GeoPoint(pair[0], pair[1])
                                } else {
                                    null
                                }
                            }
                        val shapePoints = if (polyPts != null && polyPts.size >= 3) {
                            polyPts
                        } else {
                            geofenceCirclePoints(
                                GeoPoint(zone.latitude, zone.longitude),
                                zone.radius_meters.toDouble(),
                            )
                        }
                        view.overlays.add(
                            Polygon(view).apply {
                                points = shapePoints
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
