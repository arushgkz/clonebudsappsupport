package com.cmfbuds.companion

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cmfbuds.companion.audio.AmbientNoisePlayer
import com.cmfbuds.companion.audio.EqualizerController
import com.cmfbuds.companion.audio.EqualizerUiState
import com.cmfbuds.companion.audio.NoiseUiState
import com.cmfbuds.companion.bluetooth.HfpBatteryParser
import com.cmfbuds.companion.data.AppPreferences
import com.cmfbuds.companion.data.EarbudState
import com.cmfbuds.companion.data.EqPreset
import com.cmfbuds.companion.data.NoiseMode
import com.cmfbuds.companion.service.EarbudMonitorService
import com.cmfbuds.companion.ui.components.EarbudsIllustration
import com.cmfbuds.companion.ui.components.EqualizerFaderBank
import com.cmfbuds.companion.ui.theme.CMFBudsTheme
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        AppPreferences.loadEarbudState(this)
        EqualizerController.applySavedSettings(this)
        AmbientNoisePlayer.init(this)

        setContent {
            CMFBudsTheme {
                CompanionScreen()
            }
        }
    }
}

@Composable
private fun CompanionScreen() {
    val context = LocalContext.current
    val earbudState by AppPreferences.earbudState.collectAsState()
    val eqState by EqualizerController.uiState.collectAsState()
    val noiseState by AmbientNoisePlayer.uiState.collectAsState()

    var hasBluetoothPermission by remember {
        mutableStateOf(HfpBatteryParser.hasBluetoothConnectPermission(context))
    }
    var hasNotificationPermission by remember {
        mutableStateOf(HfpBatteryParser.hasNotificationPermission(context))
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasBluetoothPermission = HfpBatteryParser.hasBluetoothConnectPermission(context)
        hasNotificationPermission = HfpBatteryParser.hasNotificationPermission(context)
        if (hasBluetoothPermission) {
            EarbudMonitorService.startOrRefresh(context)
        }
    }

    fun requestMissingPermissions() {
        val needed = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !hasBluetoothPermission) {
                add(Manifest.permission.BLUETOOTH_CONNECT)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
        }
    }

    LaunchedEffect(hasBluetoothPermission) {
        if (hasBluetoothPermission) {
            EarbudMonitorService.startOrRefresh(context)
        } else {
            requestMissingPermissions()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            if (!hasBluetoothPermission || !hasNotificationPermission) {
                PermissionBanner(
                    hasBluetooth = hasBluetoothPermission,
                    hasNotifications = hasNotificationPermission,
                    onRequest = { requestMissingPermissions() }
                )
            }

            EarbudHeroCard(
                state = earbudState,
                canQueryBluetooth = hasBluetoothPermission,
                onRefresh = { EarbudMonitorService.startOrRefresh(context) }
            )

            EqualizerStudioCard(
                state = eqState,
                onToggleEnabled = { EqualizerController.setEnabled(context, it) },
                onSelectPreset = { EqualizerController.selectPreset(context, it) },
                onBandLevelChange = { index, mb -> EqualizerController.setBandLevel(context, index, mb) }
            )

            BackgroundSoundsCard(
                state = noiseState,
                onToggle = { AmbientNoisePlayer.setEnabled(context, it) },
                onSelectMode = { AmbientNoisePlayer.setMode(context, it) },
                onVolumeChange = { AmbientNoisePlayer.setVolume(context, it) }
            )

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun PermissionBanner(
    hasBluetooth: Boolean,
    hasNotifications: Boolean,
    onRequest: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Finish Setup",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            val missingText = when {
                !hasBluetooth && !hasNotifications ->
                    "Allow Nearby devices & Notifications to monitor earbud battery."
                !hasBluetooth ->
                    "Allow Nearby devices so the app can read earbud battery."
                else ->
                    "Allow Notifications to keep your battery level in the shade."
            }
            Text(
                text = missingText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
                onClick = onRequest,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Allow Access",
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun EarbudHeroCard(
    state: EarbudState,
    canQueryBluetooth: Boolean,
    onRefresh: () -> Unit
) {
    val statusColor by animateColorAsState(
        targetValue = if (state.isConnected) Color(0xFF30D158) else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = tween(350),
        label = "status_dot"
    )

    val batteryFraction by animateFloatAsState(
        targetValue = ((state.batteryPercent ?: 0).coerceIn(0, 100)) / 100f,
        animationSpec = tween(500),
        label = "battery_fill"
    )

    val batteryBarColor = when {
        state.batteryPercent == null -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
        state.batteryPercent <= 15 -> Color(0xFFFF453A)
        state.batteryPercent <= 25 -> Color(0xFFFF9F0A)
        else -> Color(0xFF30D158)
    }

    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top bar: device title + status pill + subtle sync icon
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = state.deviceName,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.4).sp
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(statusColor)
                        )
                        Text(
                            text = if (state.isConnected) "Connected" else "Not Connected",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable(enabled = canQueryBluetooth, onClick = onRefresh)
                ) {
                    RefreshIcon(
                        tint = if (canQueryBluetooth) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        },
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // 3D-shaded orange CMF earbuds showcase
            EarbudsIllustration(isConnected = state.isConnected)

            Spacer(modifier = Modifier.height(12.dp))

            // Apple-style clean battery readout + rounded gauge
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = state.batteryPercent?.let { "$it%" } ?: "--%",
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontFeatureSettings = "tnum",
                        fontSize = 42.sp
                    ),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Combined Battery",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val timeLabel = if (state.lastUpdatedMs > 0L) {
                        "Updated ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(state.lastUpdatedMs))}"
                    } else {
                        "Waiting for reading"
                    }
                    Text(
                        text = timeLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Smooth Apple-style rounded battery bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction = batteryFraction)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(5.dp))
                        .background(batteryBarColor)
                )
            }
        }
    }
}

