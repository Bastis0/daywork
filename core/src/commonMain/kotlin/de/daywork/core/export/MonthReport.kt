package de.daywork.core.export

import de.daywork.core.event.Scope
import de.daywork.core.model.AbsenceKind
import de.daywork.core.model.Place
import de.daywork.core.projection.Projection
import de.daywork.core.report.DaySummary
import de.daywork.core.report.PeriodKind
import de.daywork.core.report.PeriodReport
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime

sealed interface ReportRemark {
    /** German name as in `Holidays`. */
    data class Holiday(val name: String) : ReportRemark
    data class Absence(val kind: AbsenceKind, val scope: Scope, val credited: Boolean, val note: String) : ReportRemark

    /** A private time entry inside a gap; only on request. */
    data class GapNote(val text: String, val from: LocalTime, val to: LocalTime) : ReportRemark
}

data class ReportRow(
    val date: LocalDate, val places: Set<Place>, val start: LocalTime?,
    /** Null while work runs or without work. */
    val end: LocalTime?,
    /** [end] is midnight at the end of the day. */
    val endsAtMidnight: Boolean,
    val running: Boolean, val future: Boolean,
    val pause: Int, val ist: Int, val soll: Int, val diff: Int, val remarks: List<ReportRemark>,
)

data class ReportWeek(val from: LocalDate, val to: LocalDate, val rows: List<ReportRow>) {
    private val counted get() = rows.filter { !it.future }
    val ist get() = counted.sumOf { it.ist }
    val soll get() = counted.sumOf { it.soll }
    val diff get() = counted.sumOf { it.diff }
}

/** The month as it goes to the employer (spec 8): no pause hints, no conflict or edit markers. Sums up to today. */
data class MonthReport(val month: LocalDate, val weeks: List<ReportWeek>, val ist: Int, val soll: Int, val diff: Int) {
    val rows get() = weeks.flatMap { it.rows }

    companion object {
        fun of(p: Projection, month: LocalDate, zone: TimeZone, now: Instant, gapNotes: Boolean, absenceNotes: Boolean): MonthReport {
            val s = PeriodReport.of(p, PeriodKind.MONTH, month, zone, now)
            val today = now.toLocalDateTime(zone).date
            val notes = if (gapNotes) privateEntries(p, now) else emptyList()
            val rows = s.days.map { row(it, zone, it.date > today, notes, absenceNotes) }
            val weeks = rows.groupBy { it.date.minus(it.date.dayOfWeek.isoDayNumber - 1, DateTimeUnit.DAY) }.values
                .map { ReportWeek(it.first().date, it.last().date, it) }
            return MonthReport(s.from, weeks, s.istMinutes, s.sollToDateMinutes, s.diffToDateMinutes)
        }

        private class Entry(val text: String, val start: Instant, val end: Instant)

        private fun privateEntries(p: Projection, now: Instant): List<Entry> =
            p.timers.filter { it.quest == null || it.quest !in p.workQuests }
                .mapNotNull { t -> p.quests.task(t.task)?.title?.let { Entry(it, t.start, t.end ?: now) } }

        private fun row(d: DaySummary, zone: TimeZone, future: Boolean, notes: List<Entry>, absenceNotes: Boolean): ReportRow {
            fun time(i: Instant) = i.toLocalDateTime(zone).time
            val dayEnd = d.date.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone)
            val gapRemarks = d.gaps.flatMap { g ->
                notes.mapNotNull { n ->
                    val from = maxOf(n.start, g.from)
                    val to = minOf(n.end, g.to)
                    if (to > from) from to ReportRemark.GapNote(n.text, time(from), time(to)) else null
                }
            }.sortedBy { it.first }.map { it.second }
            return ReportRow(
                date = d.date, places = d.places, start = d.firstStart?.let { time(it) }, end = d.lastEnd?.let { time(it) },
                endsAtMidnight = d.lastEnd == dayEnd, running = d.firstStart != null && d.lastEnd == null, future = future,
                pause = d.pauseMinutes, ist = if (future) 0 else d.istMinutes, soll = d.sollMinutes, diff = if (future) 0 else d.diffMinutes,
                remarks = listOfNotNull(d.holiday?.let { ReportRemark.Holiday(it) }) +
                    d.absences.map { ReportRemark.Absence(it.kind, it.scope, it.credited, if (absenceNotes) it.note else "") } + gapRemarks,
            )
        }
    }
}
