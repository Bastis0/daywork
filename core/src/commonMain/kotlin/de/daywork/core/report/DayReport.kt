package de.daywork.core.report

import de.daywork.core.calendar.Holidays
import de.daywork.core.event.FullDay
import de.daywork.core.event.TimeRange
import de.daywork.core.model.Place
import de.daywork.core.model.State
import de.daywork.core.projection.Absence
import de.daywork.core.projection.Projection
import de.daywork.core.projection.ScheduleRule
import kotlin.time.Duration
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant

data class Gap(val from: Instant, val to: Instant)

enum class PauseHint { NONE, BELOW_30_AFTER_6H, BELOW_45_AFTER_9H }

data class DaySummary(
    val date: LocalDate,
    val sollMinutes: Int,
    val workMinutes: Int,
    val creditMinutes: Int,
    /** work + credit */
    val istMinutes: Int,
    /** ist − soll */
    val diffMinutes: Int,
    val firstStart: Instant?,
    /** Null while work is running. */
    val lastEnd: Instant?,
    val gaps: List<Gap>,
    val pauseMinutes: Int,
    val places: Set<Place>,
    val absences: List<Absence>,
    val holiday: String?,
    val pauseHint: PauseHint,
    val hasConflict: Boolean,
    val edited: Boolean,
    /** Overlap, correction conflict or invalid section on this day: the user should look at it. */
    val needsAttention: Boolean,
)

object DayReport {
    private val DEFAULT_RULE = ScheduleRule(LocalDate(1970, 1, 1), listOf(480, 480, 480, 480, 480, 0, 0), State.NW)

    /** Target minutes of [date]: from the rule valid on that date, 0 on public holidays of the rule's state. */
    fun soll(date: LocalDate, schedule: List<ScheduleRule>): Int {
        val rule = rule(date, schedule)
        if (Holidays.isHoliday(date, rule.state)) return 0
        return rule.minutesMonToSun[date.dayOfWeek.isoDayNumber - 1]
    }

    /** German name of the public holiday on [date] (state of the rule valid then), null on other days. */
    fun holiday(date: LocalDate, schedule: List<ScheduleRule>): String? = Holidays.of(date.year, rule(date, schedule).state)[date]

    fun day(p: Projection, date: LocalDate, zone: TimeZone, now: Instant): DaySummary {
        val dayStart = date.atStartOfDayIn(zone)
        val dayEnd = date.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone)

        // Sections touching this day, cut to the day; a running section counts until now.
        val touching = p.sections.filter { s -> s.start < dayEnd && (s.end ?: now) > dayStart && (s.end ?: now) > s.start }
        val clipped = touching.map { maxOf(it.start, dayStart) to minOf(it.end ?: now, dayEnd) }.sortedBy { it.first }

        // Overlapping sections count once.
        val union = union(clipped)
        val work = unionMinutes(union)
        val gaps = union.zipWithNext { x, y -> Gap(x.second, y.first) }
        val pause = gaps.fold(Duration.ZERO) { acc, g -> acc + (g.to - g.from) }.inWholeMinutes.toInt()

        val holiday = holiday(date, p.schedule)
        val soll = soll(date, p.schedule)

        val absences = p.absences.filter { date >= it.fromDate && date <= it.toDate }
        // Credit: a credited whole day gives the day's soll; time ranges count as their union, so
        // overlapping absences (sick during vacation) are never credited twice.
        val credited = absences.filter { it.credited }
        val credit = if (credited.any { it.scope == FullDay }) {
            soll
        } else {
            val ranges = credited.mapNotNull { it.scope as? TimeRange }
                .map { LocalDateTime(date, it.from).toInstant(zone) to LocalDateTime(date, it.to).toInstant(zone) }
            unionMinutes(ranges)
        }

        val conflictIds = p.conflicts.flatMap { it.sections }.toSet()
        val attentionIds = conflictIds + p.correctionConflicts.map { it.section } + p.invalidSections
        val onThisDay = p.sections.filter { s -> s.start < dayEnd && maxOf(s.start, s.end ?: now) >= dayStart }
        val running = touching.any { it.end == null }
        val ist = work + credit
        return DaySummary(
            date = date,
            sollMinutes = soll,
            workMinutes = work,
            creditMinutes = credit,
            istMinutes = ist,
            diffMinutes = ist - soll,
            firstStart = union.firstOrNull()?.first,
            lastEnd = if (running) null else union.lastOrNull()?.second,
            gaps = gaps,
            pauseMinutes = pause,
            places = touching.mapNotNull { it.place }.toSet(),
            absences = absences,
            holiday = holiday,
            pauseHint = when {
                work > 540 && pause < 45 -> PauseHint.BELOW_45_AFTER_9H
                work > 360 && pause < 30 -> PauseHint.BELOW_30_AFTER_6H
                else -> PauseHint.NONE
            },
            hasConflict = touching.any { it.id in conflictIds },
            edited = touching.any { it.edited },
            needsAttention = onThisDay.any { it.id in attentionIds },
        )
    }

    private fun union(ranges: List<Pair<Instant, Instant>>): List<Pair<Instant, Instant>> {
        val result = mutableListOf<Pair<Instant, Instant>>()
        for (r in ranges.filter { it.second > it.first }.sortedBy { it.first }) {
            val last = result.lastOrNull()
            if (last != null && r.first <= last.second) {
                result[result.lastIndex] = last.first to maxOf(last.second, r.second)
            } else {
                result += r
            }
        }
        return result
    }

    /** Whole minutes of the union (exact durations summed, floored at the end). */
    private fun unionMinutes(ranges: List<Pair<Instant, Instant>>): Int =
        union(ranges).fold(Duration.ZERO) { acc, r -> acc + (r.second - r.first) }.inWholeMinutes.toInt()

    private fun rule(date: LocalDate, schedule: List<ScheduleRule>): ScheduleRule =
        schedule.lastOrNull { it.validFrom <= date } ?: DEFAULT_RULE
}
