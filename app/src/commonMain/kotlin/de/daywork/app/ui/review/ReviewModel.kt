package de.daywork.app.ui.review

import de.daywork.core.event.Scope
import de.daywork.core.model.AbsenceKind
import de.daywork.core.report.DaySummary
import de.daywork.core.report.PeriodSummary
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime

/** One ISO week inside the shown period, sums only up to today. */
data class WeekGroup(val from: LocalDate, val to: LocalDate, val ist: Int, val soll: Int, val diff: Int, val days: List<DaySummary>)

/** Weeks newest first, days newest first, future days hidden (the day list of the review, PDF layout). */
fun groupByWeek(p: PeriodSummary, today: LocalDate): List<WeekGroup> {
    val weeks = mutableListOf<MutableList<DaySummary>>()
    for (d in p.days) {
        if (weeks.isEmpty() || d.date.dayOfWeek.isoDayNumber == 1) weeks += mutableListOf<DaySummary>()
        weeks.last() += d
    }
    return weeks.mapNotNull { w ->
        val past = w.filter { it.date <= today }
        if (past.isEmpty()) null
        else WeekGroup(
            from = w.first().date, to = w.last().date,
            ist = past.sumOf { it.istMinutes }, soll = past.sumOf { it.sollMinutes }, diff = past.sumOf { it.diffMinutes },
            days = past.reversed(),
        )
    }.reversed()
}

enum class BarKind { OK, LOW, ABSENCE, WEEKEND, FUTURE }

fun bar(day: DaySummary, today: LocalDate): BarKind = when {
    day.date > today -> BarKind.FUTURE
    day.creditMinutes > 0 && day.workMinutes == 0 -> BarKind.ABSENCE
    day.sollMinutes == 0 && day.workMinutes == 0 -> BarKind.WEEKEND
    day.istMinutes >= day.sollMinutes -> BarKind.OK
    else -> BarKind.LOW
}

sealed interface Remark {
    data class Holiday(val name: String) : Remark
    data class AbsenceRemark(val kind: AbsenceKind, val scope: Scope, val credited: Boolean) : Remark
    data object Edited : Remark
    /** Work on a day with soll 0 (e.g. Sunday duty). */
    data object ExtraWork : Remark
}

fun remarks(day: DaySummary): List<Remark> = buildList {
    day.holiday?.let { add(Remark.Holiday(it)) }
    day.absences.forEach { add(Remark.AbsenceRemark(it.kind, it.scope, it.credited)) }
    if (day.edited) add(Remark.Edited)
    if (day.sollMinutes == 0 && day.workMinutes > 0) add(Remark.ExtraWork)
}

data class MonthRow(val year: Int, val month: Int, val ist: Int, val soll: Int, val diff: Int)

/** Months of a year view up to today, newest first. */
fun monthRows(p: PeriodSummary, today: LocalDate): List<MonthRow> =
    p.days.filter { it.date <= today }.groupBy { it.date.month.number }.map { (m, days) ->
        MonthRow(days.first().date.year, m, days.sumOf { it.istMinutes }, days.sumOf { it.sollMinutes }, days.sumOf { it.diffMinutes })
    }.sortedByDescending { it.month }

enum class MonthState { REACHED, MISSED, RUNNING_REACHED, RUNNING_MISSED, FUTURE, NO_SOLL }

/** One month of the „Jahr“ box: [ist] and [diff] are null for months still to come; the running month counts up to today. */
data class YearMonth(val month: Int, val ist: Int?, val soll: Int, val diff: Int?, val state: MonthState)

/** All twelve months of a [PeriodKind.YEAR] summary, January first (Bastian, 27.11.2026). */
fun yearMonths(p: PeriodSummary, today: LocalDate): List<YearMonth> {
    val byMonth = p.days.groupBy { it.date.month.number }
    return (1..12).map { m ->
        val days = byMonth[m].orEmpty()
        val first = days.firstOrNull()?.date
        when {
            first == null || first > today -> YearMonth(m, null, days.sumOf { it.sollMinutes }, null, MonthState.FUTURE)
            else -> {
                val running = days.any { it.date >= today }
                val past = days.filter { it.date <= today }
                val ist = past.sumOf { it.istMinutes }
                val soll = past.sumOf { it.sollMinutes }
                val reached = ist >= soll
                val state = when {
                    soll == 0 -> MonthState.NO_SOLL
                    running -> if (reached) MonthState.RUNNING_REACHED else MonthState.RUNNING_MISSED
                    else -> if (reached) MonthState.REACHED else MonthState.MISSED
                }
                YearMonth(m, ist, soll, ist - soll, state)
            }
        }
    }
}

/** One task of a week in the topics review: a series (recurring task) counts as one row with [count] days. */
data class TaskWeekRow(val quest: de.daywork.core.model.EntityId?, val title: String, val count: Int, val plannedMinutes: Int, val spentMinutes: Int)

/**
 * Tasks of the week [monday]..+6 with planned minutes (their from–to, across midnight up to the day's end) and recorded focus
 * minutes (timers clipped to the week, under the topic the time was booked on). Sorted by recorded, then planned time.
 */
fun taskWeekRows(
    quests: de.daywork.core.projection.QuestState, timers: List<de.daywork.core.projection.Timer>, monday: LocalDate,
    zone: kotlinx.datetime.TimeZone, now: kotlin.time.Instant,
): List<TaskWeekRow> {
    val sunday = monday.plus(6, kotlinx.datetime.DateTimeUnit.DAY)
    data class Acc(var title: String, val days: MutableSet<LocalDate> = mutableSetOf(), var planned: Int = 0, var spent: Long = 0)
    val rows = linkedMapOf<Pair<de.daywork.core.model.EntityId?, de.daywork.core.model.EntityId>, Acc>()
    fun key(t: de.daywork.core.projection.Task) = t.recurrence ?: t.id
    for ((date, list) in de.daywork.core.recurrence.Occurrences.tasksBetween(quests, monday, sunday)) for (d in list) {
        val a = rows.getOrPut(d.task.quest to key(d.task)) { Acc(d.task.title) }
        a.days += date
        d.task.time?.let { p ->
            val from = p.start.hour * 60 + p.start.minute
            val to = (p.end.hour * 60 + p.end.minute).let { if (it <= from) 1440 else it }
            a.planned += to - from
        }
    }
    val from = monday.atStartOfDayIn(zone)
    val to = sunday.plus(1, kotlinx.datetime.DateTimeUnit.DAY).atStartOfDayIn(zone)
    for (t in timers) {
        val a0 = maxOf(t.start, from); val b0 = minOf(t.end ?: now, to)
        if (b0 <= a0) continue
        val task = quests.task(t.task) ?: continue
        val a = rows.getOrPut(t.quest to key(task)) { Acc(task.title) }
        a.days += t.start.toLocalDateTime(zone).date
        a.spent += (b0 - a0).inWholeSeconds
    }
    return rows.map { (k, a) -> TaskWeekRow(k.first, a.title, a.days.size, a.planned, (a.spent / 60).toInt()) }
        .filter { it.spentMinutes > 0 || it.plannedMinutes > 0 }
        .sortedWith(compareByDescending<TaskWeekRow> { it.spentMinutes }.thenByDescending { it.plannedMinutes })
}
