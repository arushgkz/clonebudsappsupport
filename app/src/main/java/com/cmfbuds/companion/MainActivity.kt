package com.cmfbuds.companion

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.cmfbuds.companion.data.BatteryLifetimeSnapshot
import com.cmfbuds.companion.data.EarbudState
import com.cmfbuds.companion.data.EqPreset
import com.cmfbuds.companion.data.NoiseMode
import com.cmfbuds.companion.lifetime.BatteryLifetimeEstimator
import com.cmfbuds.companion.lifetime.ChargeReminderScheduler
import com.cmfbuds.companion.office.OfficeGeofenceManager
import com.cmfbuds.companion.service.EarbudMonitorService
import com.cmfbuds.companion.ui.components.AppTab
import com.cmfbuds.companion.ui.components.EarbudsIllustration
import com.cmfbuds.companion.ui.components.EqualizerFaderBank
import com.cmfbuds.companion.ui.components.FloatingTabBar
import com.cmfbuds.companion.ui.components.OfficeGateCard
import com.cmfbuds.companion.ui.components.bouncyClickable
import com.cmfbuds.companion.ui.theme.CMFBudsTheme
import java.text.DateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        AppPreferences.loadEarbudState(this)
        AppPreferences.loadOfficeGateState(this)
        EqualizerController.applySavedSettings(this)
        AmbientNoisePlayer.init(this)
        BatteryLifetimeEstimator.refreshSnapshotAndReminder(this)
        OfficeGeofenceManager.syncGeofence(this)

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
    val lifetimeState by AppPreferences.lifetimeSnapshot.collectAsState()
    val gateState by AppPreferences.officeGateState.collectAsState()
    val eqState by EqualizerController.uiState.collectAsState()
    val noiseState by AmbientNoisePlayer.uiState.collectAsState()

    var selectedTab by rememberSaveable { mutableStateOf(AppTab.BUDS) }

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
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                FloatingTabBar(
                    selectedTab = selectedTab,
                    onSelectTab = { selectedTab = it }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 18.dp, vertical = 10.dp)
        ) {
            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = {
                    val forward = targetState.ordinal >= initialState.ordinal
                    val enterOffset = if (forward) 1 else -1
                    (slideInHorizontally(
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    ) { fullWidth -> (fullWidth * 0.18f * enterOffset).roundToInt() } +
                        fadeIn(animationSpec = tween(220)))
                        .togetherWith(
                            slideOutHorizontally(animationSpec = tween(180)) { fullWidth ->
                                -(fullWidth * 0.12f * enterOffset).roundToInt()
                            } + fadeOut(animationSpec = tween(160))
                        )
                },
                label = "tab_transition"
            ) { tab ->
                when (tab) {
                    AppTab.BUDS -> {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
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

                            BatteryLifetimeCard(
                                snapshot = lifetimeState,
                                onSelectDailyPace = { useAuto, manualHours ->
                                    BatteryLifetimeEstimator.setDailyPacePreference(context, useAuto, manualHours)
                                },
                                onToggleReminder = { enabled ->
                                    BatteryLifetimeEstimator.setReminderEnabled(context, enabled)
                                },
                                onTestPing = {
                                    ChargeReminderScheduler.sendTestPing(context)
                                }
                            )
                        }
                    }

                    AppTab.SOUND -> {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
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
                        }
                    }

                    AppTab.GATE -> {
                        OfficeGateCard(
                            state = gateState,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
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
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val missingText = when {
                !hasBluetooth && !hasNotifications -> "Allow Bluetooth & Notifications"
                !hasBluetooth -> "Allow Nearby devices"
                else -> "Allow Notifications"
            }
            Text(
                text = missingText,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = onRequest,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary
                )
            ) {
                Text("Allow", fontWeight = FontWeight.SemiBold)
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
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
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
                        .size(38.dp)
                        .clip(CircleShape)
                        .bouncyClickable(enabled = canQueryBluetooth, onClick = onRefresh)
                ) {
                    RefreshIcon(
                        tint = if (canQueryBluetooth) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        },
                        modifier = Modifier.padding(9.dp)
                    )
                }
            }

            EarbudsIllustration(
                isConnected = state.isConnected,
                modifier = Modifier.height(148.dp)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = state.batteryPercent?.let { "$it%" } ?: "--%",
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontFeatureSettings = "tnum",
                        fontSize = 38.sp
                    ),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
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

            Spacer(modifier = Modifier.height(10.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(9.dp)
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
private fun BatteryLifetimeCard(
    snapshot: BatteryLifetimeSnapshot,
    onSelectDailyPace: (Boolean, Float?) -> Unit,
    onToggleReminder: (Boolean) -> Unit,
    onTestPing: () -> Unit
) {
    val todayEpoch = remember { LocalDate.now().toEpochDay() }

    val remainingLabel = snapshot.estimatedRemainingHours?.let {
        String.format(Locale.US, "~%.1fh", it)
    } ?: "--"
    val cycleLabel = String.format(Locale.US, "%.1fh", snapshot.cycleActiveHours)
    val runsOutLabel = when (val day = snapshot.predictedDepletionEpochDay) {
        null -> "--"
        todayEpoch -> "Today"
        todayEpoch + 1L -> "Tomorrow"
        else -> LocalDate.ofEpochDay(day).format(DateTimeFormatter.ofPattern("MMM d"))
    }
    val runsOutUrgent = snapshot.predictedDepletionEpochDay == todayEpoch

    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Battery Lifetime",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                val drainLabel = String.format(Locale.US, "%.1f%%/hr", snapshot.drainRatePercentPerHour)
                Text(
                    text = if (snapshot.calibrationSamples == 0) "$drainLabel • Learning" else "$drainLabel • ${snapshot.calibrationSamples} drops",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.background.copy(alpha = 0.6f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    LifetimeStatTile(value = remainingLabel, label = "Left", highlight = false, modifier = Modifier.weight(1f))
                    LifetimeStatTile(value = cycleLabel, label = "Used Cycle", highlight = false, modifier = Modifier.weight(1f))
                    LifetimeStatTile(value = runsOutLabel, label = "Runs Out", highlight = runsOutUrgent, modifier = Modifier.weight(1f))
                }
            }

            val paceOptions: List<Pair<String, Float?>> = listOf(
                "Auto" to null,
                "1h" to 1f,
                "2h" to 2f,
                "3h" to 3f,
                "4h" to 4f,
                "6h" to 6f
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                paceOptions.forEach { (label, hours) ->
                    val selected = if (hours == null) {
                        snapshot.useAutoDailyPace
                    } else {
                        !snapshot.useAutoDailyPace &&
                            kotlin.math.abs(snapshot.selectedDailyHoursSetting - hours) < 0.1f
                    }
                    val pillBg by animateColorAsState(
                        targetValue = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        animationSpec = tween(200),
                        label = "pace_bg"
                    )
                    val pillText by animateColorAsState(
                        targetValue = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                        animationSpec = tween(200),
                        label = "pace_fg"
                    )

                    Surface(
                        shape = RoundedCornerShape(50),
                        color = pillBg,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .bouncyClickable { onSelectDailyPace(hours == null, hours) }
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = pillText,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "8:00 AM Charge Ping",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    val alarmText = when {
                        !snapshot.reminderEnabled -> "Reminder off"
                        snapshot.scheduledAlarmTimeMs > 0L -> {
                            val alarmDate = Instant.ofEpochMilli(snapshot.scheduledAlarmTimeMs)
                                .atZone(ZoneId.systemDefault())
                                .toLocalDate()
                            val dayText = when (alarmDate.toEpochDay()) {
                                todayEpoch -> "Today"
                                todayEpoch + 1L -> "Tomorrow"
                                else -> alarmDate.format(DateTimeFormatter.ofPattern("EEE, MMM d"))
                            }
                            "Next: $dayText at 8:00 AM"
                        }
                        else -> "Waiting for battery reading"
                    }
                    Text(
                        text = alarmText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .bouncyClickable(onClick = onTestPing)
                    ) {
                        Text(
                            text = "Test",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }

                    Switch(
                        checked = snapshot.reminderEnabled,
                        onCheckedChange = onToggleReminder,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = MaterialTheme.colorScheme.primary
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun LifetimeStatTile(
    value: String,
    label: String,
    highlight: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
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
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Sound & EQ",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.3).sp
                    )
                    val subtitle = when {
                        !state.isSupported -> state.statusMessage
                        state.isEnabled -> "${state.selectedPreset.label} • Phone-side mix"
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

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                EqPreset.entries.forEach { preset ->
                    val selected = state.selectedPreset == preset
                    val pillBg by animateColorAsState(
                        targetValue = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        animationSpec = tween(200),
                        label = "preset_bg"
                    )
                    val pillText by animateColorAsState(
                        targetValue = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                        animationSpec = tween(200),
                        label = "preset_fg"
                    )

                    Surface(
                        shape = RoundedCornerShape(50),
                        color = pillBg,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .bouncyClickable(enabled = state.isSupported) { onSelectPreset(preset) }
                    ) {
                        Text(
                            text = preset.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = pillText,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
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
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                    )
                }
            }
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
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Background Sounds",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.3).sp
                    )
                    Text(
                        text = if (state.isPlaying) "${state.mode.label} Noise • Active" else state.mode.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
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
                        targetValue = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                        animationSpec = tween(200),
                        label = "noise_mode_bg"
                    )
                    val pillText by animateColorAsState(
                        targetValue = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                        animationSpec = tween(200),
                        label = "noise_mode_fg"
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(50))
                            .background(pillBg)
                            .bouncyClickable { onSelectMode(mode) }
                            .padding(vertical = 8.dp),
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

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Level",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium
                )
                Slider(
                    value = state.volume,
                    onValueChange = onVolumeChange,
                    valueRange = 0.05f..1.0f,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                        inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                    ),
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${(state.volume * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
            }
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
