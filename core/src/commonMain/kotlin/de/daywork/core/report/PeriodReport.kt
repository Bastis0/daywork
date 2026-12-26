package de.daywork.core.report

import de.daywork.core.event.FullDay
import de.daywork.core.event.TimeRange
import de.daywork.core.model.AbsenceKind
import de.daywork.core.projection.Projection
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime

enum class PeriodKind { WEEK, MONTH, YEAR }

data class PeriodSummary(
    val kind: PeriodKind,
    val from: LocalDate,
    val to: LocalDate,
    /** Every day of the period, future days included (for display). */
    val days: List<DaySummary>,
    /** Sums below count only days up to and including today. */
    val istMinutes: Int,
    val sollToDateMinutes: Int,
    val diffToDateMinutes: Int,
    val workMinutes: Int,
    /** Only days with work > 0. */
    val avgWorkPerWorkday: Int,
    /** Whole day 1.0, time range as share of the day's soll; days without soll do not count. Whole period. */
    val absenceDays: Map<AbsenceKind, Double>,
)

object PeriodReport {
    fun of(p: Projection, kind: PeriodKind, anyDate: LocalDate, zone: TimeZone, now: Instant): PeriodSummary {
        val from = when (kind) {
            PeriodKind.WEEK -> anyDate.minus(anyDate.dayOfWeek.isoDayNumber - 1, DateTimeUnit.DAY)
            PeriodKind.MONTH -> LocalDate(anyDate.year, anyDate.month, 1)
            PeriodKind.YEAR -> LocalDate(anyDate.year, 1, 1)
        }
        val next = when (kind) {
            PeriodKind.WEEK -> from.plus(1, DateTimeUnit.WEEK)
            PeriodKind.MONTH -> from.plus(1, DateTimeUnit.MONTH)
            PeriodKind.YEAR -> from.plus(1, DateTimeUnit.YEAR)
        }
        val to = next.minus(1, DateTimeUnit.DAY)
        val today = now.toLocalDateTime(zone).date

        // Only sections touching the period; keeps a year report fast with years of data.
        val periodStart = from.atStartOfDayIn(zone)
        val periodEnd = next.atStartOfDayIn(zone)
        val inPeriod = p.copy(sections = p.sections.filter { it.start < periodEnd && (it.end ?: now) > periodStart })
        val days = generateSequence(from) { it.plus(1, DateTimeUnit.DAY) }.takeWhile { it < next }
            .map { DayReport.day(inPeriod, it, zone, now) }.toList()
        val upToToday = days.filter { it.date <= today }
        val ist = upToToday.sumOf { it.istMinutes }
        val soll = upToToday.sumOf { it.sollMinutes }
        val work = upToToday.sumOf { it.workMinutes }
        val workdays = upToToday.count { it.workMinutes > 0 }

        val absenceDays = mutableMapOf<AbsenceKind, Double>()
        for (day in days) {
            if (day.sollMinutes <= 0) continue
            for (a in day.absences) {
                val share = when (val scope = a.scope) {
                    FullDay -> 1.0
                    is TimeRange -> {
                        val minutes = (scope.to.toSecondOfDay() - scope.from.toSecondOfDay()) / 60
                        (minutes.coerceAtLeast(0).toDouble() / day.sollMinutes).coerceAtMost(1.0)
                    }
                }
                absenceDays[a.kind] = (absenceDays[a.kind] ?: 0.0) + share
            }
        }

        return PeriodSummary(
            kind = kind,
            from = from,
            to = to,
            days = days,
            istMinutes = ist,
            sollToDateMinutes = soll,
            diffToDateMinutes = ist - soll,
            workMinutes = work,
            avgWorkPerWorkday = if (workdays == 0) 0 else work / workdays,
            absenceDays = absenceDays,
        )
    }
}
