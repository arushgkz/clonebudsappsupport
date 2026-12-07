package com.cmfbuds.companion.audio

import android.content.Context
import android.media.audiofx.Equalizer
import com.cmfbuds.companion.data.AppPreferences
import com.cmfbuds.companion.data.EqPreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

data class EqBand(
    val index: Int,
    val centerFreqHz: Int,
    val levelMb: Int
)

data class EqualizerUiState(
    val isSupported: Boolean = false,
    val isEnabled: Boolean = true,
    val selectedPreset: EqPreset = EqPreset.FLAT,
    val minLevelMb: Int = -1500,
    val maxLevelMb: Int = 1500,
    val bands: List<EqBand> = emptyList(),
    val statusMessage: String = "Initializing equalizer..."
)

/**
 * Phone-side equalizer targeting global audio session 0.
 *
 * Note: Earbuds' internal DSP/firmware EQ cannot be changed over classic HFP/A2DP,
 * so this adjusts Android's output mix on the phone side. On some Android versions or
 * players using hardware audio offload, session 0 may have reduced or partial effect.
 */
object EqualizerController {
    private var equalizer: Equalizer? = null

    private val _uiState = MutableStateFlow(EqualizerUiState())
    val uiState: StateFlow<EqualizerUiState> = _uiState.asStateFlow()

    @Synchronized
    fun applySavedSettings(context: Context) {
        val enabled = AppPreferences.isEqEnabled(context)
        val preset = AppPreferences.getEqPreset(context)
        val eq = ensureEqualizer()

        if (eq == null) {
            _uiState.value = EqualizerUiState(
                isSupported = false,
                isEnabled = enabled,
                selectedPreset = preset,
                statusMessage = _uiState.value.statusMessage
            )
            return
        }

        try {
            val bandCount = eq.numberOfBands.toInt()
            val range = eq.bandLevelRange
            val minMb = range[0].toInt()
            val maxMb = range[1].toInt()

            val targetLevels = computeLevelsForPreset(
                context = context,
                preset = preset,
                bandCount = bandCount,
                minMb = minMb,
                maxMb = maxMb,
                centerFreqsHz = List(bandCount) { i -> eq.getCenterFreq(i.toShort()) / 1000 }
            )

            eq.enabled = enabled
            val updatedBands = mutableListOf<EqBand>()
            for (i in 0 until bandCount) {
                val clamped = targetLevels[i].coerceIn(minMb, maxMb)
                eq.setBandLevel(i.toShort(), clamped.toShort())
                updatedBands += EqBand(
                    index = i,
                    centerFreqHz = eq.getCenterFreq(i.toShort()) / 1000,
                    levelMb = eq.getBandLevel(i.toShort()).toInt()
                )
            }

            _uiState.value = EqualizerUiState(
                isSupported = true,
                isEnabled = eq.enabled,
                selectedPreset = preset,
                minLevelMb = minMb,
                maxLevelMb = maxMb,
                bands = updatedBands,
                statusMessage = if (eq.enabled) {
                    "Active on global audio mix ($bandCount bands)"
                } else {
                    "Equalizer bypassed (off)"
                }
            )
        } catch (t: Throwable) {
            _uiState.value = EqualizerUiState(
                isSupported = false,
                isEnabled = enabled,
                selectedPreset = preset,
                statusMessage = "EQ error on global session 0: ${t.javaClass.simpleName} (${t.message})"
            )
        }
    }

    @Synchronized
    fun setEnabled(context: Context, enabled: Boolean) {
        AppPreferences.setEqEnabled(context, enabled)
        applySavedSettings(context)
    }

    @Synchronized
    fun selectPreset(context: Context, preset: EqPreset) {
        AppPreferences.setEqPreset(context, preset)
        applySavedSettings(context)
    }

    @Synchronized
    fun setBandLevel(context: Context, bandIndex: Int, levelMb: Int) {
        val eq = ensureEqualizer() ?: return
        try {
            val range = eq.bandLevelRange
            val minMb = range[0].toInt()
            val maxMb = range[1].toInt()
            val clamped = levelMb.coerceIn(minMb, maxMb)

            eq.setBandLevel(bandIndex.toShort(), clamped.toShort())

            val bandCount = eq.numberOfBands.toInt()
            val currentLevels = List(bandCount) { i -> eq.getBandLevel(i.toShort()).toInt() }
            AppPreferences.setCustomBandLevelsMb(context, currentLevels)
            AppPreferences.setEqPreset(context, EqPreset.CUSTOM)

            if (!AppPreferences.isEqEnabled(context)) {
                AppPreferences.setEqEnabled(context, true)
                eq.enabled = true
            }

            _uiState.value = EqualizerUiState(
                isSupported = true,
                isEnabled = eq.enabled,
                selectedPreset = EqPreset.CUSTOM,
                minLevelMb = minMb,
                maxLevelMb = maxMb,
                bands = List(bandCount) { i ->
                    EqBand(
                        index = i,
                        centerFreqHz = eq.getCenterFreq(i.toShort()) / 1000,
                        levelMb = currentLevels[i]
                    )
                },
                statusMessage = "Active on global audio mix ($bandCount bands)"
            )
        } catch (t: Throwable) {
            _uiState.value = _uiState.value.copy(
                statusMessage = "Failed to update band: ${t.message}"
            )
        }
    }

    @Synchronized
    fun release() {
        try {
            equalizer?.release()
        } catch (_: Throwable) {
        } finally {
            equalizer = null
        }
    }

    private fun ensureEqualizer(): Equalizer? {
        equalizer?.let { return it }
        return try {
            // Audio session 0 attaches to the device's global output mix.
            Equalizer(0, 0).also { equalizer = it }
        } catch (t: Throwable) {
            _uiState.value = _uiState.value.copy(
                isSupported = false,
                statusMessage = "Global session 0 EQ unavailable: ${t.javaClass.simpleName} (${t.message})"
            )
            null
        }
    }

    private fun computeLevelsForPreset(
        context: Context,
        preset: EqPreset,
        bandCount: Int,
        minMb: Int,
        maxMb: Int,
        centerFreqsHz: List<Int>
    ): List<Int> {
        if (preset == EqPreset.CUSTOM) {
            val saved = AppPreferences.getCustomBandLevelsMb(context)
            if (saved.size == bandCount) return saved
        }

        // Scale curves relative to the device's max gain (typically 1500 mB = +15 dB)
        val unit = (maxMb.coerceAtLeast(1000)) / 3f

        return centerFreqsHz.map { hz ->
            val factor = when (preset) {
                EqPreset.FLAT -> 0f
                EqPreset.BASS_BOOST -> when {
                    hz <= 120 -> 1.3f
                    hz <= 350 -> 0.8f
                    hz <= 1200 -> 0f
                    else -> 0.1f
                }
                EqPreset.VOCAL -> when {
                    hz <= 150 -> -0.5f
                    hz <= 500 -> 0.2f
                    hz <= 3500 -> 1.1f
                    else -> 0.3f
                }
                EqPreset.TREBLE -> when {
                    hz <= 300 -> 0f
                    hz <= 1500 -> 0.3f
                    hz <= 4500 -> 0.9f
                    else -> 1.3f
                }
                EqPreset.CUSTOM -> 0f
            }
            (factor * unit).roundToInt().coerceIn(minMb, maxMb)
        }
    }
}
