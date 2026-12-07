package com.cmfbuds.companion.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.cmfbuds.companion.data.AppPreferences
import com.cmfbuds.companion.data.NoiseMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt
import kotlin.random.Random

data class NoiseUiState(
    val isPlaying: Boolean = false,
    val mode: NoiseMode = NoiseMode.BROWN,
    val volume: Float = 0.35f
)

/**
 * Real-time stereo noise-masking synthesizer (Brown / Pink / White) using AudioTrack.
 *
 * True anti-phase ANC cannot be done over Bluetooth due to ~50-200 ms latency and lack of
 * earbud mic access, so this implements Apple "Background Sounds"-style acoustic masking
 * that mixes smoothly underneath music or podcasts without taking exclusive audio focus.
 */
object AmbientNoisePlayer {
    private const val SAMPLE_RATE = 44100
    private const val CHUNK_FRAMES = 2048

    private val running = AtomicBoolean(false)
    private var workerThread: Thread? = null

    private val _uiState = MutableStateFlow(NoiseUiState())
    val uiState: StateFlow<NoiseUiState> = _uiState.asStateFlow()

    @Volatile
    private var currentMode: NoiseMode = NoiseMode.BROWN

    @Volatile
    private var targetVolume: Float = 0.35f

    fun init(context: Context) {
        val mode = AppPreferences.getNoiseMode(context)
        val volume = AppPreferences.getNoiseVolume(context)
        currentMode = mode
        targetVolume = volume
        _uiState.value = _uiState.value.copy(mode = mode, volume = volume)
    }

    @Synchronized
    fun setEnabled(context: Context, enabled: Boolean) {
        if (enabled) {
            start(context)
        } else {
            stop()
        }
    }

    @Synchronized
    fun setMode(context: Context, mode: NoiseMode) {
        currentMode = mode
        AppPreferences.setNoiseMode(context, mode)
        _uiState.value = _uiState.value.copy(mode = mode)
    }

    fun setVolume(context: Context, volume: Float) {
        val clamped = volume.coerceIn(0.05f, 1.0f)
        targetVolume = clamped
        AppPreferences.setNoiseVolume(context, clamped)
        _uiState.value = _uiState.value.copy(volume = clamped)
    }

    @Synchronized
    fun start(context: Context) {
        init(context)
        if (running.getAndSet(true)) return

        _uiState.value = _uiState.value.copy(isPlaying = true)

        workerThread = Thread({
            val minBufBytes = AudioTrack.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(CHUNK_FRAMES * 4)

            val track = try {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build()
                    )
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(minBufBytes * 2)
                    .build()
            } catch (_: Throwable) {
                running.set(false)
                _uiState.value = _uiState.value.copy(isPlaying = false)
                return@Thread
            }

            try {
                track.play()
                val pcm = ShortArray(CHUNK_FRAMES * 2)
                val leftPink = PinkFilter()
                val rightPink = PinkFilter()
                var brownL = 0f
                var brownR = 0f
                var smoothedGain = 0f

                while (running.get()) {
                    val mode = currentMode
                    val desiredGain = targetVolume

                    for (i in 0 until CHUNK_FRAMES) {
                        // Smooth fade-in and volume transitions to avoid clicks
                        smoothedGain += (desiredGain - smoothedGain) * 0.0025f

                        val wL = Random.nextFloat() * 2f - 1f
                        val wR = Random.nextFloat() * 2f - 1f

                        val sampleL: Float
                        val sampleR: Float

                        when (mode) {
                            NoiseMode.WHITE -> {
                                sampleL = wL * 0.16f
                                sampleR = wR * 0.16f
                            }
                            NoiseMode.PINK -> {
                                sampleL = leftPink.next(wL) * 0.09f
                                sampleR = rightPink.next(wR) * 0.09f
                            }
                            NoiseMode.BROWN -> {
                                brownL = (brownL + 0.02f * wL) / 1.02f
                                brownR = (brownR + 0.02f * wR) / 1.02f
                                sampleL = (brownL * 2.4f).coerceIn(-1f, 1f) * 0.42f
                                sampleR = (brownR * 2.4f).coerceIn(-1f, 1f) * 0.42f
                            }
                        }

                        val outL = (sampleL * smoothedGain).coerceIn(-1f, 1f)
                        val outR = (sampleR * smoothedGain).coerceIn(-1f, 1f)

                        pcm[i * 2] = (outL * Short.MAX_VALUE).roundToInt().toShort()
                        pcm[i * 2 + 1] = (outR * Short.MAX_VALUE).roundToInt().toShort()
                    }

                    val written = track.write(pcm, 0, pcm.size)
                    if (written < 0) break
                }
            } catch (_: Throwable) {
            } finally {
                try {
                    track.pause()
                    track.flush()
                    track.release()
                } catch (_: Throwable) {
                }
                running.set(false)
                _uiState.value = _uiState.value.copy(isPlaying = false)
            }
        }, "AmbientNoiseSynth").apply {
            priority = Thread.NORM_PRIORITY
            start()
        }
    }

    @Synchronized
    fun stop() {
        running.set(false)
        workerThread?.interrupt()
        workerThread = null
        _uiState.value = _uiState.value.copy(isPlaying = false)
    }

    /**
     * Paul Kellet's 7-stage pink noise filter (-3 dB/octave roll-off).
     */
    private class PinkFilter {
        private var b0 = 0f
        private var b1 = 0f
        private var b2 = 0f
        private var b3 = 0f
        private var b4 = 0f
        private var b5 = 0f
        private var b6 = 0f

        fun next(white: Float): Float {
            b0 = 0.99886f * b0 + white * 0.0555179f
            b1 = 0.99332f * b1 + white * 0.0750759f
            b2 = 0.96900f * b2 + white * 0.1538520f
            b3 = 0.86650f * b3 + white * 0.3104856f
            b4 = 0.55000f * b4 + white * 0.5329522f
            b5 = -0.7616f * b5 - white * 0.0168980f
            val out = b0 + b1 + b2 + b3 + b4 + b5 + b6 + white * 0.5362f
            b6 = white * 0.115926f
            return out
        }
    }
}
