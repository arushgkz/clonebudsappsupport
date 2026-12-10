package com.cmfbuds.companion.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.glance.appwidget.updateAll
import com.cmfbuds.companion.MainActivity
import com.cmfbuds.companion.R
import com.cmfbuds.companion.audio.AmbientNoisePlayer
import com.cmfbuds.companion.audio.EqualizerController
import com.cmfbuds.companion.bluetooth.HfpBatteryParser
import com.cmfbuds.companion.data.AppPreferences
import com.cmfbuds.companion.data.EarbudState
import com.cmfbuds.companion.data.GateTriggerMode
import com.cmfbuds.companion.lifetime.BatteryLifetimeEstimator
import com.cmfbuds.companion.office.OfficeGeofenceManager
import com.cmfbuds.companion.office.OfficeVolumeController
import com.cmfbuds.companion.widget.BatteryWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground service that listens for HFP +IPHONEACCEV vendor events (and fallbacks),
 * keeps the ongoing battery notification updated, refreshes the Glance widget,
 * and re-applies the saved EQ preset whenever the earbuds connect.
 */
class EarbudMonitorService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var bluetoothAdapter: BluetoothAdapter? = null
    private var headsetProxy: BluetoothHeadset? = null
    private var a2dpProxy: BluetoothA2dp? = null
    private var receiverRegistered = false
    private var lastUsageTickMs: Long = 0L
    private var usageTickerJob: Job? = null
    private var wifiCallback: ConnectivityManager.NetworkCallback? = null
    private var enteredViaWifi = false

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            when (profile) {
                BluetoothProfile.HEADSET -> headsetProxy = proxy as? BluetoothHeadset
                BluetoothProfile.A2DP -> a2dpProxy = proxy as? BluetoothA2dp
            }
            refreshConnectedDevices()
        }

        override fun onServiceDisconnected(profile: Int) {
            when (profile) {
                BluetoothProfile.HEADSET -> headsetProxy = null
                BluetoothProfile.A2DP -> a2dpProxy = null
            }
        }
    }

    private val bluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!HfpBatteryParser.hasBluetoothConnectPermission(context)) return

            when (intent.action) {
                // Primary battery source: Apple HFP +IPHONEACCEV (company ID 76)
                BluetoothHeadset.ACTION_VENDOR_SPECIFIC_HEADSET_EVENT -> {
                    val cmd = intent.getStringExtra(BluetoothHeadset.EXTRA_VENDOR_SPECIFIC_HEADSET_EVENT_CMD)
                    if (!cmd.equals("+IPHONEACCEV", ignoreCase = true)) return

                    @Suppress("DEPRECATION")
                    val args = intent.extras?.get(
                        BluetoothHeadset.EXTRA_VENDOR_SPECIFIC_HEADSET_EVENT_ARGS
                    ) as? Array<*>
                    val percent = HfpBatteryParser.parseIphoneAccevBattery(args) ?: return
                    val device = getDeviceExtra(intent)

                    saveStateAndNotify { prev ->
                        prev.copy(
                            deviceName = safeDeviceName(device) ?: prev.deviceName,
                            deviceAddress = device?.address ?: prev.deviceAddress,
                            isConnected = true,
                            batteryPercent = percent,
                            batterySource = "HFP +IPHONEACCEV",
                            lastUpdatedMs = System.currentTimeMillis()
                        )
                    }
                    flushActiveUsage(stillConnected = true)
                    BatteryLifetimeEstimator.onBatteryReading(applicationContext, percent)
                }

                // Fallback #1: Android's ACTION_BATTERY_LEVEL_CHANGED broadcast
                HfpBatteryParser.ACTION_BATTERY_LEVEL_CHANGED -> {
                    val device = getDeviceExtra(intent) ?: return
                    val extraLevel = intent.getIntExtra(HfpBatteryParser.EXTRA_BATTERY_LEVEL, -1)
                    val level = if (extraLevel in 0..100) {
                        extraLevel
                    } else {
                        HfpBatteryParser.readBatteryLevelReflection(device)
                    }

                    if (level != null) {
                        saveStateAndNotify { prev ->
                            prev.copy(
                                deviceName = safeDeviceName(device) ?: prev.deviceName,
                                deviceAddress = device.address ?: prev.deviceAddress,
                                batteryPercent = level,
                                batterySource = "Fallback (ACTION_BATTERY_LEVEL_CHANGED)",
                                lastUpdatedMs = System.currentTimeMillis()
                            )
                        }
                        flushActiveUsage(stillConnected = AppPreferences.earbudState.value.isConnected)
                        BatteryLifetimeEstimator.onBatteryReading(applicationContext, level)
                    }
                }

                // Connection state changes for HFP / A2DP: detect connect, re-apply EQ, read fallback
                BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED,
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(
                        BluetoothProfile.EXTRA_STATE,
                        BluetoothProfile.STATE_DISCONNECTED
                    )
                    val device = getDeviceExtra(intent)

                    if (state == BluetoothProfile.STATE_CONNECTED && device != null) {
                        EqualizerController.applySavedSettings(applicationContext)
                        val fallbackLevel = HfpBatteryParser.readBatteryLevelReflection(device)
                        saveStateAndNotify { prev ->
                            prev.copy(
                                deviceName = safeDeviceName(device) ?: prev.deviceName,
                                deviceAddress = device.address ?: prev.deviceAddress,
                                isConnected = true,
                                batteryPercent = fallbackLevel ?: prev.batteryPercent,
                                batterySource = if (fallbackLevel != null && prev.batteryPercent != fallbackLevel) {
                                    "Fallback (getBatteryLevel)"
                                } else {
                                    prev.batterySource
                                },
                                lastUpdatedMs = if (fallbackLevel != null) {
                                    System.currentTimeMillis()
                                } else {
                                    prev.lastUpdatedMs
                                }
                            )
                        }
                        flushActiveUsage(stillConnected = true)
                        if (fallbackLevel != null) {
                            BatteryLifetimeEstimator.onBatteryReading(applicationContext, fallbackLevel)
                        }
                    } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                        refreshConnectedDevices()
                    }
                }

                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val adapterState = intent.getIntExtra(
                        BluetoothAdapter.EXTRA_STATE,
                        BluetoothAdapter.ERROR
                    )
                    if (adapterState == BluetoothAdapter.STATE_OFF) {
                        flushActiveUsage(stillConnected = false)
                        saveStateAndNotify { prev -> prev.copy(isConnected = false) }
                    } else if (adapterState == BluetoothAdapter.STATE_ON) {
                        refreshConnectedDevices()
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        AppPreferences.loadEarbudState(this)

        val btManager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        bluetoothAdapter = btManager?.adapter
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!HfpBatteryParser.hasBluetoothConnectPermission(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        val state = AppPreferences.loadEarbudState(this)
        startAsForeground(state)
        BatteryLifetimeEstimator.refreshSnapshotAndReminder(this)

        registerReceiversIfNeeded()
        registerWifiCallbackIfNeeded()
        bindBluetoothProxiesIfNeeded()
        refreshConnectedDevices()
        evaluateCurrentWifiTrigger(OfficeGeofenceManager.readCurrentWifiSsid(this))

        if (intent?.action == ACTION_REFRESH) {
            EqualizerController.applySavedSettings(this)
        }

        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        flushActiveUsage(stillConnected = false)
        AmbientNoisePlayer.stop()
        if (receiverRegistered) {
            try {
                unregisterReceiver(bluetoothReceiver)
            } catch (_: IllegalArgumentException) {
            }
            receiverRegistered = false
        }
        wifiCallback?.let { cb ->
            try {
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                cm?.unregisterNetworkCallback(cb)
            } catch (_: Throwable) {
            }
            wifiCallback = null
        }
        headsetProxy?.let {
            try {
                bluetoothAdapter?.closeProfileProxy(BluetoothProfile.HEADSET, it)
            } catch (_: Throwable) {
            }
        }
        a2dpProxy?.let {
            try {
                bluetoothAdapter?.closeProfileProxy(BluetoothProfile.A2DP, it)
            } catch (_: Throwable) {
            }
        }
        serviceScope.cancel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun registerReceiversIfNeeded() {
        if (receiverRegistered) return

        val hfpVendorFilter = IntentFilter().apply {
            addAction(BluetoothHeadset.ACTION_VENDOR_SPECIFIC_HEADSET_EVENT)
            addCategory(HfpBatteryParser.APPLE_COMPANY_ID_CATEGORY)
        }
        ContextCompat.registerReceiver(
            this,
            bluetoothReceiver,
            hfpVendorFilter,
            ContextCompat.RECEIVER_EXPORTED
        )

        val stateAndFallbackFilter = IntentFilter().apply {
            addAction(HfpBatteryParser.ACTION_BATTERY_LEVEL_CHANGED)
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(
            this,
            bluetoothReceiver,
            stateAndFallbackFilter,
            ContextCompat.RECEIVER_EXPORTED
        )

        receiverRegistered = true
    }

    private fun registerWifiCallbackIfNeeded() {
        if (wifiCallback != null) return
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return

        val callback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    val info = caps.transportInfo as? WifiInfo
                    val ssid = OfficeGeofenceManager.normalizeSsid(info?.ssid)
                        ?: OfficeGeofenceManager.readCurrentWifiSsid(applicationContext)
                    evaluateCurrentWifiTrigger(ssid)
                }

                override fun onLost(network: Network) {
                    handleWifiLost()
                }
            }
        } else {
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    evaluateCurrentWifiTrigger(OfficeGeofenceManager.readCurrentWifiSsid(applicationContext))
                }

                override fun onLost(network: Network) {
                    handleWifiLost()
                }
            }
        }

        try {
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            cm.registerNetworkCallback(request, callback)
            wifiCallback = callback
        } catch (_: Throwable) {
        }
    }

    private fun evaluateCurrentWifiTrigger(currentSsid: String?) {
        val gateState = AppPreferences.loadOfficeGateState(applicationContext)
        if (!gateState.enabled) return
        if (gateState.triggerMode != GateTriggerMode.WIFI && gateState.triggerMode != GateTriggerMode.BOTH) return

        val targetSsid = OfficeGeofenceManager.normalizeSsid(gateState.officeWifiSsid) ?: return
        if (currentSsid != null && currentSsid.equals(targetSsid, ignoreCase = true)) {
            if (!enteredViaWifi && !gateState.isInsideGate) {
                enteredViaWifi = true
                OfficeVolumeController.onEnterOfficeGate(applicationContext, source = "Wi-Fi")
            }
        }
    }

    private fun handleWifiLost() {
        if (!enteredViaWifi) return
        enteredViaWifi = false
        val gateState = AppPreferences.loadOfficeGateState(applicationContext)
        if (!gateState.enabled) return
        if (gateState.triggerMode != GateTriggerMode.WIFI && gateState.triggerMode != GateTriggerMode.BOTH) return
        OfficeVolumeController.onExitOfficeGate(applicationContext, source = "Wi-Fi")
    }

    private fun bindBluetoothProxiesIfNeeded() {
        val adapter = bluetoothAdapter ?: return
        try {
            if (headsetProxy == null) {
                adapter.getProfileProxy(this, profileListener, BluetoothProfile.HEADSET)
            }
            if (a2dpProxy == null) {
                adapter.getProfileProxy(this, profileListener, BluetoothProfile.A2DP)
            }
        } catch (_: SecurityException) {
        }
    }

    @SuppressLint("MissingPermission")
    private fun refreshConnectedDevices() {
        if (!HfpBatteryParser.hasBluetoothConnectPermission(this)) return

        val connectedDevices = try {
            val hfp = headsetProxy?.connectedDevices.orEmpty()
            val a2dp = a2dpProxy?.connectedDevices.orEmpty()
            (hfp + a2dp).distinctBy { it.address }
        } catch (_: Throwable) {
            emptyList()
        }

        if (connectedDevices.isEmpty()) {
            flushActiveUsage(stillConnected = false)
            AmbientNoisePlayer.stop()
            saveStateAndNotify { prev -> prev.copy(isConnected = false) }
            return
        }

        // Prefer a device whose name contains CMF, otherwise the first connected audio device.
        val target = connectedDevices.firstOrNull {
            safeDeviceName(it)?.contains("CMF", ignoreCase = true) == true
        } ?: connectedDevices.first()

        val wasConnected = AppPreferences.earbudState.value.isConnected
        val fallbackLevel = HfpBatteryParser.readBatteryLevelReflection(target)
        if (!wasConnected) {
            EqualizerController.applySavedSettings(applicationContext)
        }

        saveStateAndNotify { prev ->
            prev.copy(
                deviceName = safeDeviceName(target) ?: prev.deviceName,
                deviceAddress = target.address ?: prev.deviceAddress,
                isConnected = true,
                batteryPercent = fallbackLevel ?: prev.batteryPercent,
                batterySource = if (fallbackLevel != null && prev.batteryPercent == null) {
                    "Fallback (getBatteryLevel)"
                } else {
                    prev.batterySource
                },
                lastUpdatedMs = if (fallbackLevel != null && prev.batteryPercent == null) {
                    System.currentTimeMillis()
                } else {
                    prev.lastUpdatedMs
                }
            )
        }
        flushActiveUsage(stillConnected = true)
        if (fallbackLevel != null) {
            BatteryLifetimeEstimator.onBatteryReading(applicationContext, fallbackLevel)
        }
    }

    @Synchronized
    private fun flushActiveUsage(stillConnected: Boolean) {
        val now = System.currentTimeMillis()
        if (lastUsageTickMs > 0L) {
            val elapsed = now - lastUsageTickMs
            if (elapsed > 0L) {
                BatteryLifetimeEstimator.recordActiveElapsed(applicationContext, elapsed)
            }
        }

        if (stillConnected) {
            lastUsageTickMs = now
            if (usageTickerJob?.isActive != true) {
                usageTickerJob = serviceScope.launch {
                    while (isActive) {
                        delay(60_000L)
                        flushActiveUsage(stillConnected = true)
                    }
                }
            }
        } else {
            lastUsageTickMs = 0L
            usageTickerJob?.cancel()
            usageTickerJob = null
        }
    }

    private fun saveStateAndNotify(transform: (EarbudState) -> EarbudState) {
        val next = AppPreferences.updateEarbudState(applicationContext, transform)
        updateNotification(next)
        serviceScope.launch {
            try {
                BatteryWidget().updateAll(applicationContext)
            } catch (_: Throwable) {
            }
        }
    }

    private fun startAsForeground(state: EarbudState) {
        val notification = buildNotification(state)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(state: EarbudState) {
        if (!HfpBatteryParser.hasNotificationPermission(this)) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        manager.notify(NOTIFICATION_ID, buildNotification(state))
    }

    private fun buildNotification(state: EarbudState): Notification {
        val tapIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val batteryLabel = state.batteryPercent?.let { "$it%" } ?: "--%"
        val title = if (state.isConnected) {
            "${state.deviceName} • $batteryLabel"
        } else {
            "${state.deviceName} (Disconnected)"
        }

        val eqLabel = AppPreferences.getEqPreset(this).label
        val remainingStr = BatteryLifetimeEstimator.computeSnapshot(this)
            .estimatedRemainingHours
            ?.let { String.format(" • ~%.1fh left", it) }
            ?: ""
        val content = if (state.isConnected) {
            "Battery: $batteryLabel$remainingStr • EQ: $eqLabel"
        } else {
            "Last known: $batteryLabel$remainingStr • EQ: $eqLabel"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_earbuds)
            .setContentTitle(title)
            .setContentText(content)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pendingIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Earbud Battery Status",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows the current battery level of your connected earbuds."
                setShowBadge(false)
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    private fun getDeviceExtra(intent: Intent): BluetoothDevice? =
        IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)

    @SuppressLint("MissingPermission")
    private fun safeDeviceName(device: BluetoothDevice?): String? {
        if (device == null || !HfpBatteryParser.hasBluetoothConnectPermission(this)) return null
        return try {
            device.name?.takeIf { it.isNotBlank() }
        } catch (_: SecurityException) {
            null
        }
    }

    companion object {
        private const val CHANNEL_ID = "cmf_battery_channel"
        private const val NOTIFICATION_ID = 1001
        const val ACTION_REFRESH = "com.cmfbuds.companion.ACTION_REFRESH"

        fun startOrRefresh(context: Context) {
            if (!HfpBatteryParser.hasBluetoothConnectPermission(context)) return
            val intent = Intent(context, EarbudMonitorService::class.java).apply {
                action = ACTION_REFRESH
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
