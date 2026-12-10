package com.cmfbuds.companion.office

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import androidx.core.app.NotificationCompat
import com.cmfbuds.companion.MainActivity
import com.cmfbuds.companion.R
import com.cmfbuds.companion.bluetooth.HfpBatteryParser
import com.cmfbuds.companion.data.AppPreferences
import kotlin.math.roundToInt

/**
 * Handles STREAM_MUSIC volume lowering on entering the office gate and restoring on exit.
 * All AudioManager calls are wrapped in try/catch so Do Not Disturb or OEM volume-policy
 * restrictions can never crash a background receiver.
 */
object OfficeVolumeController {
    private const val CHANNEL_ID = "cmf_office_gate_channel"
    private const val NOTIFICATION_ID = 3003

    data class VolumeSnapshot(
        val currentStep: Int,
        val maxStep: Int,
        val tenPercentStep: Int
    )

    fun getVolumeSnapshot(context: Context): VolumeSnapshot {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val currentVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, maxVol)
        val targetStep = computeTenPercentStep(maxVol)
        return VolumeSnapshot(currentStep = currentVol, maxStep = maxVol, tenPercentStep = targetStep)
    }

    fun computeTenPercentStep(maxVolume: Int): Int {
        if (maxVolume <= 0) return 1
        return (maxVolume * 0.10).roundToInt().coerceAtLeast(1).coerceAtMost(maxVolume)
    }

    @Synchronized
    fun onEnterOfficeGate(context: Context, source: String, forceTest: Boolean = false) {
        val state = AppPreferences.loadOfficeGateState(context)
        if (!forceTest && !state.enabled) return
        if (!forceTest && state.isInsideGate) return

        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return

        try {
            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val currentVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, maxVol)
            val targetStep = computeTenPercentStep(maxVol)

            // Preserve the volume from before entering so repeated triggers don't overwrite it with 10%.
            val volumeToSave = if (state.isInsideGate && state.savedVolumeBeforeGate >= 0) {
                state.savedVolumeBeforeGate
            } else {
                currentVol
            }

            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetStep, 0)

            AppPreferences.updateOfficeGateState(context) { prev ->
                prev.copy(
                    isInsideGate = true,
                    savedVolumeBeforeGate = volumeToSave,
                    lastTargetStep = targetStep,
                    lastMaxStep = maxVol,
                    statusText = "Inside gate ($source) • Volume set to step $targetStep/$maxVol (10%)"
                )
            }

            postNotification(
                context = context,
                title = "Office gate: volume set to 10%",
                body = "Media volume set to step $targetStep of $maxVol ($source). Previous step $volumeToSave saved."
            )
        } catch (t: Throwable) {
            AppPreferences.updateOfficeGateState(context) { prev ->
                prev.copy(
                    statusText = "Volume blocked by system policy (${t.javaClass.simpleName})"
                )
            }
        }
    }

    @Synchronized
    fun onExitOfficeGate(context: Context, source: String, forceRestore: Boolean = false) {
        val state = AppPreferences.loadOfficeGateState(context)
        if (!forceRestore && !state.enabled) return

        val savedVol = state.savedVolumeBeforeGate
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

        if ((forceRestore || state.restoreOnExit) && savedVol >= 0 && audioManager != null) {
            try {
                val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                val restored = savedVol.coerceIn(0, maxVol)
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, restored, 0)

                AppPreferences.updateOfficeGateState(context) { prev ->
                    prev.copy(
                        isInsideGate = false,
                        savedVolumeBeforeGate = -1,
                        statusText = "Exited gate ($source) • Volume restored to step $restored/$maxVol"
                    )
                }

                postNotification(
                    context = context,
                    title = "Left office gate: volume restored",
                    body = "Media volume restored to step $restored of $maxVol ($source)."
                )
                return
            } catch (t: Throwable) {
                AppPreferences.updateOfficeGateState(context) { prev ->
                    prev.copy(
                        isInsideGate = false,
                        savedVolumeBeforeGate = -1,
                        statusText = "Could not restore volume (${t.javaClass.simpleName})"
                    )
                }
                return
            }
        }

        AppPreferences.updateOfficeGateState(context) { prev ->
            prev.copy(
                isInsideGate = false,
                savedVolumeBeforeGate = -1,
                statusText = "Exited gate ($source)"
            )
        }
    }

    private fun postNotification(context: Context, title: String, body: String) {
        if (!HfpBatteryParser.hasNotificationPermission(context)) return

        createChannel(context)
        val tapIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_earbuds)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        manager?.notify(NOTIFICATION_ID, notification)
    }

    private fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Office Gate Auto-Volume",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Alerts when media volume is lowered at the office gate or restored on exit."
            }
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            manager?.createNotificationChannel(channel)
        }
    }
}
