package com.cmfbuds.companion.lifetime

import android.content.Context
import com.cmfbuds.companion.data.AppPreferences
import com.cmfbuds.companion.data.BatteryLifetimeSnapshot
import java.time.LocalDate
import kotlin.math.ceil

/**
 * Tracks active connected listening hours, learns the earbuds' battery drain rate (% per hour)
 * from observed 10%-step drops, predicts the remaining hours and expected depletion day,
 * and keeps the 8:00 AM reminder alarm in sync.
 */
object BatteryLifetimeEstimator {
    private const val MIN_ACTIVE_MS_FOR_SAMPLE = 5 * 60_000L
    private const val MIN_DAY_MS_FOR_PACE_SAMPLE = 15 * 60_000L

    @Synchronized
    fun recordActiveElapsed(context: Context, elapsedMs: Long) {
        if (elapsedMs <= 0L) return

        // Cap any single tick to 2 hours in case the system clock jumped.
        val safeDelta = elapsedMs.coerceAtMost(2 * 3_600_000L)

        AppPreferences.setCycleActiveMs(
            context,
            AppPreferences.getCycleActiveMs(context) + safeDelta
        )
        AppPreferences.setSinceDropActiveMs(
            context,
            AppPreferences.getSinceDropActiveMs(context) + safeDelta
        )

        val todayEpoch = LocalDate.now().toEpochDay()
        val history = AppPreferences.getDailyUsageHistory(context).toMutableMap()
        history[todayEpoch] = (history[todayEpoch] ?: 0L) + safeDelta
        AppPreferences.saveDailyUsageHistory(context, history)

        refreshSnapshotAndReminder(context)
    }

    @Synchronized
    fun onBatteryReading(context: Context, newPercent: Int) {
        val clamped = newPercent.coerceIn(0, 100)
        val prevPercent = AppPreferences.getLastBatteryForDrain(context)

        if (prevPercent == null) {
            AppPreferences.setLastBatteryForDrain(context, clamped)
            refreshSnapshotAndReminder(context)
            return
        }

        if (clamped >= prevPercent + 15) {
            // Earbuds were recharged in the case: start a fresh discharge cycle.
            AppPreferences.setCycleActiveMs(context, 0L)
            AppPreferences.setSinceDropActiveMs(context, 0L)
            AppPreferences.setLastBatteryForDrain(context, clamped)
        } else if (clamped < prevPercent) {
            val drop = prevPercent - clamped
            val activeMs = AppPreferences.getSinceDropActiveMs(context)

            if (activeMs >= MIN_ACTIVE_MS_FOR_SAMPLE) {
                val hours = activeMs / 3_600_000f
                val observedRate = (drop / hours).coerceIn(3f, 45f)
                val oldRate = AppPreferences.getDrainRatePercentPerHour(context)
                val samples = AppPreferences.getCalibrationSamples(context)

                val updatedRate = if (samples == 0) {
                    // Blend first 10%-step sample 50/50 with the baseline so one noisy step doesn't skew wildly.
                    0.5f * oldRate + 0.5f * observedRate
                } else {
                    0.7f * oldRate + 0.3f * observedRate
                }

                AppPreferences.setDrainRatePercentPerHour(context, updatedRate)
                AppPreferences.setCalibrationSamples(context, samples + 1)
            }

            AppPreferences.setSinceDropActiveMs(context, 0L)
            AppPreferences.setLastBatteryForDrain(context, clamped)
        }

        refreshSnapshotAndReminder(context)
    }

    @Synchronized
    fun setDailyPacePreference(context: Context, useAuto: Boolean, manualHours: Float? = null) {
        AppPreferences.setAutoDailyPace(context, useAuto)
        if (manualHours != null) {
            AppPreferences.setDailyGoalHours(context, manualHours)
        }
        refreshSnapshotAndReminder(context)
    }

    @Synchronized
    fun setReminderEnabled(context: Context, enabled: Boolean) {
        AppPreferences.setReminderEnabled(context, enabled)
        refreshSnapshotAndReminder(context)
    }

    @Synchronized
    fun refreshSnapshotAndReminder(context: Context): BatteryLifetimeSnapshot {
        val snapshot = computeSnapshot(context)
        ChargeReminderScheduler.syncSchedule(context, snapshot)
        val synced = snapshot.copy(
            scheduledAlarmTimeMs = AppPreferences.getScheduledAlarmTimeMs(context),
            scheduledAlarmEpochDay = AppPreferences.getScheduledAlarmEpochDay(context)
        )
        AppPreferences.publishLifetimeSnapshot(synced)
        return synced
    }

    fun computeSnapshot(context: Context): BatteryLifetimeSnapshot {
        val earbudState = AppPreferences.loadEarbudState(context)
        val drainRate = AppPreferences.getDrainRatePercentPerHour(context)
        val samples = AppPreferences.getCalibrationSamples(context)
        val cycleHours = AppPreferences.getCycleActiveMs(context) / 3_600_000f

        val today = LocalDate.now()
        val todayEpoch = today.toEpochDay()
        val history = AppPreferences.getDailyUsageHistory(context)
        val todayHours = (history[todayEpoch] ?: 0L) / 3_600_000f

        val useAuto = AppPreferences.isAutoDailyPace(context)
        val manualGoal = AppPreferences.getDailyGoalHours(context)

        // Average active usage over meaningful days (excluding today if it's still partial unless no prior days exist).
        val pastMeaningfulDays = history.entries
            .filter { it.key < todayEpoch && it.value >= MIN_DAY_MS_FOR_PACE_SAMPLE }
            .map { it.value / 3_600_000f }

        val effectiveDailyHours = if (useAuto && pastMeaningfulDays.isNotEmpty()) {
            pastMeaningfulDays.average().toFloat().coerceIn(0.5f, 16f)
        } else if (useAuto && todayHours >= 0.5f) {
            todayHours.coerceIn(0.5f, 16f)
        } else {
            manualGoal
        }

        val batteryPercent = earbudState.batteryPercent
        val remainingHours = batteryPercent?.let { (it / drainRate).coerceAtLeast(0f) }

        val predictedEpochDay = if (batteryPercent != null && remainingHours != null) {
            val remainingTodayBudget = (effectiveDailyHours - todayHours).coerceAtLeast(0f)
            if (batteryPercent <= 10 || remainingHours <= remainingTodayBudget || remainingHours < 0.75f) {
                todayEpoch
            } else {
                val hoursAfterToday = (remainingHours - remainingTodayBudget).coerceAtLeast(0.01f)
                val additionalDays = ceil((hoursAfterToday / effectiveDailyHours).toDouble()).toLong().coerceAtLeast(1L)
                todayEpoch + additionalDays
            }
        } else {
            null
        }

        return BatteryLifetimeSnapshot(
            drainRatePercentPerHour = drainRate,
            calibrationSamples = samples,
            cycleActiveHours = cycleHours,
            todayActiveHours = todayHours,
            effectiveDailyHours = effectiveDailyHours,
            selectedDailyHoursSetting = manualGoal,
            useAutoDailyPace = useAuto,
            estimatedRemainingHours = remainingHours,
            predictedDepletionEpochDay = predictedEpochDay,
            reminderEnabled = AppPreferences.isReminderEnabled(context),
            scheduledAlarmTimeMs = AppPreferences.getScheduledAlarmTimeMs(context),
            scheduledAlarmEpochDay = AppPreferences.getScheduledAlarmEpochDay(context)
        )
    }
}
