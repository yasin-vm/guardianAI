package com.guardianai.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.location.Geocoder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.guardianai.app.data.GeofenceLocation
import com.guardianai.app.data.PolygonGeofenceHelper
import com.guardianai.app.ui.theme.GuardianPalette
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polygon

@Composable
fun ZoneLocationPickerDialog(
    initialLocation: GeofenceLocation?,
    childLastKnownLocation: GeofenceLocation?,
    zoneType: String,
    diameterMeters: Int,
    state: GuardianUiState,
    viewModel: GuardianViewModel,
    onDismiss: () -> Unit,
    onConfirm: (GeofenceLocation) -> Unit,
    onConfirmPolygon: ((GeofenceLocation, List<List<Double>>) -> Unit)? = null,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val accent = if (zoneType.equals("RESTRICTED", ignoreCase = true)) {
        GuardianPalette.Error
    } else {
        GuardianPalette.Teal
    }
    val startLocation = initialLocation ?: childLastKnownLocation ?: GeofenceLocation(
        "Selected spot",
        20.5937,
        78.9629,
    )
    var drawShapeMode by remember { mutableStateOf(false) }
    var polygonPoints by remember { mutableStateOf<List<List<Double>>>(emptyList()) }
    var parentGpsLocation by remember { mutableStateOf<GeofenceLocation?>(null) }
    var selectedLocation by remember(initialLocation, childLastKnownLocation) {
        mutableStateOf(startLocation)
    }
    var searchQuery by remember { mutableStateOf("") }
    var mapView by remember { mutableStateOf<MapView?>(null) }
    val currentDrawMode by rememberUpdatedState(drawShapeMode)
    val currentPolygonPoints by rememberUpdatedState(polygonPoints)
    val currentOnCenterChanged = rememberUpdatedState<(GeoPoint) -> Unit> { center ->
        selectedLocation = selectedLocation.copy(
            latitude = center.latitude,
            longitude = center.longitude,
        )
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { permissions ->
        if (permissions.values.any { it }) {
            viewModel.captureParentLocation { location ->
                parentGpsLocation = location
                selectedLocation = location
                mapView?.let { map ->
                    map.controller.setZoom(16.0)
                    map.controller.animateTo(GeoPoint(location.latitude, location.longitude))
                }
            }
        } else {
            viewModel.setGeofenceLocationError(
                "Location permission is needed to use your current location.",
            )
        }
    }

    val search = {
        viewModel.searchGeofencePlaces(searchQuery) { results ->
            results.firstOrNull()?.let { result ->
                selectedLocation = result
                mapView?.let { map ->
                    map.controller.setZoom(16.0)
                    map.controller.animateTo(GeoPoint(result.latitude, result.longitude))
                }
            }
        }
    }

    val recenterOnMyLocation = {
        val fineGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        if (fineGranted || coarseGranted) {
            viewModel.captureParentLocation { location ->
                parentGpsLocation = location
                selectedLocation = location
                mapView?.let { map ->
                    map.controller.setZoom(16.0)
                    map.controller.animateTo(GeoPoint(location.latitude, location.longitude))
                }
            }
        } else {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                ),
            )
        }
    }

    LaunchedEffect(Unit) {
        val fineGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        if (fineGranted || coarseGranted) {
            viewModel.captureParentLocation { location ->
                parentGpsLocation = location
            }
        }
    }

    LaunchedEffect(selectedLocation.latitude, selectedLocation.longitude) {
        delay(500)
        val address = withContext(Dispatchers.IO) {
            if (!Geocoder.isPresent()) {
                null
            } else {
                try {
                    Geocoder(context, Locale.getDefault())
                        .getFromLocation(
                            selectedLocation.latitude,
                            selectedLocation.longitude,
                            1,
                        )
                        .orEmpty()
                        .firstOrNull()
                        ?.getAddressLine(0)
                } catch (_: IOException) {
                    null
                } catch (_: IllegalArgumentException) {
                    null
                }
            }
        }
        if (!address.isNullOrBlank()) {
            selectedLocation = selectedLocation.copy(label = address)
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val view = mapView
        if (view == null) {
            onDispose {}
        } else {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> view.onResume()
                    Lifecycle.Event.ON_PAUSE -> view.onPause()
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                view.onDetach()
                mapView = null
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp)
                        .zIndex(1f),
                    shape = RoundedCornerShape(18.dp),
                    tonalElevation = 6.dp,
                    shadowElevation = 6.dp,
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            IconButton(onClick = onDismiss) {
                                Icon(Icons.Default.Close, contentDescription = "Close map picker")
                            }
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                modifier = Modifier.weight(1f),
                                label = { Text("Search place or address") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { search() }),
                            )
                            IconButton(
                                onClick = search,
                                enabled = !state.geofenceSearchLoading,
                            ) {
                                if (state.geofenceSearchLoading) {
                                    CircularProgressIndicator(modifier = Modifier.size(22.dp))
                                } else {
                                    Icon(Icons.Default.Search, contentDescription = "Search places")
                                }
                            }
                        }
                        if (onConfirmPolygon != null) {
                            Column(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    FilterChip(
                                        selected = !drawShapeMode,
                                        onClick = { drawShapeMode = false },
                                        label = { Text("Circle") },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = accent.copy(alpha = 0.16f),
                                            selectedLabelColor = accent,
                                        ),
                                    )
                                    FilterChip(
                                        selected = drawShapeMode,
                                        onClick = { drawShapeMode = true },
                                        label = { Text("Draw Shape") },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = accent.copy(alpha = 0.16f),
                                            selectedLabelColor = accent,
                                        ),
                                    )
                                }
                                if (drawShapeMode && polygonPoints.isNotEmpty()) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        OutlinedButton(
                                            onClick = { polygonPoints = polygonPoints.dropLast(1) },
                                        ) { Text("Undo") }
                                        OutlinedButton(
                                            onClick = { polygonPoints = emptyList() },
                                        ) { Text("Clear") }
                                        if (PolygonGeofenceHelper.isValidPolygon(polygonPoints) &&
                                            onConfirmPolygon != null
                                        ) {
                                            Button(
                                                onClick = {
                                                    val center = PolygonGeofenceHelper.centroid(polygonPoints)
                                                    if (center != null) {
                                                        onConfirmPolygon(
                                                            GeofenceLocation(
                                                                "Custom shape (${polygonPoints.size} pts)",
                                                                center.first,
                                                                center.second,
                                                            ),
                                                            polygonPoints,
                                                        )
                                                    }
                                                },
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = androidx.compose.ui.graphics.Color(0xFF059669),
                                                    contentColor = androidx.compose.ui.graphics.Color.White,
                                                ),
                                            ) { Text("Done") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .heightIn(min = 280.dp)
                        .clipToBounds()
                        .zIndex(0f),
                ) {
                    androidx.compose.ui.viewinterop.AndroidView(
                        modifier = Modifier
                            .fillMaxSize()
                            .clipToBounds()
                            .zIndex(0f),
                        factory = { mapContext ->
                            Configuration.getInstance().apply {
                                userAgentValue = mapContext.packageName
                            }
                            MapView(mapContext).apply {
                                setTileSource(TileSourceFactory.MAPNIK)
                                setMultiTouchControls(true)
                                controller.setZoom(16.0)
                                controller.setCenter(
                                    GeoPoint(startLocation.latitude, startLocation.longitude),
                                )
                                setMapListener(
                                    object : MapListener {
                                        private fun reportCenter() {
                                            val center = mapCenter
                                            currentOnCenterChanged.value(
                                                GeoPoint(center.latitude, center.longitude),
                                            )
                                        }

                                        override fun onScroll(event: ScrollEvent?): Boolean {
                                            reportCenter()
                                            return true
                                        }

                                        override fun onZoom(event: ZoomEvent?): Boolean {
                                            reportCenter()
                                            return true
                                        }
                                    },
                                )
                                mapView = this
                            }
                        },
                        update = { map ->
                            map.overlays.clear()
                            val isRestricted = zoneType.equals("RESTRICTED", true)
                            val fillColor = (if (isRestricted) 0x26DC2626 else 0x55059669).toInt()
                            val strokeColor = (if (isRestricted) 0xFFDC2626 else 0xFF059669).toInt()
                            childLastKnownLocation?.let { childLoc ->
                                map.overlays.add(
                                    Marker(map).apply {
                                        position = GeoPoint(childLoc.latitude, childLoc.longitude)
                                        title = "Child"
                                    },
                                )
                            }
                            parentGpsLocation?.let { parentLoc ->
                                map.overlays.add(
                                    Polygon(map).apply {
                                        points = geofenceCirclePoints(
                                            GeoPoint(parentLoc.latitude, parentLoc.longitude),
                                            18.0,
                                        )
                                        fillPaint.color = 0xCC4F46E5.toInt()
                                        outlinePaint.color = 0xFFFFFFFF.toInt()
                                        outlinePaint.strokeWidth = 3f
                                        title = "You"
                                    },
                                )
                            }
                            if (drawShapeMode) {
                                val geoPts = polygonPoints.map { GeoPoint(it[0], it[1]) }
                                if (geoPts.size >= 3) {
                                    map.overlays.add(
                                        Polygon(map).apply {
                                            points = geoPts
                                            fillPaint.color = fillColor
                                            outlinePaint.color = strokeColor
                                            outlinePaint.strokeWidth = 8f
                                        },
                                    )
                                }
                                geoPts.forEachIndexed { idx, pt ->
                                    map.overlays.add(
                                        Marker(map).apply {
                                            position = pt
                                            title = "Point ${idx + 1}"
                                        },
                                    )
                                }
                                map.overlays.add(
                                    object : Overlay() {
                                        override fun onSingleTapConfirmed(
                                            e: android.view.MotionEvent,
                                            mapView: MapView,
                                        ): Boolean {
                                            if (currentDrawMode &&
                                                currentPolygonPoints.size < PolygonGeofenceHelper.MAX_POINTS
                                            ) {
                                                val p = mapView.projection.fromPixels(
                                                    e.x.toInt(),
                                                    e.y.toInt(),
                                                ) as GeoPoint
                                                polygonPoints = currentPolygonPoints + listOf(
                                                    listOf(p.latitude, p.longitude),
                                                )
                                                return true
                                            }
                                            return false
                                        }
                                    },
                                )
                            } else {
                                val radius = diameterMeters / 2.0
                                map.overlays.add(
                                    Polygon(map).apply {
                                        points = geofenceCirclePoints(
                                            GeoPoint(
                                                selectedLocation.latitude,
                                                selectedLocation.longitude,
                                            ),
                                            radius,
                                        )
                                        fillPaint.color = fillColor
                                        outlinePaint.color = strokeColor
                                        outlinePaint.strokeWidth = 8f
                                    },
                                )
                            }
                            map.invalidate()
                        },
                    )

                    if (!drawShapeMode) {
                        Surface(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .offset(y = (-20).dp),
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 4.dp,
                            shadowElevation = 4.dp,
                        ) {
                            Icon(
                                imageVector = Icons.Default.LocationOn,
                                contentDescription = "Selected map location",
                                tint = accent,
                                modifier = Modifier
                                    .padding(5.dp)
                                    .size(38.dp),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        childLastKnownLocation?.let { childLocation ->
                            OutlinedButton(
                                onClick = {
                                    mapView?.let { map ->
                                        map.controller.setZoom(16.0)
                                        map.controller.animateTo(
                                            GeoPoint(
                                                childLocation.latitude,
                                                childLocation.longitude,
                                            ),
                                        )
                                    }
                                },
                            ) {
                                Icon(Icons.Default.LocationOn, contentDescription = null)
                                Text("Child")
                            }
                        }
                        OutlinedButton(onClick = recenterOnMyLocation) {
                            Icon(Icons.Default.MyLocation, contentDescription = null)
                            Text("My Location")
                        }
                    }

                    state.geofenceLocationError?.let { error ->
                        Surface(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(12.dp),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                        ) {
                            Text(
                                error,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .zIndex(1f),
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    tonalElevation = 4.dp,
                    shadowElevation = 8.dp,
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (drawShapeMode) {
                            val canSave = PolygonGeofenceHelper.isValidPolygon(polygonPoints)
                            Text(
                                text = if (canSave) {
                                    "Custom shape ready (${polygonPoints.size} points)"
                                } else {
                                    "Tap the map to add at least 3 points (${polygonPoints.size}/3)"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                "© OpenStreetMap contributors",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Button(
                                onClick = {
                                    val center = PolygonGeofenceHelper.centroid(polygonPoints)
                                    if (center != null && onConfirmPolygon != null) {
                                        onConfirmPolygon(
                                            GeofenceLocation(
                                                "Custom shape (${polygonPoints.size} pts)",
                                                center.first,
                                                center.second,
                                            ),
                                            polygonPoints,
                                        )
                                    }
                                },
                                enabled = canSave,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Confirm Shape", fontWeight = FontWeight.Bold)
                            }
                        } else {
                            Text(
                                selectedLocation.label,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                String.format(
                                    Locale.US,
                                    "%.6f, %.6f",
                                    selectedLocation.latitude,
                                    selectedLocation.longitude,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                "Diameter $diameterMeters m · Radius ${diameterMeters / 2} m",
                                style = MaterialTheme.typography.bodyMedium,
                                color = accent,
                            )
                            Text(
                                "© OpenStreetMap contributors",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Button(
                                onClick = { onConfirm(selectedLocation) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Confirm Location", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}
