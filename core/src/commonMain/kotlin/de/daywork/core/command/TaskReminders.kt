package de.daywork.core.command

import de.daywork.core.model.EntityId
import de.daywork.core.projection.PlannedTime
import de.daywork.core.projection.Projection
import de.daywork.core.recurrence.DayTask
import de.daywork.core.recurrence.Occurrences
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

/** Reminder of a planned task: at [at], for a start at [start]. */
data class DueReminder(val task: DayTask, val at: Instant, val start: Instant, val end: Instant) {
    val time: PlannedTime get() = task.task.time!!

    /** One reminder of one task at one time; a moved or changed task reminds again. */
    val key: String get() = "${task.task.recurrence?.let { r -> task.task.occurrence?.let { Occurrences.virtualId(r, it).value } } ?: task.task.id.value}|$at"
}

/** Reminders before planned tasks: only open ones, also occurrences of rules. Pure. */
object TaskReminders {
    private val HORIZON = 400.days
    private val MARGIN = 2.days   // reminder up to a day ahead, any zone

    private fun reminder(t: DayTask, zone: TimeZone): DueReminder? {
        val time = t.task.time ?: return null
        val minutes = time.reminderMinutes ?: return null
        if (t.task.done || t.task.deleted) return null
        val start = LocalDateTime(t.task.date, time.start).toInstant(zone)
        return DueReminder(t, start - minutes.minutes, start, LocalDateTime(t.task.date, time.end).toInstant(zone))
    }

    /** All reminders with [from] < at <= [to], earliest first. */
    fun due(p: Projection, from: Instant, to: Instant, zone: TimeZone): List<DueReminder> {
        if (to <= from) return emptyList()
        return Occurrences.tasksBetween(p.quests, (from - MARGIN).toLocalDateTime(zone).date, (to + MARGIN).toLocalDateTime(zone).date)
            .values.flatten().mapNotNull { reminder(it, zone) }.filter { it.at > from && it.at <= to }.sortedBy { it.at }
    }

    /** What should be shown now: reminder reached, start still ahead, [shown] (keys) left out. Also one that a sync brought late. */
    fun open(p: Projection, now: Instant, zone: TimeZone, shown: Set<String>): List<DueReminder> =
        due(p, now - MARGIN, now, zone).filter { it.start > now && it.key !in shown }

    /** Without keys that can no longer come up. */
    fun prune(shown: Set<String>, now: Instant): Set<String> =
        shown.filterTo(mutableSetOf()) { k -> runCatching { Instant.parse(k.substringAfterLast('|')) }.getOrNull()?.let { it > now - MARGIN - MARGIN } ?: false }

    /** The first reminder after [after]; null if there is none within a year. */
    fun next(p: Projection, after: Instant, zone: TimeZone): DueReminder? {
        val s = p.quests
        if (s.visibleTasks.none { it.time?.reminderMinutes != null } && s.activeRecurrences.none { it.time?.reminderMinutes != null }) return null
        // Near days first: the whole year only if nothing is planned soon.
        return due(p, after, after + 8.days, zone).firstOrNull() ?: due(p, after, after + HORIZON, zone).firstOrNull()
    }

    /** The reminder of the task [id] on [date] ([find]); null if it is done, gone or has no reminder. */
    fun of(p: Projection, id: EntityId, date: kotlinx.datetime.LocalDate, zone: TimeZone): DueReminder? = find(p, id, date)?.let { reminder(it, zone) }

    /** The task [id] stands for on [date], also a virtual one or one that became a task meanwhile. */
    fun find(p: Projection, id: EntityId, date: kotlinx.datetime.LocalDate): DayTask? {
        val s = p.quests
        s.task(id)?.takeIf { !it.deleted }?.let { return DayTask(it, false) }
        s.visibleTasks.firstOrNull { t -> t.recurrence?.let { r -> t.occurrence?.let { Occurrences.virtualId(r, it) } } == id }?.let { return DayTask(it, false) }
        return Occurrences.tasksOn(s, date).firstOrNull { it.task.id == id }
    }
}
