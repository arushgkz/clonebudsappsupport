package com.cmfbuds.companion.lifetime

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.cmfbuds.companion.MainActivity
import com.cmfbuds.companion.R
import com.cmfbuds.companion.bluetooth.HfpBatteryParser
import com.cmfbuds.companion.data.AppPreferences
import com.cmfbuds.companion.data.BatteryLifetimeSnapshot
import com.cmfbuds.companion.office.OfficeGeofenceManager
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Schedules a morning 8:00 AM wakeup alarm for the day the earbuds are predicted to run out.
 */
object ChargeReminderScheduler {
    private const val CHANNEL_ID = "cmf_charge_reminder_channel"
    private const val NOTIFICATION_ID = 2002
    private const val REQUEST_CODE = 800

    fun syncSchedule(context: Context, snapshot: BatteryLifetimeSnapshot) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pendingIntent = buildAlarmPendingIntent(context)

        val targetEpochDay = snapshot.predictedDepletionEpochDay
        if (!snapshot.reminderEnabled || targetEpochDay == null) {
            alarmManager.cancel(pendingIntent)
            AppPreferences.setScheduledAlarm(context, 0L, 0L)
            return
        }

        val zone = ZoneId.systemDefault()
        val now = ZonedDateTime.now(zone)
        var triggerDate = LocalDate.ofEpochDay(targetEpochDay)
        var triggerDateTime = ZonedDateTime.of(triggerDate, LocalTime.of(8, 0), zone)

        // If the earbuds are already due today and it's past 8:00 AM, schedule tomorrow at 8:00 AM
        // instead of firing immediately in the middle of the day.
        if (!triggerDateTime.isAfter(now)) {
            triggerDate = now.toLocalDate().plusDays(1)
            triggerDateTime = ZonedDateTime.of(triggerDate, LocalTime.of(8, 0), zone)
        }

        val triggerAtMs = triggerDateTime.toInstant().toEpochMilli()
        val scheduledDay = triggerDate.toEpochDay()

        if (AppPreferences.getScheduledAlarmTimeMs(context) == triggerAtMs) {
            return
        }

        scheduleWakeup(alarmManager, triggerAtMs, pendingIntent)
        AppPreferences.setScheduledAlarm(context, triggerAtMs, scheduledDay)
    }

    fun sendTestPing(context: Context) {
        val state = AppPreferences.loadEarbudState(context)
        val snapshot = BatteryLifetimeEstimator.computeSnapshot(context)
        showReminderNotification(
            context = context,
            batteryPercent = state.batteryPercent,
            remainingHours = snapshot.estimatedRemainingHours,
            isTest = true
        )
    }

    fun showReminderNotification(
        context: Context,
        batteryPercent: Int?,
        remainingHours: Float?,
        isTest: Boolean = false
    ) {
        if (!HfpBatteryParser.hasNotificationPermission(context)) return

        createNotificationChannel(context)

        val tapIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            0,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val batteryStr = batteryPercent?.let { "$it%" } ?: "--%"
        val hoursStr = remainingHours?.let { String.format("%.1f hrs left", it) } ?: "Check charge"
        val title = if (isTest) {
            "8:00 AM Ping Preview • CMF Buds"
        } else {
            "Charge your CMF Buds today"
        }
        val body = "Estimated $hoursStr ($batteryStr). Projected to run out today."

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_earbuds)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        manager.notify(NOTIFICATION_ID, notification)
    }

    private fun scheduleWakeup(
        alarmManager: AlarmManager,
        triggerAtMs: Long,
        pendingIntent: PendingIntent
    ) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pendingIntent)
                } else {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pendingIntent)
                }
            } else {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pendingIntent)
            }
        } catch (_: SecurityException) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pendingIntent)
        }
    }

    private fun buildAlarmPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, ChargeReminderReceiver::class.java)
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Morning Charge Reminders",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "8:00 AM ping on the day your earbuds are expected to run out."
            }
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            manager?.createNotificationChannel(channel)
        }
    }
}

class ChargeReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val earbudState = AppPreferences.loadEarbudState(context)
        val snapshot = BatteryLifetimeEstimator.computeSnapshot(context)

        // Only ping if reminders are enabled and the buds are still expected to run out today (or low).
        if (snapshot.reminderEnabled) {
            ChargeReminderScheduler.showReminderNotification(
                context = context,
                batteryPercent = earbudState.batteryPercent,
                remainingHours = snapshot.estimatedRemainingHours
            )
        }

        BatteryLifetimeEstimator.refreshSnapshotAndReminder(context)
    }
}

class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        BatteryLifetimeEstimator.refreshSnapshotAndReminder(context)
        OfficeGeofenceManager.syncGeofence(context)
    }
}
