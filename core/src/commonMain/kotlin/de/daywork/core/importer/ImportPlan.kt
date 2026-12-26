package de.daywork.core.importer

import de.daywork.core.event.FullDay
import de.daywork.core.event.Scope
import de.daywork.core.event.TimeRange
import de.daywork.core.event.WorkStarted
import de.daywork.core.event.WorkStopped
import de.daywork.core.model.AbsenceKind
import de.daywork.core.model.EntityId
import de.daywork.core.projection.Absence
import de.daywork.core.projection.Projection
import de.daywork.core.report.DayReport
import de.daywork.core.sync.sha256Hex
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime

/** [blocking] issues need the user's decision; [acceptable] ones may be taken over as they are. */
enum class Issue(val blocking: Boolean, val acceptable: Boolean = true) {
    UNREADABLE(true, false),
    /** The clock skips this time (change to summer time). */
    SKIPPED_TIME(true, false),
    FUTURE(true, false), ZERO(true, false), ABSENCE_OVER_MIDNIGHT(true, false),
    LONG(true), OVERLAP_FILE(true), OVERLAP_EXISTING(true), HOLIDAY_UNCLEAR(true),
    /** Another absence at the same time of that day, in the file or in DayWork. */
    OVERLAP_ABSENCE(true),
    /** The same times were in DayWork already and have been cancelled or corrected there. */
    KNOWN_CHANGED(true),
    /** The row was imported before, but read with other times (e.g. another date order or zone). */
    KNOWN_OTHER_TIMES(false),
    MIDNIGHT(false), DURATION_MISMATCH(false), ABSENCE_WITHOUT_SOLL(false), PUBLIC_HOLIDAY(false),
}

/** The user's choice for one row. */
sealed interface Decision {
    /** Take the row as it is in spite of [issues]; an issue that appears later is asked again. */
    data class Accept(val issues: Set<Issue>) : Decision
    data object Skip : Decision

    /** Times are local in the mapping's zone. */
    data class Edit(val start: LocalDateTime, val end: LocalDateTime, val target: Target, val accepted: Set<Issue> = emptySet()) : Decision
}

enum class Outcome { IMPORT, DUPLICATE, SKIP, OPEN }

data class ImportItem(
    /** Id of the section or absence the row becomes; depends on the original cells only. */
    val key: EntityId,
    val row: CsvRow,
    val start: Instant?,
    val end: Instant?,
    val target: Target,
    /** Day and extent of an absence; null for work. */
    val date: LocalDate?,
    val scope: Scope?,
    val issues: Set<Issue>,
    val outcome: Outcome,
    /** From DayWork's own export; null: the app's default. */
    val credited: Boolean? = null,
)

data class YearSum(val year: Int, val work: Duration, val absence: Map<AbsenceKind, Duration>, val entries: Int)

data class ImportPlan(val items: List<ImportItem>, val zone: TimeZone) {
    val open: Int get() = count(Outcome.OPEN)
    fun count(o: Outcome): Int = items.count { it.outcome == o }

    /** Hours to import per year; an entry over New Year's Eve is split, but counted once where it starts. */
    fun sums(): List<YearSum> {
        data class Part(val year: Int, val length: Duration, val target: Target, val first: Boolean)
        val parts = items.filter { it.outcome == Outcome.IMPORT }.flatMap { i ->
            val year = i.start!!.toLocalDateTime(zone).year
            (year..i.end!!.toLocalDateTime(zone).year).map { y ->
                val from = maxOf(i.start, LocalDate(y, 1, 1).atStartOfDayIn(zone))
                val to = minOf(i.end, LocalDate(y + 1, 1, 1).atStartOfDayIn(zone))
                Part(y, to - from, i.target, y == year)
            }.filter { it.length > Duration.ZERO }
        }
        fun sum(l: List<Part>) = l.fold(Duration.ZERO) { acc, x -> acc + x.length }
        return parts.groupBy { it.year }.map { (year, all) ->
            YearSum(
                year, sum(all.filter { it.target == Target.Work }),
                all.filter { it.target is Target.Absence }.groupBy { (it.target as Target.Absence).kind }.mapValues { sum(it.value) },
                all.count { it.first },
            )
        }.sortedBy { it.year }
    }
}

/** Turns rows, mapping and decisions into items. Pure: called again after every decision. */
object ImportPlanner {
    private val LONG_LIMIT = 12.hours

    private class Draft(
        val key: EntityId, val row: CsvRow, val decision: Decision?,
        val start: Instant?, val end: Instant?, val target: Target, val date: LocalDate?, val scope: Scope?,
        val issues: MutableSet<Issue>, val duplicate: Boolean, val skip: Boolean,
    ) {
        /** Takes part in the overlap check. */
        val isWork get() = !skip && !duplicate && target == Target.Work && start != null && end != null && end > start
    }

