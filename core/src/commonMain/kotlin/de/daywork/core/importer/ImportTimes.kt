package de.daywork.core.importer

import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

/** Reads start and end of a row. Null means unreadable; an end before the start is returned as it is. */
internal class ImportTimes(private val m: ImportMapping, private val zone: TimeZone) {
    /** [instant] if the cell names an offset; otherwise the local time is meant in [zone]. */
    private class Moment(val local: LocalDateTime, val instant: Instant? = null)

    /** Time of day; 24:00 is midnight of the next day. */
    private class Clock(val time: LocalTime, val nextDay: Boolean = false)

    class Times(val start: Instant, val end: Instant, val durationMismatch: Boolean,
        /** A whole day without times (DayWork's own export); start and end only hold its date and length. */
        val wholeDay: Boolean = false,
        /** A local time that the clock skips (spring). */
        val skipped: Boolean = false,
    )

    fun read(row: CsvRow): Times? {
        val duration = m.cell(row, Field.DURATION).let { if (it.isEmpty()) null else duration(it) ?: return null }
        val startCell = m.cell(row, Field.START_DATE)
        // A time column beats a time in the date cell (spreadsheets write 00:00 there).
        if (m.creditedColumn != null && m.cell(row, Field.START_TIME).isEmpty() && m.cell(row, Field.END_TIME).isEmpty()) {
            date(startCell)?.let { d ->
                val s = d.atStartOfDayIn(zone)
                return Times(s, s + (duration ?: Duration.ZERO), durationMismatch = false, wholeDay = true)
            }
        }
        val startTimeCell = if (m.columns[Field.START_TIME] == m.columns[Field.START_DATE]) "" else m.cell(row, Field.START_TIME)
        val start: Moment = if (startTimeCell.isEmpty()) moment(startCell) ?: return null
        else at(dateOf(startCell) ?: return null, clockOf(startTimeCell) ?: return null)
        val endTimeCell = m.cell(row, Field.END_TIME)
        val endDateCell = if (m.columns[Field.END_TIME] == m.columns[Field.END_DATE]) "" else m.cell(row, Field.END_DATE)
        val noEnd = endTimeCell.isEmpty() && moment(endDateCell) == null
        if (noEnd) {
            val s = candidates(start).first()
            return Times(s, s + (duration ?: return null), false, skipped = skipped(start))
        }
        val endMoment = moment(endTimeCell)
        val end: Moment = if (endTimeCell.isEmpty()) moment(endDateCell) ?: return null
        else if (endMoment != null && endDateCell.isEmpty() && endMoment.local.year >= FIRST_YEAR) endMoment
        else run {
            val c = clockOf(endTimeCell) ?: return null
            if (endDateCell.isNotEmpty()) at(dateOf(endDateCell) ?: return null, c)
            else {
                val sameDay = at(start.local.date, c)
                // Without an end date an earlier time belongs to the next day.
                if (sameDay.local < start.local) at(start.local.date.plus(1, DateTimeUnit.DAY), c) else sameDay
            }
        }
        // Doubled hour in autumn: take the pair that matches the duration, else the first that runs forward.
        val pairs = candidates(start).flatMap { s -> candidates(end).map { s to it } }
        val (s, e) = pairs.firstOrNull { (s, e) -> duration != null && e - s == duration } ?: pairs.firstOrNull { (s, e) -> e >= s } ?: pairs.first()
        return Times(s, e, duration != null && (e - s - duration).absoluteValue >= 1.minutes, skipped = skipped(start) || skipped(end))
    }

    private fun skipped(x: Moment) = x.instant == null && isSkipped(x.local)

    fun isSkipped(t: LocalDateTime): Boolean = t.toInstant(zone).toLocalDateTime(zone) != t

    fun instant(t: LocalDateTime): Instant = candidates(Moment(t)).first()

    private fun candidates(x: Moment): List<Instant> {
        x.instant?.let { return listOf(it) }
        val first = x.local.toInstant(zone)
        val second = first + 1.hours
        return if (second.toLocalDateTime(zone) == x.local) listOf(first, second) else listOf(first)
    }

