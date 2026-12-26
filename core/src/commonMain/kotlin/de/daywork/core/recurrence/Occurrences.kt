package de.daywork.core.recurrence

import de.daywork.core.model.EntityId
import de.daywork.core.model.Pin
import de.daywork.core.model.RepeatUnit
import de.daywork.core.projection.QuestState
import de.daywork.core.projection.Recurrence
import de.daywork.core.projection.Task
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.monthsUntil
import kotlinx.datetime.number
import kotlinx.datetime.plus

/** A task in a day list; [virtual] = an occurrence of a recurring rule that has no task of its own yet. */
data class DayTask(val task: Task, val virtual: Boolean) {
    val recurrence: EntityId? get() = task.recurrence
}

object Occurrences {
    /** Dates of [r] between [from] and [to] (inclusive), oldest first. MONTH/YEAR keep the start's day, clamped. */
    fun dates(r: Recurrence, from: LocalDate, to: LocalDate): List<LocalDate> {
        val last = listOfNotNull(to, r.end).min()
        if (last < r.start || last < from) return emptyList()
        val result = mutableListOf<LocalDate>()
        when (r.unit) {
            RepeatUnit.DAY, RepeatUnit.WEEK -> {
                val step = r.every * if (r.unit == RepeatUnit.WEEK) 7 else 1
                val k0 = if (from <= r.start) 0 else (r.start.daysUntil(from) + step - 1) / step
                var d = r.start.plus(k0 * step, DateTimeUnit.DAY)
                while (d <= last) { result += d; d = d.plus(step, DateTimeUnit.DAY) }
            }
            RepeatUnit.MONTH, RepeatUnit.YEAR -> {
                val step = r.every * if (r.unit == RepeatUnit.YEAR) 12 else 1
                var k = if (from <= r.start) 0 else maxOf(0, r.start.monthsUntil(from) / step - 1)
                while (true) {
                    val d = monthly(r.start, k * step)
                    if (d > last) break
                    if (d >= from) result += d
                    k++
                }
            }
        }
        return result
    }

    private fun monthly(start: LocalDate, months: Int): LocalDate {
        val first = LocalDate(start.year, start.month.number, 1).plus(months, DateTimeUnit.MONTH)
        val length = first.plus(1, DateTimeUnit.MONTH).toEpochDays() - first.toEpochDays()
        return LocalDate(first.year, first.month.number, minOf(start.day, length.toInt()))
    }

    /** Id of the not yet materialized occurrence of [r] on [date] (stable, for list keys). */
    fun virtualId(r: EntityId, date: LocalDate) = EntityId("occ:${r.value}:$date")

    /**
     * The day list: real tasks of [date] plus virtual occurrences that no task (also no deleted or moved one)
     * claims. Pinned TOP first, BOTTOM last; within a group open tasks with a time, then real tasks by order, then virtual ones.
     */
    fun tasksOn(s: QuestState, date: LocalDate): List<DayTask> = tasksBetween(s, date, date)[date].orEmpty()

    fun tasksBetween(s: QuestState, from: LocalDate, to: LocalDate): Map<LocalDate, List<DayTask>> {
        val claimed = s.tasks.values.mapNotNull { t -> t.recurrence?.let { r -> t.occurrence?.let { r to it } } }.toSet()
        val result = linkedMapOf<LocalDate, MutableList<DayTask>>()
        var d = from
        while (d <= to) { result[d] = mutableListOf(); d = d.plus(1, DateTimeUnit.DAY) }
        s.visibleTasks.filter { it.date in from..to }.forEach { result.getValue(it.date) += DayTask(it, false) }
        for (r in s.recurrences.values.filter { !it.deleted }) {
            for (date in dates(r, from, to)) {
                if ((r.id to date) in claimed) continue
                result.getValue(date) += DayTask(
                    Task(virtualId(r.id, date), r.title, date, r.quest, false, r.description, 0.0, r.id, date, false, emptyList(), r.time),
                    virtual = true,
                )
            }
        }
        val pins = s.recurrences.mapValues { it.value.pin }
        fun group(t: DayTask) = when (t.task.recurrence?.let { pins[it] }) { Pin.TOP -> 0; Pin.BOTTOM -> 2; else -> 1 }
        // Open tasks planned for a time come first, in order of time; the others keep their manual order.
        fun planned(t: DayTask) = t.task.time.takeIf { !t.task.done }
        val cmp = compareBy<DayTask>({ group(it) }, { if (planned(it) == null) 1 else 0 }, { planned(it)?.start }, { planned(it)?.end }, { if (it.virtual) 1 else 0 }, { it.task.order }, { it.task.title.lowercase() })
        return result.mapValues { (_, v) -> v.sortedWith(cmp) }
    }
}
