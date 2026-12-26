package de.daywork.core.export

import de.daywork.core.event.FullDay
import de.daywork.core.event.TimeRange
import de.daywork.core.model.AbsenceKind
import de.daywork.core.model.Place
import de.daywork.core.projection.Projection
import de.daywork.core.report.DayReport
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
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

/** Texts of the export in the app's language; [header] has 11 entries. */
data class CsvLabels(
    val header: List<String>, val work: String, val kinds: Map<AbsenceKind, String>, val places: Map<Place, String>,
    val yes: String, val no: String, val overlap: String, val running: String,
)

/** All sections and absences of a period. The duration column holds counted time only: overlaps once, no credit = 0. */
object CsvExport {
    private class Row(val at: Instant, val order: Int, val cells: List<String>)

    fun write(p: Projection, from: LocalDate, to: LocalDate, zone: TimeZone, now: Instant, l: CsvLabels, separator: Char, notes: Boolean): ByteArray {
        val rows = (work(p, from, to, zone, now, l) + absences(p, from, to, zone, l, notes)).sortedWith(compareBy({ it.at }, { it.order }))
        val text = buildString {
            append('﻿')   // Excel recognizes UTF-8
            for (cells in listOf(l.header) + rows.map { it.cells }) append(cells.joinToString(separator.toString()) { quote(it, separator) }).append("\r\n")
        }
        return text.encodeToByteArray()
    }

    private fun work(p: Projection, from: LocalDate, to: LocalDate, zone: TimeZone, now: Instant, l: CsvLabels): List<Row> {
        val periodStart = from.atStartOfDayIn(zone)
        val periodEnd = to.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone)
        var covered: Instant? = null
        return p.sections.sortedBy { it.start }.mapNotNull { s ->
            val start = maxOf(s.start, periodStart)
            val end = minOf(s.end ?: now, periodEnd)
            if (end <= start) return@mapNotNull null
            val before = covered
            val overlaps = before != null && start < before
            val counted = if (overlaps) (end - before!!).coerceAtLeast(Duration.ZERO) else end - start
            covered = if (before == null || end > before) end else before
            val open = s.end == null && now < periodEnd
            val a = start.toLocalDateTime(zone)
            val b = end.toLocalDateTime(zone)
            Row(start, 0, listOf(
                l.work, "${a.date}", time(a.time), if (open) "" else "${b.date}", if (open) "" else time(b.time), duration(counted),
                s.place?.let { l.places[it] }.orEmpty(), "", if (s.edited) l.yes else l.no, "",
                listOfNotNull(l.overlap.takeIf { overlaps }, l.running.takeIf { open }).joinToString(", "),
            ))
        }
    }

    private fun absences(p: Projection, from: LocalDate, to: LocalDate, zone: TimeZone, l: CsvLabels, notes: Boolean): List<Row> =
        generateSequence(from) { it.plus(1, DateTimeUnit.DAY) }.takeWhile { it <= to }.flatMap { day ->
            val all = p.absences.filter { day >= it.fromDate && day <= it.toDate }
                .sortedBy { (it.scope as? TimeRange)?.from ?: LocalTime(0, 0) }
            val fullDay = all.any { it.credited && it.scope == FullDay }   // then nothing else counts
            var fullDayCounted = false
            var covered: Instant? = null
            all.map { a ->
                val range = a.scope as? TimeRange
                val counted = when {
                    !a.credited -> Duration.ZERO
                    range == null -> if (fullDayCounted) Duration.ZERO else DayReport.soll(day, p.schedule).minutes.also { fullDayCounted = true }
                    fullDay -> Duration.ZERO
                    else -> {
                        val s = LocalDateTime(day, range.from).toInstant(zone)
                        val e = LocalDateTime(day, range.to).toInstant(zone)
                        val start = covered?.let { maxOf(it, s) } ?: s
                        covered = covered?.let { maxOf(it, e) } ?: e
                        (e - start).coerceAtLeast(Duration.ZERO)
                    }
                }
                Row(LocalDateTime(day, range?.from ?: LocalTime(0, 0)).toInstant(zone), 1, listOf(
                    l.kinds.getValue(a.kind), "$day", range?.let { time(it.from) }.orEmpty(), "$day", range?.let { time(it.to) }.orEmpty(), duration(counted),
                    "", if (a.credited) l.yes else l.no, "", if (notes) safe(a.note) else "", "",
                ))
            }
        }.toList()

    private fun two(n: Int) = n.toString().padStart(2, '0')
    private fun time(t: LocalTime) = "${two(t.hour)}:${two(t.minute)}:${two(t.second)}"
    private fun duration(d: Duration) = d.inWholeSeconds.let { "${it / 3600}:${two((it / 60 % 60).toInt())}:${two((it % 60).toInt())}" }

    /** Spreadsheets run free text starting with these characters as a formula. */
    private fun safe(note: String) = if (note.firstOrNull() in setOf('=', '+', '-', '@', '\t', '\r')) "'$note" else note

    private fun quote(s: String, separator: Char) =
        if (s.any { it == separator || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
}
