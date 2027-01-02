package com.guardianai.app.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.location.Location
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.guardianai.app.data.GeofenceDto
import com.guardianai.app.data.LocationDeviceDto
import com.guardianai.app.data.LocationHistoryEntryDto
import com.guardianai.app.data.ParentLocationDto
import com.guardianai.app.data.PolygonGeofenceHelper
import com.guardianai.app.data.formatLocalTimestamp
import com.guardianai.app.ui.theme.GuardianCard
import com.guardianai.app.ui.theme.GuardianPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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

private fun zoneTargetPoint(zone: GeofenceDto): GeoPoint {
    val pts = zone.polygon_points
    if (pts != null && pts.size >= 3) {
        val center = PolygonGeofenceHelper.centroid(pts)
        if (center != null) {
            return GeoPoint(center.first, center.second)
        }
    }
    return GeoPoint(zone.latitude, zone.longitude)
}

private fun childInitialBadge(context: android.content.Context, initial: Char): BitmapDrawable {
    val density = context.resources.displayMetrics.density
    val size = (42f * density).toInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    val center = size / 2f
    val radius = size * 0.46f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF0F766E.toInt()
    }
    canvas.drawCircle(center, center, radius, paint)
    paint.apply {
        color = android.graphics.Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
    }
    canvas.drawCircle(center, center, radius, paint)
    paint.apply {
        color = android.graphics.Color.WHITE
        style = Paint.Style.FILL
        textAlign = Paint.Align.CENTER
        textSize = 20f * density
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }
    canvas.drawText(
        initial.toString(),
        center,
        center - (paint.ascent() + paint.descent()) / 2f,
        paint,
    )
    return BitmapDrawable(context.resources, bitmap).apply {
        setBounds(0, 0, size, size)
    }
}

private fun parentLocationBadge(context: android.content.Context): BitmapDrawable {
    val density = context.resources.displayMetrics.density
    val size = (42f * density).toInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    val center = size / 2f
    val radius = size * 0.46f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF3949AB.toInt()
    }
    canvas.drawCircle(center, center, radius, paint)
    paint.apply {
        color = android.graphics.Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
    }
    canvas.drawCircle(center, center, radius, paint)
    paint.apply {
        color = android.graphics.Color.WHITE
        style = Paint.Style.FILL
        textAlign = Paint.Align.CENTER
        textSize = 20f * density
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }
    canvas.drawText(
        "P",
        center,
        center - (paint.ascent() + paint.descent()) / 2f,
        paint,
    )
    return BitmapDrawable(context.resources, bitmap).apply {
        setBounds(0, 0, size, size)
    }
}