    fun plan(t: List<CsvTable>, m: ImportMapping, decisions: Map<EntityId, Decision>, p: Projection, now: Instant): ImportPlan {
        val zone = TimeZone.of(m.zoneId)
        val times = ImportTimes(m, zone)
        val known = Known(p)
        val seen = mutableSetOf<EntityId>()
        val drafts = t.flatMap { it.rows }.map { row ->
            val read = times.read(row)
            var key = key(m, row)
            // Unreadable rows may be different entries that only look alike: each gets its own key and decision.
            if (read == null || read.end < read.start) key = generateSequence(1) { it + 1 }.map { if (it == 1) key else EntityId("${key.value}-$it") }.first { it !in seen }
            draft(key, row, read, decisions[key], m, times, zone, p, now, known, firstInFile = seen.add(key))
        }
        markOverlaps(drafts, p, now)
        markAbsenceOverlaps(drafts, p)
        return ImportPlan(drafts.map { d ->
            ImportItem(d.key, d.row, d.start, d.end, d.target, d.date, d.scope, d.issues.toSet(), outcome(d), m.credited(d.row))
        }, zone)
    }

    /** What is in DayWork already, cancelled entries included. */
    private class Known(p: Projection) {
        val ids: Set<EntityId> = (p.sections + p.voided).flatMap { s -> s.history.mapNotNull { (it.payload as? WorkStarted)?.section } }.toSet() +
            p.absences.map { it.id } + p.voidedAbsences.map { it.id }
        val times: Set<Pair<Instant, Instant?>> = p.sections.map { it.start to it.end }.toSet()
        /** Start and first end as recorded originally, by section id (members of merged sections included). */
        val originals: Map<EntityId, Pair<Instant, Instant?>> = (p.sections + p.voided).flatMap { s ->
            val ends = s.history.mapNotNull { it.payload as? WorkStopped }.asReversed().associate { it.section to it.end }
            s.history.mapNotNull { it.payload as? WorkStarted }.asReversed().map { it.section to (it.start to ends[it.section]) }
        }.toMap()
        /** Times that were recorded once but do not count like that any more. */
        val changed: Set<Pair<Instant, Instant?>> = (originals.values.toSet() + p.voided.map { it.start to it.end }) - times
        val absences = p.absences
        val voidedAbsences = p.voidedAbsences

        fun same(all: List<Absence>, kind: AbsenceKind, date: LocalDate, scope: Scope) =
            all.any { it.kind == kind && date >= it.fromDate && date <= it.toDate && it.scope == scope }
    }

    private fun draft(
        key: EntityId, row: CsvRow, read: ImportTimes.Times?, decision: Decision?, m: ImportMapping, times: ImportTimes, zone: TimeZone, p: Projection, now: Instant,
        known: Known, firstInFile: Boolean,
    ): Draft {
        val issues = mutableSetOf<Issue>()
        val edit = decision as? Decision.Edit
        // An unchanged time keeps its instant (seconds, doubled hour in autumn).
        fun edited(t: LocalDateTime, original: Instant?) = original?.takeIf { it.toLocalDateTime(zone) == t } ?: times.instant(t)
        var target = edit?.target ?: m.target(row)
        val wholeDay = edit == null && read?.wholeDay == true
        // Only an absence can be a day without times.
        val unusable = wholeDay && target !is Target.Absence
        val start = if (edit != null) edited(edit.start, read?.start) else read?.start.takeUnless { unusable }
        val end = if (edit != null) edited(edit.end, read?.end) else read?.end.takeUnless { unusable }
        var date: LocalDate? = null
        var scope: Scope? = null
        var skip = decision == Decision.Skip || target == Target.Skip
        val skipped = if (edit != null) times.isSkipped(edit.start) || times.isSkipped(edit.end) else read?.skipped == true
        if (skipped) {
            issues += Issue.SKIPPED_TIME
        } else if (start == null || end == null || end < start) {
            issues += Issue.UNREADABLE
        } else {
            val from = start.toLocalDateTime(zone)
            val to = end.toLocalDateTime(zone)
            val overMidnight = to.date > from.date && to != LocalDateTime(from.date.plus(1, DateTimeUnit.DAY), LocalTime(0, 0))
            // A whole day may be planned ahead or (weekend, not credited) count nothing.
            if (end == start && !wholeDay) issues += Issue.ZERO
            if (end > now && !wholeDay) issues += Issue.FUTURE
            if (end - start > LONG_LIMIT) issues += Issue.LONG
            if (edit == null && read?.durationMismatch == true) issues += Issue.DURATION_MISMATCH
            if (target == Target.Holiday) {
                if (DayReport.holiday(from.date, p.schedule) != null) {
                    issues += Issue.PUBLIC_HOLIDAY
                    skip = true
                } else {
                    issues += Issue.HOLIDAY_UNCLEAR
                    target = Target.Absence(AbsenceKind.VACATION)
                }
            }
            if (target is Target.Absence) {
                date = from.date
                val soll = DayReport.soll(from.date, p.schedule)
                if (soll == 0) issues += Issue.ABSENCE_WITHOUT_SOLL
                scope = when {
                    wholeDay -> FullDay
                    // Started and stopped by hand: seconds around the soll are still the whole day.
                soll > 0 && (end - start - soll.minutes).absoluteValue < 1.minutes && !overMidnight -> FullDay
                    to.date == from.date && end > start && to.time > from.time -> TimeRange(from.time, to.time)
                    else -> null
                }
                if (scope == null && end > start) issues += Issue.ABSENCE_OVER_MIDNIGHT
            } else if (overMidnight) issues += Issue.MIDNIGHT
        }
        val kind = (target as? Target.Absence)?.kind
        val duplicate = !firstInFile || key in known.ids || when {
            kind != null -> date != null && scope != null && known.same(known.absences, kind, date, scope)
            target == Target.Work -> start != null && (start to end) in known.times
            else -> false
        }
        if (!duplicate && !skip) {
            if (kind != null && date != null && scope != null && known.same(known.voidedAbsences, kind, date, scope)) issues += Issue.KNOWN_CHANGED
            if (target == Target.Work && start != null && (start to end) in known.changed) issues += Issue.KNOWN_CHANGED
        }
        if (duplicate && read != null) {
            val other = known.originals[key]?.let { it != (read.start to read.end) }
                ?: known.absences.firstOrNull { it.id == key }?.let { a -> read.start.toLocalDateTime(zone).date.let { it < a.fromDate || it > a.toDate } }
            if (other == true) issues += Issue.KNOWN_OTHER_TIMES
        }
        return Draft(key, row, decision, start, end, target, date, scope, issues, duplicate, skip)
    }

