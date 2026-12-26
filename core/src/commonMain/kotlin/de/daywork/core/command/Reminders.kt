package de.daywork.core.command

import de.daywork.core.projection.Projection
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

data class ReminderSettings(val lateHour: LocalTime = LocalTime(22, 0), val maxContinuousMinutes: Int = 600)

sealed interface Reminder {
    /** Work still runs after [ReminderSettings.lateHour]. */
    data object StillWorkingLate : Reminder

    /** Work runs longer than [ReminderSettings.maxContinuousMinutes] without stop. */
    data object TooLong : Reminder

    /** Work has been running since an earlier day: ask when it ended. */
    data class RunningSinceYesterday(val start: Instant) : Reminder
}

object Reminders {
    fun check(p: Projection, now: Instant, zone: TimeZone, s: ReminderSettings = ReminderSettings()): List<Reminder> {
        val running = p.runningSection ?: return emptyList()
        val local = now.toLocalDateTime(zone)
        val result = mutableListOf<Reminder>()
        if (local.time >= s.lateHour) result += Reminder.StillWorkingLate
        if (now - running.start > s.maxContinuousMinutes.minutes) result += Reminder.TooLong
        if (running.start.toLocalDateTime(zone).date < local.date) result += Reminder.RunningSinceYesterday(running.start)
        return result
    }
}