@SuppressLint("ClickableViewAccessibility")
@Composable
fun GuardianMapCard(
    liveDevices: List<LocationDeviceDto>,
    geofences: List<GeofenceDto>,
    historyEntries: List<LocationHistoryEntryDto>,
    historyPaused: Boolean,
    childName: String = "Child",
    emptyMessage: String? = null,
    parentLocation: ParentLocationDto? = null,
    showParentSharingStatus: Boolean = false,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val childInitial = childName.trim().firstOrNull()?.uppercaseChar() ?: 'C'
    val childMarkerIcon = remember(context, childInitial) {
        childInitialBadge(context, childInitial)
    }
    val parentMarkerIcon = remember(context) { parentLocationBadge(context) }
    var initializedCenter by remember { mutableStateOf(false) }
    var activeZoneIndex by remember(geofences.size) { mutableIntStateOf(0) }
    val locationDevice = liveDevices.firstOrNull { device ->
        val lat = device.latest_lat
        val lng = device.latest_lng
        lat != null && lng != null && lat.isFinite() && lng.isFinite() &&
            lat in -90.0..90.0 && lng in -180.0..180.0
    }
    val livePoint = locationDevice?.let {
        GeoPoint(it.latest_lat!!, it.latest_lng!!)
    }
    var resolvedPlaceName by remember { mutableStateOf<String?>(null) }
    var lastGeocodedPoint by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    LaunchedEffect(locationDevice?.latest_lat, locationDevice?.latest_lng) {
        val latitude = locationDevice?.latest_lat
        val longitude = locationDevice?.latest_lng
        if (latitude == null || longitude == null) {
            resolvedPlaceName = null
            lastGeocodedPoint = null
        } else {
            val previous = lastGeocodedPoint
            if (previous != null) {
                val distance = FloatArray(1)
                Location.distanceBetween(
                    previous.first,
                    previous.second,
                    latitude,
                    longitude,
                    distance,
                )
                if (distance[0] < 200f) return@LaunchedEffect
            }
            resolvedPlaceName = withContext(Dispatchers.IO) {
                resolveShortPlaceName(context.applicationContext, latitude, longitude)
            }
            lastGeocodedPoint = latitude to longitude
        }
    }
    val currentZone = livePoint?.let { point ->
        geofences.firstOrNull {
            PolygonGeofenceHelper.containsPoint(point.latitude, point.longitude, it)
        }
    }
    val locationLabel = when {
        livePoint == null -> "Location unavailable"
        !resolvedPlaceName.isNullOrBlank() -> resolvedPlaceName!!
        currentZone != null -> "In ${currentZone.name}"
        else -> "Outside zones"
    }

    val mapView = remember(context) {
        Configuration.getInstance().apply {
            userAgentValue = context.packageName
        }
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            clipChildren = true
            clipToPadding = true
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
    val mapContainer = remember(mapView) {
        FrameLayout(context).apply {
            clipChildren = true
            clipToPadding = true
            addView(
                mapView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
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
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
                    .zIndex(1f),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                border = BorderStroke(
                    1.dp,
                    GuardianPalette.Teal.copy(alpha = 0.18f),
                ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.LocationOn,
                        contentDescription = null,
                        tint = GuardianPalette.Teal,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            locationLabel,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        locationDevice?.last_seen_at?.let { lastSeen ->
                            Text(
                                "Last seen ${formatLocalTimestamp(lastSeen)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (showParentSharingStatus) {
                            Text(
                                parentLocation?.let {
                                    "Parent · updated ${formatLocalTimestamp(it.updated_at)}"
                                } ?: "Parent location isn't available yet",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(320.dp)
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                    .clipToBounds(),
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { mapContainer },
                    update = { container ->
                        container.clipChildren = true
                        container.clipToPadding = true
                        val view = container.getChildAt(0) as MapView
                        view.clipChildren = true
                        view.clipToPadding = true
                        view.overlays.clear()

                        livePoint?.let { point ->
                            view.overlays.add(
                                Marker(view).apply {
                                    position = point
                                    title = childName.ifBlank { "Child" }
                                    snippet = "Live child location"
                                    setIcon(childMarkerIcon)
                                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                                },
                            )
                        }
                        parentLocation
                            ?.takeIf {
                                it.lat.isFinite() && it.lat in -90.0..90.0 &&
                                    it.lng.isFinite() && it.lng in -180.0..180.0
                            }
                            ?.let { parent ->
                                view.overlays.add(
                                    Marker(view).apply {
                                        position = GeoPoint(parent.lat, parent.lng)
                                        title = "Parent: ${parent.display_name}"
                                        snippet = "Updated ${formatLocalTimestamp(parent.updated_at)}"
                                        setIcon(parentMarkerIcon)
                                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                                    },
                                )
                            }

                        if (!initializedCenter) {
                            val initialPoint = livePoint
                                ?: geofences.firstOrNull()?.let(::zoneTargetPoint)
                                ?: parentLocation?.let {
                                    GeoPoint(it.lat, it.lng)
                                }
                            if (initialPoint != null) {
                                view.controller.setCenter(initialPoint)
                                initializedCenter = true
                            }
                        }

                        geofences.forEach { zone ->
                            val restricted = zone.zone_type.uppercase() == "RESTRICTED"
                            val fillColor = if (restricted) 0x33DC2626 else 0x55059669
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
                                    outlinePaint.strokeWidth = 6f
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
                                outlinePaint.color = android.graphics.Color.parseColor("#0F766E")
                                outlinePaint.strokeWidth = 4.5f
                                outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
                                outlinePaint.strokeJoin = android.graphics.Paint.Join.ROUND
                                outlinePaint.isAntiAlias = true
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
            }
            if (livePoint == null && !emptyMessage.isNullOrBlank()) {
                Text(
                    emptyMessage,
                    modifier = Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (geofences.isNotEmpty()) {
                val safeIndex = activeZoneIndex.coerceIn(0, geofences.lastIndex)
                val currentZone = geofences[safeIndex]
                val isRestricted = currentZone.zone_type.equals("RESTRICTED", ignoreCase = true)
                val zoneColor = if (isRestricted) GuardianPalette.Error else Color(0xFF059669)
                val zoneTypeLabel = if (isRestricted) "Restricted" else "Safe"

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    IconButton(
                        onClick = {
                            val nextIndex = if (safeIndex == 0) geofences.lastIndex else safeIndex - 1
                            activeZoneIndex = nextIndex
                            val target = zoneTargetPoint(geofences[nextIndex])
                            mapView.controller.setZoom(16.0)
                            mapView.controller.animateTo(target)
                        },
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            contentDescription = "Previous zone",
                        )
                    }
                    Text(
                        text = "${currentZone.name} · $zoneTypeLabel",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = zoneColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(
                        onClick = {
                            val nextIndex = (safeIndex + 1) % geofences.size
                            activeZoneIndex = nextIndex
                            val target = zoneTargetPoint(geofences[nextIndex])
                            mapView.controller.setZoom(16.0)
                            mapView.controller.animateTo(target)
                        },
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "Next zone",
                        )
                    }
                    if (livePoint != null) {
                        TextButton(
                            onClick = {
                                mapView.controller.setZoom(16.0)
                                mapView.controller.animateTo(livePoint)
                            },
                        ) {
                            Text("Child")
                        }
                    }
                }
            }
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
