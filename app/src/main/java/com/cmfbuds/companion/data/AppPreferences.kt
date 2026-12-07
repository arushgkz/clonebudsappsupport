package com.cmfbuds.companion.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray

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

data class EarbudState(
    val deviceName: String = "CMF Buds",
    val deviceAddress: String? = null,
    val isConnected: Boolean = false,
    val batteryPercent: Int? = null,
    val batterySource: String = "Waiting for HFP event",
    val lastUpdatedMs: Long = 0L
)

/**
 * Simple SharedPreferences persistence + shared StateFlow so the UI, foreground service,
 * and Glance widget stay in sync and survive app restarts.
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

    private val _earbudState = MutableStateFlow(EarbudState())
    val earbudState: StateFlow<EarbudState> = _earbudState.asStateFlow()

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
}
