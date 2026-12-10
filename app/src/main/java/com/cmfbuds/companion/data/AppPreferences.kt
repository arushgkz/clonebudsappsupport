package com.cmfbuds.companion.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

enum class EqPreset(val label: String) {
    FLAT("Flat"),
    BASS_BOOST("Bass Boost"),
    VOCAL("Vocal"),
    TREBLE("Treble"),
    CUSTOM("Custom");

    companion object {
        fun fromName(name: String?): EqPreset =
            entries.firstOrNull { it.name == name } ?: FLAT
    }
}

enum class NoiseMode(val label: String, val description: String) {
    BROWN("Brown", "Deep warm rumble for traffic, AC & engine hum"),
    PINK("Pink", "Soft steady rain-like tone for focus & study"),
    WHITE("White", "Crisp full-spectrum masking for speech & chatter");

    companion object {
        fun fromName(name: String?): NoiseMode =
            entries.firstOrNull { it.name == name } ?: BROWN
    }
}

enum class GateTriggerMode(val label: String) {
    GEOFENCE("Geofence"),
    WIFI("Office Wi-Fi"),
    BOTH("Both");

    companion object {
        fun fromName(name: String?): GateTriggerMode =
            entries.firstOrNull { it.name == name } ?: BOTH
    }
}

data class OfficeGateState(
    val enabled: Boolean = false,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val radiusMeters: Float = 150f,
    val restoreOnExit: Boolean = true,
    val triggerMode: GateTriggerMode = GateTriggerMode.BOTH,
    val officeWifiSsid: String = "",
    val isInsideGate: Boolean = false,
    val savedVolumeBeforeGate: Int = -1,
    val lastTargetStep: Int? = null,
    val lastMaxStep: Int? = null,
    val statusText: String = "Set office gate location to begin"
)

data class EarbudState(
    val deviceName: String = "CMF Buds",
    val deviceAddress: String? = null,
    val isConnected: Boolean = false,
    val batteryPercent: Int? = null,
    val batterySource: String = "Waiting for HFP event",
    val lastUpdatedMs: Long = 0L
)

data class BatteryLifetimeSnapshot(
    val drainRatePercentPerHour: Float = 14f,
    val calibrationSamples: Int = 0,
    val cycleActiveHours: Float = 0f,
    val todayActiveHours: Float = 0f,
    val effectiveDailyHours: Float = 2.0f,
    val selectedDailyHoursSetting: Float = 2.0f,
    val useAutoDailyPace: Boolean = true,
    val estimatedRemainingHours: Float? = null,
    val predictedDepletionEpochDay: Long? = null,
    val reminderEnabled: Boolean = true,
    val scheduledAlarmTimeMs: Long = 0L,
    val scheduledAlarmEpochDay: Long = 0L
)

/**
 * SharedPreferences persistence + shared StateFlows so the UI, foreground service,
 * Glance widget, and 8:00 AM reminder scheduler stay in sync and survive restarts.
 */
object AppPreferences {
    private const val PREFS_NAME = "cmf_buds_prefs"

    private const val KEY_DEVICE_NAME = "device_name"
    private const val KEY_DEVICE_ADDRESS = "device_address"
    private const val KEY_IS_CONNECTED = "is_connected"
    private const val KEY_BATTERY_PERCENT = "battery_percent"
    private const val KEY_BATTERY_SOURCE = "battery_source"
    private const val KEY_LAST_UPDATED_MS = "last_updated_ms"

    private const val KEY_EQ_ENABLED = "eq_enabled"
    private const val KEY_EQ_PRESET = "eq_preset"
    private const val KEY_EQ_CUSTOM_BANDS = "eq_custom_bands"

    private const val KEY_NOISE_MODE = "noise_mode"
    private const val KEY_NOISE_VOLUME = "noise_volume"

    private const val KEY_DRAIN_RATE_PER_HOUR = "lifetime_drain_rate"
    private const val KEY_CALIBRATION_SAMPLES = "lifetime_samples"
    private const val KEY_CYCLE_ACTIVE_MS = "lifetime_cycle_active_ms"
    private const val KEY_SINCE_DROP_ACTIVE_MS = "lifetime_since_drop_ms"
    private const val KEY_LAST_BATTERY_FOR_DRAIN = "lifetime_last_battery"
    private const val KEY_DAILY_HISTORY_JSON = "lifetime_daily_history"
    private const val KEY_DAILY_GOAL_HOURS = "lifetime_daily_goal_hours"
    private const val KEY_USE_AUTO_DAILY_PACE = "lifetime_auto_daily_pace"
    private const val KEY_REMINDER_ENABLED = "lifetime_reminder_enabled"
    private const val KEY_SCHEDULED_ALARM_MS = "lifetime_scheduled_alarm_ms"
    private const val KEY_SCHEDULED_ALARM_DAY = "lifetime_scheduled_alarm_day"

