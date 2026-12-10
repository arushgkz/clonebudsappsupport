package com.cmfbuds.companion.ui.components

import android.location.Geocoder
import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cmfbuds.companion.office.OfficeGeofenceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Polygon
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/**
 * Full-screen Apple-style OpenStreetMap picker for placing the office gate geofence.
 * Pan and zoom the map under the centered orange pin while previewing the live radius circle.
 */
@Composable
fun GateMapPickerDialog(
    initialLat: Double?,
    initialLng: Double?,
    initialRadiusMeters: Float,
    hasFineLocation: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (lat: Double, lng: Double, radiusMeters: Float) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current

    // Default to a neutral city center if no saved or GPS location exists yet
    var centerLat by remember { mutableStateOf(initialLat ?: 28.6139) }
    var centerLng by remember { mutableStateOf(initialLng ?: 77.2090) }
    var radiusMeters by remember { mutableFloatStateOf(initialRadiusMeters.coerceIn(100f, 300f)) }

    var searchQuery by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isDragging by remember { mutableStateOf(false) }

    // Configure osmdroid tile cache inside app cacheDir so no storage permission is needed.
    remember {
        Configuration.getInstance().apply {
            userAgentValue = context.packageName
            osmdroidBasePath = File(context.cacheDir, "osmdroid")
            osmdroidTileCache = File(osmdroidBasePath, "tiles")
        }
        true
    }

    val mapViewRef = remember { mutableStateOf<MapView?>(null) }
    val circleOverlay = remember { mutableStateOf<Polygon?>(null) }

    fun updateCircle(map: MapView, lat: Double, lng: Double, radius: Float) {
        val poly = circleOverlay.value ?: Polygon(map).apply {
            fillPaint.color = 0x33FF5C1A
            outlinePaint.color = 0xFFFF5C1A.toInt()
            outlinePaint.strokeWidth = 4f
            map.overlays.add(this)
            circleOverlay.value = this
        }
        poly.points = Polygon.pointsAsCircle(GeoPoint(lat, lng), radius.toDouble())
        map.invalidate()
    }

    // If user hasn't picked a location yet and GPS is allowed, auto-center on current GPS once.
    LaunchedEffect(Unit) {
        if (initialLat == null && initialLng == null && hasFineLocation) {
            OfficeGeofenceManager.captureCurrentLocation(context) { lat, lng, _ ->
                if (lat != null && lng != null) {
                    centerLat = lat
                    centerLng = lng
                    mapViewRef.value?.let { map ->
                        map.controller.animateTo(GeoPoint(lat, lng), 16.8, 500L)
                        updateCircle(map, lat, lng, radiusMeters)
                    }
                }
            }
        }
    }

    // Keep the orange circle resized smoothly whenever the radius slider moves.
    LaunchedEffect(radiusMeters) {
        mapViewRef.value?.let { map ->
            updateCircle(map, centerLat, centerLng, radiusMeters)
        }
    }

    fun runAddressSearch() {
        val query = searchQuery.trim()
        if (query.isEmpty()) return
        focusManager.clearFocus()
        statusMessage = "Searching..."

        scope.launch {
            val point = geocodeAddress(context, query)
            if (point != null) {
                centerLat = point.latitude
                centerLng = point.longitude
                statusMessage = null
                mapViewRef.value?.let { map ->
                    map.controller.animateTo(point, 16.8, 600L)
                    updateCircle(map, point.latitude, point.longitude, radiusMeters)
                }
            } else {
                statusMessage = "Place not found — try a nearby street or area name"
            }
        }
    }

    val pinLift by animateFloatAsState(
        targetValue = if (isDragging) -8f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "pin_lift"
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            // Interactive OpenStreetMap view
            AndroidView(
                factory = { ctx ->
                    MapView(ctx).apply {
                        setTileSource(TileSourceFactory.MAPNIK)
                        setMultiTouchControls(true)
                        zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                        controller.setZoom(16.8)
                        controller.setCenter(GeoPoint(centerLat, centerLng))

                        addMapListener(object : MapListener {
                            override fun onScroll(event: ScrollEvent?): Boolean {
                                val c = mapCenter
                                centerLat = c.latitude
                                centerLng = c.longitude
                                isDragging = false
                                updateCircle(this@apply, c.latitude, c.longitude, radiusMeters)
                                return true
                            }

                            override fun onZoom(event: ZoomEvent?): Boolean {
                                val c = mapCenter
                                updateCircle(this@apply, c.latitude, c.longitude, radiusMeters)
                                return true
                            }
                        })

                        updateCircle(this, centerLat, centerLng, radiusMeters)
                        mapViewRef.value = this
                    }
                },
                modifier = Modifier.fillMaxSize()
            )

            DisposableEffect(Unit) {
                mapViewRef.value?.onResume()
                onDispose {
                    mapViewRef.value?.onPause()
                    mapViewRef.value?.onDetach()
                    mapViewRef.value = null
                }
            }

            // Fixed center crosshair pin (Apple Maps / Uber style)
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .offset(y = (-18 + pinLift).dp)
                        .size(44.dp),
                    contentAlignment = Alignment.Center
                ) {
                    MapCenterPin()
                }
            }

            // Top floating search bar + Close button
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    shadowElevation = 8.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .bouncyClickable { onDismiss() }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("✕", fontWeight = FontWeight.Bold)
                            }
                        }

                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search office or street") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { runAddressSearch() }),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Color.Transparent,
                                unfocusedBorderColor = Color.Transparent
                            ),
                            modifier = Modifier.weight(1f)
                        )

                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .bouncyClickable { runAddressSearch() }
                        ) {
                            Text(
                                text = "Go",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                    }
                }

                statusMessage?.let { msg ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                        shadowElevation = 4.dp
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            // Bottom floating Apple-style sheet: My Location, Radius slider, Confirm
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.End
            ) {
                // Floating "My Location" pill
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .bouncyClickable(enabled = hasFineLocation) {
                            statusMessage = "Finding your GPS position..."
                            OfficeGeofenceManager.captureCurrentLocation(context) { lat, lng, err ->
                                if (lat != null && lng != null) {
                                    centerLat = lat
                                    centerLng = lng
                                    statusMessage = null
                                    mapViewRef.value?.let { map ->
                                        map.controller.animateTo(GeoPoint(lat, lng), 17.0, 500L)
                                        updateCircle(map, lat, lng, radiusMeters)
                                    }
                                } else {
                                    statusMessage = err ?: "Turn on GPS and try again"
                                }
                            }
                        }
                ) {
                    Text(
                        text = if (hasFineLocation) "◎ My Location" else "Location Off",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = if (hasFineLocation) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }

                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    shadowElevation = 10.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "Drag map to place gate",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = String.format(Locale.US, "%.5f, %.5f", centerLat, centerLng),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Text(
                                text = "${radiusMeters.roundToInt()} m",
                                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Slider(
                            value = radiusMeters,
                            onValueChange = { radiusMeters = it.roundToInt().toFloat() },
                            valueRange = 100f..300f,
                            steps = 19,
                            colors = SliderDefaults.colors(
                                thumbColor = Color.White,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        )

                        Button(
                            onClick = { onConfirm(centerLat, centerLng, radiusMeters) },
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Text(
                                text = "Set Gate Here",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MapCenterPin() {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        // Ground shadow dot
        drawCircle(
            color = Color.Black.copy(alpha = 0.25f),
            radius = 5.dp.toPx(),
            center = Offset(w * 0.5f, h * 0.92f)
        )
        // Teardrop Apple-style CMF orange pin
        val pinPath = Path().apply {
            moveTo(w * 0.50f, h * 0.90f)
            cubicTo(w * 0.14f, h * 0.56f, w * 0.14f, h * 0.24f, w * 0.28f, h * 0.12f)
            cubicTo(w * 0.40f, h * 0.02f, w * 0.60f, h * 0.02f, w * 0.72f, h * 0.12f)
            cubicTo(w * 0.86f, h * 0.24f, w * 0.86f, h * 0.56f, w * 0.50f, h * 0.90f)
            close()
        }
        drawPath(path = pinPath, color = Color(0xFFFF5C1A))
        drawPath(path = pinPath, color = Color.White, style = Stroke(width = 2.dp.toPx()))
        drawCircle(color = Color.White, radius = w * 0.12f, center = Offset(w * 0.50f, h * 0.34f))
    }
}

@Suppress("DEPRECATION")
private suspend fun geocodeAddress(
    context: android.content.Context,
    query: String
): GeoPoint? = withContext(Dispatchers.IO) {
    if (!Geocoder.isPresent()) return@withContext null
    val geocoder = Geocoder(context, Locale.getDefault())

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        suspendCancellableCoroutine { cont ->
            try {
                geocoder.getFromLocationName(query, 1) { list ->
                    val first = list.firstOrNull()
                    cont.resume(first?.let { GeoPoint(it.latitude, it.longitude) })
                }
            } catch (_: Throwable) {
                cont.resume(null)
            }
        }
    } else {
        try {
            val first = geocoder.getFromLocationName(query, 1)?.firstOrNull()
            first?.let { GeoPoint(it.latitude, it.longitude) }
        } catch (_: Throwable) {
            null
        }
    }
}
