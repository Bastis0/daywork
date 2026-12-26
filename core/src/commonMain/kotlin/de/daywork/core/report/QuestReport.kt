package de.daywork.core.report

import de.daywork.core.model.EntityId
import de.daywork.core.projection.Projection
import de.daywork.core.projection.Timer
import kotlin.time.Duration
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus

data class WeekQuestSummary(
    /** Monday to Sunday: minutes per quest (key null = tasks without quest). */
    val days: List<Pair<LocalDate, Map<EntityId?, Int>>>,
    /** Time of tasks with a quest. */
    val questMinutes: Int,
    /** Time of tasks without a quest ("Sonstiges"). */
    val otherMinutes: Int,
    val totalByQuest: Map<EntityId, Int>,
)

/** Work time split into planned (work-quest time inside work sections) and side activities (the rest, spec 5.1). */
data class PlannedSide(val workMinutes: Int, val plannedMinutes: Int, val sideMinutes: Int)

/** Quest numbers; time of each entry is cut at local midnight; a running timer counts until [now]. */
object QuestReport {
    fun dayMinutes(p: Projection, date: LocalDate, zone: TimeZone, now: Instant): Map<EntityId?, Int> {
        val from = date.atStartOfDayIn(zone)
        val to = date.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone)
        return byQuest(p.timers, from, to, now)
    }

    fun weekMinutes(p: Projection, anyDate: LocalDate, zone: TimeZone, now: Instant): WeekQuestSummary {
        val monday = monday(anyDate)
        val days = (0 until 7).map { monday.plus(it, DateTimeUnit.DAY) }.map { it to dayMinutes(p, it, zone, now) }
        val from = monday.atStartOfDayIn(zone)
        val to = monday.plus(7, DateTimeUnit.DAY).atStartOfDayIn(zone)
        val all = byQuest(p.timers, from, to, now)
        @Suppress("UNCHECKED_CAST")
        val withQuest = all.filterKeys { it != null } as Map<EntityId, Int>
        return WeekQuestSummary(days, withQuest.values.sum(), all[null] ?: 0, withQuest)
    }

    fun questTotals(p: Projection, now: Instant): Map<EntityId, Int> {
        val result = mutableMapOf<EntityId, Duration>()
        p.timers.filter { it.quest != null }.forEach { t ->
            val d = (t.end ?: now) - t.start
            if (d.isPositive()) result[t.quest!!] = (result[t.quest] ?: Duration.ZERO) + d
        }
        return result.mapValues { it.value.inWholeMinutes.toInt() }
    }

    /** Minutes of [quest] per ISO week, the last [weeks] weeks up to the week of [today], oldest first. */
    fun sparkline(p: Projection, quest: EntityId, weeks: Int, today: LocalDate, zone: TimeZone, now: Instant): List<Int> {
        val timers = p.timers.filter { it.quest == quest }
        return weekStarts(weeks, today).map { m ->
            val from = m.atStartOfDayIn(zone)
            val to = m.plus(7, DateTimeUnit.DAY).atStartOfDayIn(zone)
            byQuest(timers, from, to, now)[quest] ?: 0
        }
    }

    /** Quest minutes (tasks with a quest) of the last [count] weeks, oldest first, keyed by Monday. */
    fun lastWeeks(p: Projection, count: Int, today: LocalDate, zone: TimeZone, now: Instant): List<Pair<LocalDate, Int>> {
        val timers = p.timers.filter { it.quest != null }
        return weekStarts(count, today).map { m ->
            val from = m.atStartOfDayIn(zone)
            val to = m.plus(7, DateTimeUnit.DAY).atStartOfDayIn(zone)
            m to byQuest(timers, from, to, now).values.sum()
        }
    }

    fun plannedVsSide(p: Projection, from: LocalDate, to: LocalDate, zone: TimeZone, now: Instant): PlannedSide {
        val start = from.atStartOfDayIn(zone)
        val end = to.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone)
        val work = union(p.sections.map { clip(it.start, it.end ?: now, start, end) })
        val planned = union(p.timers.filter { it.quest != null && it.quest in p.workQuests }.map { clip(it.start, it.end ?: now, start, end) })
        val workMin = minutes(work)
        val plannedMin = minOf(workMin, minutes(intersect(work, planned)))
        return PlannedSide(workMin, plannedMin, workMin - plannedMin)
    }

    private fun monday(d: LocalDate) = d.minus(d.dayOfWeek.isoDayNumber - 1, DateTimeUnit.DAY)

    private fun weekStarts(count: Int, today: LocalDate): List<LocalDate> {
        val m = monday(today)
        return (count - 1 downTo 0).map { m.minus(it * 7, DateTimeUnit.DAY) }
    }

    private fun byQuest(timers: List<Timer>, from: Instant, to: Instant, now: Instant): Map<EntityId?, Int> {
        val sums = linkedMapOf<EntityId?, Duration>()
        for (t in timers) {
            val (a, b) = clip(t.start, t.end ?: now, from, to)
            if (b > a) sums[t.quest] = (sums[t.quest] ?: Duration.ZERO) + (b - a)
        }
        return sums.mapValues { it.value.inWholeMinutes.toInt() }.filterValues { it > 0 }
    }

    private fun clip(a: Instant, b: Instant, from: Instant, to: Instant) = maxOf(a, from) to minOf(b, to)

    private fun union(ranges: List<Pair<Instant, Instant>>): List<Pair<Instant, Instant>> {
        val result = mutableListOf<Pair<Instant, Instant>>()
        for (r in ranges.filter { it.second > it.first }.sortedBy { it.first }) {
            val last = result.lastOrNull()
            if (last != null && r.first <= last.second) result[result.lastIndex] = last.first to maxOf(last.second, r.second)
            else result += r
        }
        return result
    }

    /** Intersection of two unions (both sorted, non-overlapping). */
    private fun intersect(x: List<Pair<Instant, Instant>>, y: List<Pair<Instant, Instant>>): List<Pair<Instant, Instant>> {
        val result = mutableListOf<Pair<Instant, Instant>>()
        var i = 0
        var j = 0
        while (i < x.size && j < y.size) {
            val a = maxOf(x[i].first, y[j].first)
            val b = minOf(x[i].second, y[j].second)
            if (b > a) result += a to b
            if (x[i].second < y[j].second) i++ else j++
        }
        return result
    }

    private fun minutes(r: List<Pair<Instant, Instant>>) = r.fold(Duration.ZERO) { acc, p -> acc + (p.second - p.first) }.inWholeMinutes.toInt()
}