    private const val KEY_GATE_ENABLED = "gate_enabled"
    private const val KEY_GATE_LAT = "gate_lat"
    private const val KEY_GATE_LNG = "gate_lng"
    private const val KEY_GATE_RADIUS = "gate_radius_m"
    private const val KEY_GATE_RESTORE_EXIT = "gate_restore_exit"
    private const val KEY_GATE_TRIGGER_MODE = "gate_trigger_mode"
    private const val KEY_GATE_WIFI_SSID = "gate_wifi_ssid"
    private const val KEY_GATE_INSIDE = "gate_inside"
    private const val KEY_GATE_SAVED_VOL = "gate_saved_vol"
    private const val KEY_GATE_LAST_TARGET = "gate_last_target"
    private const val KEY_GATE_LAST_MAX = "gate_last_max"
    private const val KEY_GATE_STATUS = "gate_status"

    private val _earbudState = MutableStateFlow(EarbudState())
    val earbudState: StateFlow<EarbudState> = _earbudState.asStateFlow()

    private val _lifetimeSnapshot = MutableStateFlow(BatteryLifetimeSnapshot())
    val lifetimeSnapshot: StateFlow<BatteryLifetimeSnapshot> = _lifetimeSnapshot.asStateFlow()

    private val _officeGateState = MutableStateFlow(OfficeGateState())
    val officeGateState: StateFlow<OfficeGateState> = _officeGateState.asStateFlow()

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadEarbudState(context: Context): EarbudState {
        val p = prefs(context)
        val rawPercent = p.getInt(KEY_BATTERY_PERCENT, -1)
        val loaded = EarbudState(
            deviceName = p.getString(KEY_DEVICE_NAME, "CMF Buds") ?: "CMF Buds",
            deviceAddress = p.getString(KEY_DEVICE_ADDRESS, null),
            isConnected = p.getBoolean(KEY_IS_CONNECTED, false),
            batteryPercent = if (rawPercent in 0..100) rawPercent else null,
            batterySource = p.getString(KEY_BATTERY_SOURCE, "Waiting for HFP event")
                ?: "Waiting for HFP event",
            lastUpdatedMs = p.getLong(KEY_LAST_UPDATED_MS, 0L)
        )
        _earbudState.value = loaded
        return loaded
    }

    fun updateEarbudState(context: Context, transform: (EarbudState) -> EarbudState): EarbudState {
        val current = if (_earbudState.value.lastUpdatedMs == 0L && _earbudState.value.batteryPercent == null) {
            loadEarbudState(context)
        } else {
            _earbudState.value
        }
        val next = transform(current)
        _earbudState.value = next

        prefs(context).edit()
            .putString(KEY_DEVICE_NAME, next.deviceName)
            .putString(KEY_DEVICE_ADDRESS, next.deviceAddress)
            .putBoolean(KEY_IS_CONNECTED, next.isConnected)
            .putInt(KEY_BATTERY_PERCENT, next.batteryPercent ?: -1)
            .putString(KEY_BATTERY_SOURCE, next.batterySource)
            .putLong(KEY_LAST_UPDATED_MS, next.lastUpdatedMs)
            .apply()

        return next
    }

    fun publishLifetimeSnapshot(snapshot: BatteryLifetimeSnapshot) {
        _lifetimeSnapshot.value = snapshot
    }

