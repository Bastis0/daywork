package de.daywork.app.ui.layout

import de.daywork.core.recurrence.DayTask
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.plus

/** A planned task still to come. */
data class Upcoming(val date: LocalDate, val start: LocalTime, val ref: DayTask)

/** Open tasks with a time: today's after [nowMin] first, then the next days, by date and start; at most [limit]. */
fun upcoming(tasksOn: (LocalDate) -> List<DayTask>, today: LocalDate, nowMin: Int, days: Int = 7, limit: Int = 3): List<Upcoming> =
    (0 until days).asSequence().flatMap { d ->
        val date = today.plus(d, DateTimeUnit.DAY)
        tasksOn(date).asSequence()
            .filter { !it.task.done && it.task.time != null }
            .filter { d > 0 || it.task.time!!.start.hour * 60 + it.task.time!!.start.minute >= nowMin }
            .sortedBy { it.task.time!!.start }
            .map { Upcoming(date, it.task.time!!.start, it) }
    }.take(limit).toList()
