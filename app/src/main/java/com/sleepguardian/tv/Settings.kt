package com.sleepguardian.tv

import android.content.Context
import java.util.Calendar
import java.util.Locale

/**
 * Persisted app settings. No repository layer — SharedPreferences only.
 *
 * [activeDaysMask] bits 0–6 = Mon–Sun. Empty mask means the guardian is off.
 */
data class Settings(
    val startMinutes: Int = DEFAULT_START_MINUTES,
    val endMinutes: Int = DEFAULT_END_MINUTES,
    val snoozeMinutes: Int = DEFAULT_SNOOZE_MINUTES,
    val countdownSeconds: Int = DEFAULT_COUNTDOWN_SECONDS,
    val nextCheckAtMillis: Long = 0L,
    val activeDaysMask: Int = DEFAULT_ACTIVE_DAYS_MASK
) {
    val isScheduleEnabled: Boolean
        get() = activeDaysMask != 0

    fun isDayActive(dayIndex: Int): Boolean {
        if (dayIndex !in 0..6) return false
        return (activeDaysMask and (1 shl dayIndex)) != 0
    }

    fun withDayToggled(dayIndex: Int): Settings {
        if (dayIndex !in 0..6) return this
        val bit = 1 shl dayIndex
        return copy(activeDaysMask = activeDaysMask xor bit)
    }

    fun isActiveToday(calendar: Calendar = Calendar.getInstance()): Boolean {
        if (!isScheduleEnabled) return false
        return isDayActive(calendarDayToIndex(calendar.get(Calendar.DAY_OF_WEEK)))
    }

    /** True when today is active and [minuteOfDay] is inside the time window. */
    fun isInWindow(minuteOfDay: Int = currentMinuteOfDay()): Boolean {
        if (!isActiveToday()) return false
        return if (startMinutes == endMinutes) {
            false
        } else if (startMinutes < endMinutes) {
            minuteOfDay in startMinutes until endMinutes
        } else {
            minuteOfDay >= startMinutes || minuteOfDay < endMinutes
        }
    }

    fun startLabel(): String = formatMinutes(startMinutes)
    fun endLabel(): String = formatMinutes(endMinutes)

    fun save(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_START, startMinutes)
            .putInt(KEY_END, endMinutes)
            .putInt(KEY_SNOOZE, snoozeMinutes)
            .putInt(KEY_COUNTDOWN, countdownSeconds)
            .putLong(KEY_NEXT_CHECK, nextCheckAtMillis)
            .putInt(KEY_ACTIVE_DAYS, activeDaysMask)
            .apply()
    }

    companion object {
        const val DEFAULT_START_MINUTES = 22 * 60 + 30
        const val DEFAULT_END_MINUTES = 6 * 60
        const val DEFAULT_SNOOZE_MINUTES = 30
        const val DEFAULT_COUNTDOWN_SECONDS = 60
        /** All days Mon–Sun. */
        const val DEFAULT_ACTIVE_DAYS_MASK = 0b1111111

        private const val PREFS_NAME = "sleep_guardian"
        private const val KEY_START = "start_minutes"
        private const val KEY_END = "end_minutes"
        private const val KEY_SNOOZE = "snooze_minutes"
        private const val KEY_COUNTDOWN = "countdown_seconds"
        private const val KEY_NEXT_CHECK = "next_check_at"
        private const val KEY_ACTIVE_DAYS = "active_days_mask"

        fun load(context: Context): Settings {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return Settings(
                startMinutes = prefs.getInt(KEY_START, DEFAULT_START_MINUTES),
                endMinutes = prefs.getInt(KEY_END, DEFAULT_END_MINUTES),
                snoozeMinutes = prefs.getInt(KEY_SNOOZE, DEFAULT_SNOOZE_MINUTES),
                countdownSeconds = prefs.getInt(KEY_COUNTDOWN, DEFAULT_COUNTDOWN_SECONDS),
                nextCheckAtMillis = prefs.getLong(KEY_NEXT_CHECK, 0L),
                activeDaysMask = prefs.getInt(KEY_ACTIVE_DAYS, DEFAULT_ACTIVE_DAYS_MASK)
            )
        }

        fun currentMinuteOfDay(): Int {
            val cal = Calendar.getInstance()
            return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        }

        fun formatMinutes(totalMinutes: Int): String {
            val hours = ((totalMinutes % (24 * 60)) + 24 * 60) % (24 * 60) / 60
            val minutes = ((totalMinutes % (24 * 60)) + 24 * 60) % (24 * 60) % 60
            return String.format(Locale.US, "%02d:%02d", hours, minutes)
        }

        /** Calendar.SUNDAY..SATURDAY → index 0=Mon … 6=Sun. */
        fun calendarDayToIndex(calendarDay: Int): Int = when (calendarDay) {
            Calendar.MONDAY -> 0
            Calendar.TUESDAY -> 1
            Calendar.WEDNESDAY -> 2
            Calendar.THURSDAY -> 3
            Calendar.FRIDAY -> 4
            Calendar.SATURDAY -> 5
            else -> 6 // Sunday
        }
    }
}