    fun isEqEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EQ_ENABLED, true)

    fun setEqEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_EQ_ENABLED, enabled).apply()
    }

    fun getEqPreset(context: Context): EqPreset =
        EqPreset.fromName(prefs(context).getString(KEY_EQ_PRESET, EqPreset.FLAT.name))

    fun setEqPreset(context: Context, preset: EqPreset) {
        prefs(context).edit().putString(KEY_EQ_PRESET, preset.name).apply()
    }

    fun getCustomBandLevelsMb(context: Context): List<Int> {
        val raw = prefs(context).getString(KEY_EQ_CUSTOM_BANDS, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            List(array.length()) { index -> array.getInt(index) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun setCustomBandLevelsMb(context: Context, levelsMb: List<Int>) {
        val array = JSONArray().apply { levelsMb.forEach { put(it) } }
        prefs(context).edit().putString(KEY_EQ_CUSTOM_BANDS, array.toString()).apply()
    }

    fun getNoiseMode(context: Context): NoiseMode =
        NoiseMode.fromName(prefs(context).getString(KEY_NOISE_MODE, NoiseMode.BROWN.name))

    fun setNoiseMode(context: Context, mode: NoiseMode) {
        prefs(context).edit().putString(KEY_NOISE_MODE, mode.name).apply()
    }

    fun getNoiseVolume(context: Context): Float =
        prefs(context).getFloat(KEY_NOISE_VOLUME, 0.35f).coerceIn(0.05f, 1.0f)

    fun setNoiseVolume(context: Context, volume: Float) {
        prefs(context).edit().putFloat(KEY_NOISE_VOLUME, volume.coerceIn(0.05f, 1.0f)).apply()
    }

    fun getDrainRatePercentPerHour(context: Context): Float =
        prefs(context).getFloat(KEY_DRAIN_RATE_PER_HOUR, 14f).coerceIn(3f, 45f)

    fun setDrainRatePercentPerHour(context: Context, rate: Float) {
        prefs(context).edit().putFloat(KEY_DRAIN_RATE_PER_HOUR, rate.coerceIn(3f, 45f)).apply()
    }

    fun getCalibrationSamples(context: Context): Int =
        prefs(context).getInt(KEY_CALIBRATION_SAMPLES, 0).coerceAtLeast(0)

    fun setCalibrationSamples(context: Context, samples: Int) {
        prefs(context).edit().putInt(KEY_CALIBRATION_SAMPLES, samples.coerceAtLeast(0)).apply()
    }

    fun getCycleActiveMs(context: Context): Long =
        prefs(context).getLong(KEY_CYCLE_ACTIVE_MS, 0L).coerceAtLeast(0L)

    fun setCycleActiveMs(context: Context, ms: Long) {
        prefs(context).edit().putLong(KEY_CYCLE_ACTIVE_MS, ms.coerceAtLeast(0L)).apply()
    }

    fun getSinceDropActiveMs(context: Context): Long =
        prefs(context).getLong(KEY_SINCE_DROP_ACTIVE_MS, 0L).coerceAtLeast(0L)

    fun setSinceDropActiveMs(context: Context, ms: Long) {
        prefs(context).edit().putLong(KEY_SINCE_DROP_ACTIVE_MS, ms.coerceAtLeast(0L)).apply()
    }

    fun getLastBatteryForDrain(context: Context): Int? {
        val value = prefs(context).getInt(KEY_LAST_BATTERY_FOR_DRAIN, -1)
        return if (value in 0..100) value else null
    }

    fun setLastBatteryForDrain(context: Context, percent: Int) {
        prefs(context).edit().putInt(KEY_LAST_BATTERY_FOR_DRAIN, percent.coerceIn(0, 100)).apply()
    }

    fun getDailyUsageHistory(context: Context): Map<Long, Long> {
        val raw = prefs(context).getString(KEY_DAILY_HISTORY_JSON, null) ?: return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val cutoffDay = LocalDate.now().toEpochDay() - 14L
            val result = mutableMapOf<Long, Long>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val day = key.toLongOrNull() ?: continue
                if (day >= cutoffDay) {
                    result[day] = obj.optLong(key, 0L).coerceAtLeast(0L)
                }
            }
            result
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun saveDailyUsageHistory(context: Context, history: Map<Long, Long>) {
        val cutoffDay = LocalDate.now().toEpochDay() - 14L
        val obj = JSONObject()
        history.entries
            .filter { it.key >= cutoffDay && it.value > 0L }
            .forEach { (day, ms) -> obj.put(day.toString(), ms) }
        prefs(context).edit().putString(KEY_DAILY_HISTORY_JSON, obj.toString()).apply()
    }

    fun getDailyGoalHours(context: Context): Float =
        prefs(context).getFloat(KEY_DAILY_GOAL_HOURS, 2.0f).coerceIn(0.5f, 16f)

    fun setDailyGoalHours(context: Context, hours: Float) {
        prefs(context).edit().putFloat(KEY_DAILY_GOAL_HOURS, hours.coerceIn(0.5f, 16f)).apply()
    }

    fun isAutoDailyPace(context: Context): Boolean =
        prefs(context).getBoolean(KEY_USE_AUTO_DAILY_PACE, true)

    fun setAutoDailyPace(context: Context, auto: Boolean) {
        prefs(context).edit().putBoolean(KEY_USE_AUTO_DAILY_PACE, auto).apply()
    }

    fun isReminderEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_REMINDER_ENABLED, true)

    fun setReminderEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_REMINDER_ENABLED, enabled).apply()
    }

    fun getScheduledAlarmTimeMs(context: Context): Long =
        prefs(context).getLong(KEY_SCHEDULED_ALARM_MS, 0L)

    fun getScheduledAlarmEpochDay(context: Context): Long =
        prefs(context).getLong(KEY_SCHEDULED_ALARM_DAY, 0L)

    fun setScheduledAlarm(context: Context, triggerAtMs: Long, epochDay: Long) {
        prefs(context).edit()
            .putLong(KEY_SCHEDULED_ALARM_MS, triggerAtMs)
            .putLong(KEY_SCHEDULED_ALARM_DAY, epochDay)
            .apply()
    }

    fun loadOfficeGateState(context: Context): OfficeGateState {
        val p = prefs(context)
        val latStr = p.getString(KEY_GATE_LAT, null)
        val lngStr = p.getString(KEY_GATE_LNG, null)
        val lastTarget = p.getInt(KEY_GATE_LAST_TARGET, -1)
        val lastMax = p.getInt(KEY_GATE_LAST_MAX, -1)

        val loaded = OfficeGateState(
            enabled = p.getBoolean(KEY_GATE_ENABLED, false),
            latitude = latStr?.toDoubleOrNull(),
            longitude = lngStr?.toDoubleOrNull(),
            radiusMeters = p.getFloat(KEY_GATE_RADIUS, 150f).coerceIn(100f, 300f),
            restoreOnExit = p.getBoolean(KEY_GATE_RESTORE_EXIT, true),
            triggerMode = GateTriggerMode.fromName(p.getString(KEY_GATE_TRIGGER_MODE, GateTriggerMode.BOTH.name)),
            officeWifiSsid = p.getString(KEY_GATE_WIFI_SSID, "") ?: "",
            isInsideGate = p.getBoolean(KEY_GATE_INSIDE, false),
            savedVolumeBeforeGate = p.getInt(KEY_GATE_SAVED_VOL, -1),
            lastTargetStep = if (lastTarget >= 0) lastTarget else null,
            lastMaxStep = if (lastMax > 0) lastMax else null,
            statusText = p.getString(KEY_GATE_STATUS, "Set office gate location to begin")
                ?: "Set office gate location to begin"
        )
        _officeGateState.value = loaded
        return loaded
    }

    fun updateOfficeGateState(
        context: Context,
        transform: (OfficeGateState) -> OfficeGateState
    ): OfficeGateState {
        val current = loadOfficeGateState(context)
        val next = transform(current)
        _officeGateState.value = next

        prefs(context).edit()
            .putBoolean(KEY_GATE_ENABLED, next.enabled)
            .putString(KEY_GATE_LAT, next.latitude?.toString())
            .putString(KEY_GATE_LNG, next.longitude?.toString())
            .putFloat(KEY_GATE_RADIUS, next.radiusMeters.coerceIn(100f, 300f))
            .putBoolean(KEY_GATE_RESTORE_EXIT, next.restoreOnExit)
            .putString(KEY_GATE_TRIGGER_MODE, next.triggerMode.name)
            .putString(KEY_GATE_WIFI_SSID, next.officeWifiSsid)
            .putBoolean(KEY_GATE_INSIDE, next.isInsideGate)
            .putInt(KEY_GATE_SAVED_VOL, next.savedVolumeBeforeGate)
            .putInt(KEY_GATE_LAST_TARGET, next.lastTargetStep ?: -1)
            .putInt(KEY_GATE_LAST_MAX, next.lastMaxStep ?: -1)
            .putString(KEY_GATE_STATUS, next.statusText)
            .apply()

        return next
    }
}