@Composable
private fun EqualizerStudioCard(
    state: EqualizerUiState,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectPreset: (EqPreset) -> Unit,
    onBandLevelChange: (Int, Int) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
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
                        text = "Sound & EQ",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.3).sp
                    )
                    val subtitle = when {
                        !state.isSupported -> state.statusMessage
                        state.isEnabled -> "${state.selectedPreset.label} • Active"
                        else -> "Bypassed"
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Switch(
                    checked = state.isEnabled,
                    onCheckedChange = onToggleEnabled,
                    enabled = state.isSupported,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = MaterialTheme.colorScheme.primary
                    )
                )
            }

            // Sleek horizontal pill preset bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                EqPreset.entries.forEach { preset ->
                    val selected = state.selectedPreset == preset
                    val pillBg by animateColorAsState(
                        targetValue = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        animationSpec = tween(200),
                        label = "preset_bg"
                    )
                    val pillText by animateColorAsState(
                        targetValue = if (selected) {
                            Color.White
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        animationSpec = tween(200),
                        label = "preset_fg"
                    )

                    Surface(
                        shape = RoundedCornerShape(50),
                        color = pillBg,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable(enabled = state.isSupported) { onSelectPreset(preset) }
                    ) {
                        Text(
                            text = preset.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = pillText,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
                        )
                    }
                }
            }

            if (state.isSupported && state.bands.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.background.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    EqualizerFaderBank(
                        bands = state.bands,
                        minLevelMb = state.minLevelMb,
                        maxLevelMb = state.maxLevelMb,
                        enabled = state.isEnabled,
                        onBandLevelChange = onBandLevelChange,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 14.dp)
                    )
                }
            }

            Text(
                text = "Phone-side audio mix • Hardware EQ unchanged",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
        }
    }
}

@Composable
private fun BackgroundSoundsCard(
    state: NoiseUiState,
    onToggle: (Boolean) -> Unit,
    onSelectMode: (NoiseMode) -> Unit,
    onVolumeChange: (Float) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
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
                        text = "Background Sounds",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.3).sp
                    )
                    Text(
                        text = if (state.isPlaying) {
                            "${state.mode.label} Noise • Masking active"
                        } else {
                            "Acoustic noise masking • Off"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Switch(
                    checked = state.isPlaying,
                    onCheckedChange = onToggle,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = MaterialTheme.colorScheme.primary
                    )
                )
            }

            // Segmented pill selector for Brown / Pink / White
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                NoiseMode.entries.forEach { mode ->
                    val selected = state.mode == mode
                    val pillBg by animateColorAsState(
                        targetValue = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            Color.Transparent
                        },
                        animationSpec = tween(200),
                        label = "noise_mode_bg"
                    )
                    val pillText by animateColorAsState(
                        targetValue = if (selected) {
                            Color.White
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        animationSpec = tween(200),
                        label = "noise_mode_fg"
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(50))
                            .background(pillBg)
                            .clickable { onSelectMode(mode) }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = pillText
                        )
                    }
                }
            }

            Text(
                text = state.mode.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Masking Level",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "${(state.volume * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Slider(
                    value = state.volume,
                    onValueChange = onVolumeChange,
                    valueRange = 0.05f..1.0f,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                        inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                )
            }

            Text(
                text = "Plays alongside music • Auto-pauses on disconnect",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
        }
    }
}

@Composable
private fun RefreshIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val stroke = 2.dp.toPx()
        val pad = stroke / 2f + 1.dp.toPx()
        drawArc(
            color = tint,
            startAngle = -35f,
            sweepAngle = 285f,
            useCenter = false,
            topLeft = Offset(pad, pad),
            size = androidx.compose.ui.geometry.Size(size.width - pad * 2f, size.height - pad * 2f),
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
        // Arrow head at the top-right arc end
        val arrowTip = Offset(size.width - pad - 1.dp.toPx(), size.height * 0.34f)
        val arrowPath = Path().apply {
            moveTo(arrowTip.x - 4.5.dp.toPx(), arrowTip.y - 1.dp.toPx())
            lineTo(arrowTip.x + 0.5.dp.toPx(), arrowTip.y + 0.5.dp.toPx())
            lineTo(arrowTip.x + 0.5.dp.toPx(), arrowTip.y - 4.5.dp.toPx())
        }
        drawPath(
            path = arrowPath,
            color = tint,
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
    }
}