    private fun outcome(d: Draft): Outcome {
        val blocking = d.issues.filter { it.blocking }
        val accepted = when (val x = d.decision) {
            is Decision.Accept -> x.issues
            is Decision.Edit -> x.accepted
            else -> emptySet()
        }
        return when {
            d.duplicate -> Outcome.DUPLICATE
            d.skip -> Outcome.SKIP
            blocking.isEmpty() -> Outcome.IMPORT
            blocking.all { it.acceptable && it in accepted } -> Outcome.IMPORT
            else -> Outcome.OPEN
        }
    }

    private fun markOverlaps(drafts: List<Draft>, p: Projection, now: Instant) {
        val rows = drafts.filter { it.isWork }.sortedBy { it.start!! }
        var maxEnd: Instant? = null
        rows.forEachIndexed { i, d ->
            val overlapsEarlier = maxEnd.let { it != null && d.start!! < it }
            val overlapsNext = i + 1 < rows.size && rows[i + 1].start!! < d.end!!
            if (overlapsEarlier || overlapsNext) d.issues += Issue.OVERLAP_FILE
            maxEnd = maxEnd.let { if (it == null || d.end!! > it) d.end else it }
        }
        // Existing sections by start with the latest end so far: an overlap exists if one that starts before the row's
        // end reaches beyond the row's start.
        val sections = p.sections.map { it.start to (it.end ?: now) }.filter { it.second > it.first }.sortedBy { it.first }
        if (sections.isEmpty()) return
        val ends = sections.runningFold(sections.first().second) { acc, s -> maxOf(acc, s.second) }.drop(1)
        for (d in rows) {
            val before = sections.binarySearch { if (it.first < d.end!!) -1 else 1 }.let { -(it + 1) }   // sections starting before the end
            if (before > 0 && ends[before - 1] > d.start!!) d.issues += Issue.OVERLAP_EXISTING
        }
    }

    private fun meet(a: Scope, b: Scope) = a !is TimeRange || b !is TimeRange || (a.from < b.to && b.from < a.to)

    private fun markAbsenceOverlaps(drafts: List<Draft>, p: Projection) {
        val byDay = drafts.filter { !it.skip && !it.duplicate && it.scope != null && it.date != null }.groupBy { it.date!! }
        for ((day, rows) in byDay) {
            val existing = p.absences.filter { day >= it.fromDate && day <= it.toDate }
            for (d in rows) {
                if (existing.any { meet(it.scope, d.scope!!) } || rows.any { it !== d && meet(it.scope!!, d.scope!!) }) d.issues += Issue.OVERLAP_ABSENCE
            }
        }
    }

    private val KEY_FIELDS = Field.entries

    private fun key(m: ImportMapping, row: CsvRow): EntityId =
        EntityId("imp-" + sha256Hex(KEY_FIELDS.joinToString("\u001F") { m.cell(row, it) }.encodeToByteArray()).take(32))
}
