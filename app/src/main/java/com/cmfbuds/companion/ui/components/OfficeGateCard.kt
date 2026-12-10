package com.cmfbuds.companion.ui.components

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.cmfbuds.companion.data.AppPreferences
import com.cmfbuds.companion.data.GateTriggerMode
import com.cmfbuds.companion.data.OfficeGateState
import com.cmfbuds.companion.office.OfficeGeofenceManager
import com.cmfbuds.companion.office.OfficeVolumeController
import com.cmfbuds.companion.service.EarbudMonitorService
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Compact, non-scrolling Apple-style Gate tab card with an interactive OpenStreetMap picker,
 * GPS/Manual coordinate options, Office Wi-Fi fallback, and spring-animated controls.
 */
@Composable
fun OfficeGateCard(
    state: OfficeGateState,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasFineLocation by remember {
        mutableStateOf(OfficeGeofenceManager.hasFineLocationPermission(context))
    }
    var hasBackgroundLocation by remember {
        mutableStateOf(OfficeGeofenceManager.hasBackgroundLocationPermission(context))
    }
    var ignoringBatteryOpt by remember {
        mutableStateOf(OfficeGeofenceManager.isIgnoringBatteryOptimizations(context))
    }
    var volumeSnapshot by remember {
        mutableStateOf(OfficeVolumeController.getVolumeSnapshot(context))
    }

    var showMapPicker by remember { mutableStateOf(false) }
    var showBackgroundExplainDialog by remember { mutableStateOf(false) }
    var showManualCoords by remember { mutableStateOf(false) }
    var latInput by remember(state.latitude) {
        mutableStateOf(state.latitude?.let { String.format(Locale.US, "%.6f", it) } ?: "")
    }
    var lngInput by remember(state.longitude) {
        mutableStateOf(state.longitude?.let { String.format(Locale.US, "%.6f", it) } ?: "")
    }
    var ssidInput by remember(state.officeWifiSsid) {
        mutableStateOf(state.officeWifiSsid)
    }
    var gpsBusy by remember { mutableStateOf(false) }
    var feedbackError by remember { mutableStateOf<String?>(null) }

    fun refreshSystemChecks() {
        hasFineLocation = OfficeGeofenceManager.hasFineLocationPermission(context)
        hasBackgroundLocation = OfficeGeofenceManager.hasBackgroundLocationPermission(context)
        ignoringBatteryOpt = OfficeGeofenceManager.isIgnoringBatteryOptimizations(context)
        volumeSnapshot = OfficeVolumeController.getVolumeSnapshot(context)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshSystemChecks()
                OfficeGeofenceManager.syncGeofence(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val fineLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshSystemChecks()
        if (hasFineLocation && !hasBackgroundLocation && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            showBackgroundExplainDialog = true
        } else {
            OfficeGeofenceManager.syncGeofence(context)
        }
    }

    val backgroundLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        refreshSystemChecks()
        OfficeGeofenceManager.syncGeofence(context)
    }

    fun requestBackgroundLocationFlow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            } catch (_: Throwable) {
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null)
                )
                context.startActivity(intent)
            }
        } else if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
            backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
    }

    fun openBatteryOptimizationPrompt() {
        try {
            val intent = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:${context.packageName}")
            )
            context.startActivity(intent)
        } catch (_: Throwable) {
            try {
                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Throwable) {
            }
        }
    }

    if (showMapPicker) {
        GateMapPickerDialog(
            initialLat = state.latitude,
            initialLng = state.longitude,
            initialRadiusMeters = state.radiusMeters,
            hasFineLocation = hasFineLocation,
            onDismiss = { showMapPicker = false },
            onConfirm = { lat, lng, radius ->
                AppPreferences.updateOfficeGateState(context) { prev ->
                    prev.copy(latitude = lat, longitude = lng, radiusMeters = radius)
                }
                OfficeGeofenceManager.syncGeofence(context)
                showMapPicker = false
            }
        )
    }

    if (showBackgroundExplainDialog) {
        AlertDialog(
            onDismissRequest = { showBackgroundExplainDialog = false },
            title = { Text("Allow Background Location") },
            text = {
                Text(
                    "To lower volume automatically at the office gate even when the app is closed, " +
                        "select \"Allow all the time\" on the Location permission screen."
                )
            },
            confirmButton = {
                Button(onClick = {
                    showBackgroundExplainDialog = false
                    requestBackgroundLocationFlow()
                }) {
                    Text("Open Settings")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBackgroundExplainDialog = false }) {
                    Text("Not Now")
                }
            }
        )
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Master card: header + permissions + trigger pills
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Office Gate",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.3).sp
                        )
                        Text(
                            text = state.statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }

                    Switch(
                        checked = state.enabled,
                        onCheckedChange = { enabled ->
                            AppPreferences.updateOfficeGateState(context) { prev ->
                                prev.copy(
                                    enabled = enabled,
                                    statusText = if (enabled) prev.statusText else "Office gate automation off"
                                )
                            }
                            OfficeGeofenceManager.syncGeofence(context)
                            EarbudMonitorService.startOrRefresh(context)
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = MaterialTheme.colorScheme.primary
                        )
                    )
                }

                // Compact permission / battery pills when action is needed
                if (!hasFineLocation || (!hasBackgroundLocation && state.triggerMode != GateTriggerMode.WIFI) || !ignoringBatteryOpt) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!hasFineLocation) {
                            GateCompactActionPill(
                                label = "Allow Location",
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    fineLocationLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION
                                        )
                                    )
                                }
                            )
                        } else if (!hasBackgroundLocation && state.triggerMode != GateTriggerMode.WIFI) {
                            GateCompactActionPill(
                                label = "Background Location",
                                modifier = Modifier.weight(1f),
                                onClick = { showBackgroundExplainDialog = true }
                            )
                        }

                        if (!ignoringBatteryOpt) {
                            GateCompactActionPill(
                                label = "Exclude Battery Saver",
                                modifier = Modifier.weight(1f),
                                onClick = { openBatteryOptimizationPrompt() }
                            )
                        }
                    }
                }

                // Trigger method segmented pill
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    GateTriggerMode.entries.forEach { mode ->
                        val selected = state.triggerMode == mode
                        val pillBg by animateColorAsState(
                            targetValue = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                            animationSpec = tween(200),
                            label = "gate_mode_bg"
                        )
                        val pillText by animateColorAsState(
                            targetValue = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                            animationSpec = tween(200),
                            label = "gate_mode_fg"
                        )

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(50))
                                .background(pillBg)
                                .bouncyClickable {
                                    AppPreferences.updateOfficeGateState(context) { prev ->
                                        prev.copy(triggerMode = mode)
                                    }
                                    OfficeGeofenceManager.syncGeofence(context)
                                }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = pillText
                            )
                        }
                    }
                }
            }
        }

        // Location / Map Picker card (when Geofence or Both is selected)
        if (state.triggerMode != GateTriggerMode.WIFI) {
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Gate Pin & Radius",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            val coordText = if (state.latitude != null && state.longitude != null) {
                                String.format(Locale.US, "%.5f, %.5f • %d m", state.latitude, state.longitude, state.radiusMeters.roundToInt())
                            } else {
                                "No pin set yet"
                            }
                            Text(
                                text = coordText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .bouncyClickable { showManualCoords = !showManualCoords }
                        ) {
                            Text(
                                text = if (showManualCoords) "Done" else "Coords",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }

                    // Primary interactive Map Picker + Current GPS button row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .weight(1.3f)
                                .clip(RoundedCornerShape(14.dp))
                                .bouncyClickable { showMapPicker = true }
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 11.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Choose on Map",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .bouncyClickable(enabled = !gpsBusy) {
                                    if (!hasFineLocation) {
                                        fineLocationLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.ACCESS_FINE_LOCATION,
                                                Manifest.permission.ACCESS_COARSE_LOCATION
                                            )
                                        )
                                        return@bouncyClickable
                                    }
                                    gpsBusy = true
                                    feedbackError = null
                                    OfficeGeofenceManager.captureCurrentLocation(context) { lat, lng, err ->
                                        gpsBusy = false
                                        if (lat != null && lng != null) {
                                            AppPreferences.updateOfficeGateState(context) { prev ->
                                                prev.copy(latitude = lat, longitude = lng)
                                            }
                                            OfficeGeofenceManager.syncGeofence(context)
                                        } else {
                                            feedbackError = err
                                        }
                                    }
                                }
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 11.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (gpsBusy) "Locating..." else "Use Current",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }

                    AnimatedVisibility(visible = showManualCoords) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = latInput,
                                    onValueChange = { latInput = it },
                                    label = { Text("Latitude") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = lngInput,
                                    onValueChange = { lngInput = it },
                                    label = { Text("Longitude") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    val parsedLat = latInput.trim().toDoubleOrNull()
                                    val parsedLng = lngInput.trim().toDoubleOrNull()
                                    if (parsedLat == null || parsedLng == null ||
                                        parsedLat !in -90.0..90.0 || parsedLng !in -180.0..180.0
                                    ) {
                                        feedbackError = "Invalid coordinates"
                                    } else {
                                        feedbackError = null
                                        AppPreferences.updateOfficeGateState(context) { prev ->
                                            prev.copy(latitude = parsedLat, longitude = parsedLng)
                                        }
                                        OfficeGeofenceManager.syncGeofence(context)
                                        showManualCoords = false
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Save Coordinates")
                            }
                        }
                    }

                    feedbackError?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    // Radius slider (100-300 m)
                    Column {
                        Slider(
                            value = state.radiusMeters,
                            onValueChange = { value ->
                                AppPreferences.updateOfficeGateState(context) { prev ->
                                    prev.copy(radiusMeters = value.roundToInt().toFloat())
                                }
                            },
                            onValueChangeFinished = { OfficeGeofenceManager.syncGeofence(context) },
                            valueRange = 100f..300f,
                            steps = 19,
                            colors = SliderDefaults.colors(
                                thumbColor = Color.White,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        )
                        Text(
                            text = "Radius ${state.radiusMeters.roundToInt()} m • <100 m is unreliable due to Wi-Fi/cell accuracy",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Office Wi-Fi fallback card (when Wi-Fi or Both is selected)
        if (state.triggerMode != GateTriggerMode.GEOFENCE) {
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Office Wi-Fi SSID",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .bouncyClickable {
                                    val detected = OfficeGeofenceManager.readCurrentWifiSsid(context)
                                    if (detected != null) {
                                        ssidInput = detected
                                        AppPreferences.updateOfficeGateState(context) { prev ->
                                            prev.copy(officeWifiSsid = detected)
                                        }
                                        feedbackError = null
                                        EarbudMonitorService.startOrRefresh(context)
                                    } else {
                                        feedbackError = "Connect to Wi-Fi with Location enabled"
                                    }
                                }
                        ) {
                            Text(
                                text = "Use Current Wi-Fi",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = ssidInput,
                            onValueChange = { ssidInput = it },
                            placeholder = { Text("e.g. Office-5G") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .bouncyClickable {
                                    AppPreferences.updateOfficeGateState(context) { prev ->
                                        prev.copy(officeWifiSsid = ssidInput.trim())
                                    }
                                    OfficeGeofenceManager.syncGeofence(context)
                                    EarbudMonitorService.startOrRefresh(context)
                                }
                        ) {
                            Text(
                                text = "Save",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                            )
                        }
                    }
                }
            }
        }

        // Volume target + Restore toggle + Test now card
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Restore Volume on Exit",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "10% target: step ${volumeSnapshot.tenPercentStep}/${volumeSnapshot.maxStep} • Now: ${volumeSnapshot.currentStep}/${volumeSnapshot.maxStep}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = state.restoreOnExit,
                        onCheckedChange = { restore ->
                            AppPreferences.updateOfficeGateState(context) { prev ->
                                prev.copy(restoreOnExit = restore)
                            }
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = MaterialTheme.colorScheme.primary
                        )
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .bouncyClickable {
                                OfficeVolumeController.onEnterOfficeGate(
                                    context = context,
                                    source = "Test",
                                    forceTest = true
                                )
                                refreshSystemChecks()
                            }
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 11.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Test now (Set 10%)",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                        }
                    }

                    if (state.isInsideGate && state.savedVolumeBeforeGate >= 0) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .bouncyClickable {
                                    OfficeVolumeController.onExitOfficeGate(
                                        context = context,
                                        source = "Test",
                                        forceRestore = true
                                    )
                                    refreshSystemChecks()
                                }
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Restore (${state.savedVolumeBeforeGate})",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GateCompactActionPill(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .bouncyClickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1
            )
        }
    }
}