    private fun at(d: LocalDate, c: Clock) = Moment(LocalDateTime(if (c.nextDay) d.plus(1, DateTimeUnit.DAY) else d, c.time))

    /** The date of a cell that may carry a time as well. */
    private fun dateOf(cell: String): LocalDate? = date(cell) ?: moment(cell)?.local?.date

    /** The time of a cell that may carry a date as well (Excel: 1899-12-30 08:00). */
    private fun clockOf(cell: String): Clock? = clock(cell) ?: moment(cell)?.let { Clock(it.local.time) }

    private fun moment(cell: String): Moment? {
        if (OFFSET.matches(cell)) return runCatching { Instant.parse(cell.replaceFirst(' ', 'T')) }.getOrNull()?.let { Moment(it.toLocalDateTime(zone), it) }
        val split = DATE_TIME.matchEntire(cell) ?: return null
        return at(date(split.groupValues[1]) ?: return null, clock(split.groupValues[2]) ?: return null)
    }

    private fun date(cell: String): LocalDate? {
        val g = DATE.matchEntire(cell.trim())?.groupValues?.drop(1) ?: return null
        val (y, mo, d) = when {
            g[0].length == 4 -> Triple(g[0], g[1], g[2])
            m.dateOrder == DateOrder.YMD && g[0].length == 2 && g[2].length == 2 -> Triple(g[0], g[1], g[2])
            m.dateOrder == DateOrder.MDY -> Triple(g[2], g[0], g[1])
            else -> Triple(g[2], g[1], g[0])
        }
        val year = when (y.length) { 4 -> y.toInt(); 2 -> 2000 + y.toInt(); else -> return null }
        return runCatching { LocalDate(year, mo.toInt(), d.toInt()) }.getOrNull()
    }

    private fun clock(cell: String): Clock? {
        val g = TIME.matchEntire(cell.trim())?.groupValues ?: return null
        var h = g[1].toInt()
        val min = g[2].ifEmpty { "0" }.toInt()
        val sec = g[3].ifEmpty { "0" }.toInt()
        val half = g[4].lowercase()
        if (half.isNotEmpty()) {
            if (h !in 1..12) return null
            h = h % 12 + if (half == "pm") 12 else 0
        }
        if (h == 24 && min == 0 && sec == 0) return Clock(LocalTime(0, 0), nextDay = true)
        return if (h in 0..23 && min in 0..59 && sec in 0..59) Clock(LocalTime(h, min, sec)) else null
    }

    /** `4:30`, `04:30:00`, `7,5`, `7.5 h` */
    private fun duration(cell: String): Duration? {
        CLOCK_DURATION.matchEntire(cell)?.let { g ->
            val (h, min, sec) = g.destructured
            return h.toInt().hours + min.toInt().minutes + sec.ifEmpty { "0" }.toInt().seconds
        }
        return HOURS.matchEntire(cell)?.let { it.groupValues[1].replace(',', '.').toDouble().hours }
    }

    private companion object {
        /** Earlier years are spreadsheet artefacts. */
        const val FIRST_YEAR = 1950
        val OFFSET = Regex("""\d{4}-\d{2}-\d{2}[T ]\d{2}:\d{2}(:\d{2}(\.\d+)?)?(Z|[+-]\d{2}:?\d{2})""")
        val DATE_TIME = Regex("""(\d{1,4}[./-] ?\d{1,2}[./-] ?\d{2,4})[T ,]+(\d.*)""")
        val DATE = Regex("""(\d{1,4})[./-] ?(\d{1,2})[./-] ?(\d{1,4})""")
        val TIME = Regex("""(\d{1,2})(?:[:.](\d{2}))?(?::(\d{2})(?:\.\d+)?)? ?([AaPp][Mm])?""")
        val CLOCK_DURATION = Regex("""(\d{1,4}):(\d{2})(?::(\d{2}))?""")
        val HOURS = Regex("""(\d{1,4}(?:[.,]\d+)?) ?h?""")
    }
}
