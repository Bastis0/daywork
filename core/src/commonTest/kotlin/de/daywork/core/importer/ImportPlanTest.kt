package de.daywork.core.importer

import de.daywork.core.command.TestLog
import de.daywork.core.event.AbsenceSet
import de.daywork.core.event.AbsenceVoided
import de.daywork.core.event.FullDay
import de.daywork.core.event.TimeRange
import de.daywork.core.event.WorkStarted
import de.daywork.core.event.WorkStopped
import de.daywork.core.event.WorkVoided
import de.daywork.core.model.AbsenceKind
import de.daywork.core.model.EntityId
import de.daywork.core.projection.Projection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime

const val TOGGL_HEADER = "User,Email,Client,Project,Task,Description,Billable,Start date,Start time,End date,End time,Duration,Tags"

/** Invented row in the Toggl layout. */
fun togglRow(start: String, end: String, duration: String, project: String = "Arbeit", tags: String = "Taegliche Arbeit", description: String = ""): String {
    val (sd, st) = start.split(' ')
    val (ed, et) = end.split(' ')
    return "\"Max\",\"max@example.com\",\"\",\"$project\",\"\",\"$description\",\"No\",\"$sd\",\"$st\",\"$ed\",\"$et\",\"$duration\",\"$tags\""
}

fun togglTable(vararg rows: String) = Csv.read("toggl.csv", (listOf(TOGGL_HEADER) + rows).joinToString("\n").encodeToByteArray())

class ImportPlanTest {
    private val now = Instant.parse("2026-11-24T10:00:00Z")
    private val mapping = ImportMappings.detect(togglTable(), "Europe/Berlin")
    private fun plan(t: CsvTable, d: Map<EntityId, Decision> = emptyMap(), p: Projection = Projection.EMPTY, m: ImportMapping = mapping) =
        ImportPlanner.plan(listOf(t), m, d, p, now)
    private fun one(row: String, d: Decision? = null, p: Projection = Projection.EMPTY): ImportItem {
        val t = togglTable(row)
        val key = plan(t).items.single().key
        return plan(t, if (d == null) emptyMap() else mapOf(key to d), p).items.single()
    }
    private val acceptAll = Decision.Accept(Issue.entries.toSet())
    private fun work(start: String, end: String, duration: String) = togglRow(start, end, duration)
    private val ImportItem.length: Duration get() = end!! - start!!

    // ---- reading times ----

    @Test
    fun plainWorkRow() {
        val i = one(work("2024-02-13 08:00:00", "2024-02-13 12:00:00", "04:00:00"))
        assertEquals(Instant.parse("2024-02-13T07:00:00Z"), i.start)
        assertEquals(Instant.parse("2024-02-13T11:00:00Z"), i.end)
        assertEquals(Target.Work, i.target)
        assertEquals(emptySet(), i.issues)
        assertEquals(Outcome.IMPORT, i.outcome)
        assertTrue(Regex("imp-[0-9a-f]{32}").matches(i.key.value))
    }

    @Test
    fun secondsAreKept() =
        assertEquals(4.hours + 33.seconds, one(work("2024-07-01 08:00:01", "2024-07-01 12:00:34", "04:00:33")).length)

    private fun general(header: String, row: String): ImportItem {
        val t = Csv.read("g.csv", "$header\n$row".encodeToByteArray())
        return plan(t, m = ImportMappings.detect(t, "Europe/Berlin")).items.single()
    }

    @Test
    fun endDateMissingMeansNextDayIfEarlier() {
        val i = general("Datum;Beginn;Ende", "13.02.2024;22:00;1:30")
        assertEquals(3.5.hours, i.length)
        assertEquals(setOf(Issue.MIDNIGHT), i.issues)
        assertEquals(4.hours, general("Datum;Beginn;Ende", "13.02.24;8;12 Uhr".replace(" Uhr", "")).length)
        assertEquals(2.hours, general("Datum;Beginn;Ende", "13.02.2024;22:00;24:00").length)
        assertEquals(emptySet(), general("Datum;Beginn;Ende", "13.02.2024;22:00;24:00").issues)   // ends at midnight, touches no second day
    }

    @Test
    fun durationInsteadOfEnd() {
        assertEquals(4.5.hours, general("Datum;Beginn;Dauer", "13.02.2024;8:00;4:30").length)
        assertEquals(7.5.hours, general("Datum;Beginn;Dauer", "13.02.2024;8:00;7,5").length)
        assertEquals(7.5.hours, general("Datum;Beginn;Dauer", "13.02.2024;8:00;7.5 h").length)
    }

    @Test
    fun dateTimeInOneCellAndAmPm() {
        assertEquals(4.hours, general("Start;Dauer", "2024-02-13 08:00;4:00").length)
        assertEquals(Instant.parse("2024-02-13T08:00:00Z"), general("Start;Dauer", "2024-02-13T08:00:00Z;4:00").start)
        assertEquals(Instant.parse("2024-02-13T07:00:00Z"), general("Start;Dauer", "2024-02-13T08:00:00+01:00;4:00").start)
        assertEquals(5.hours, general("Date,Start time,End time", "02/13/2024,8:30 AM,1:30 PM").length)
        assertEquals(1.hours, general("Date,Start time,End time", "02/13/2024,12:00 am,1:00 am").length)
    }

    @Test
    fun dstSpringAndAutumn() {
        val autumn = one(work("2024-10-27 01:00:00", "2024-10-27 04:00:00", "04:00:00"))
        assertEquals(4.hours, autumn.length)
        assertEquals(emptySet(), autumn.issues)
        assertEquals(1.5.hours, one(work("2024-10-27 01:00:00", "2024-10-27 02:30:00", "01:30:00")).length)
        assertEquals(2.5.hours, one(work("2024-10-27 01:00:00", "2024-10-27 02:30:00", "02:30:00")).length)
        assertEquals(0.5.hours, one(work("2024-10-27 02:40:00", "2024-10-27 02:10:00", "00:30:00")).length)
        assertEquals(2.5.hours, one(work("2024-10-27 02:30:00", "2024-10-27 04:00:00", "02:30:00")).length)
        assertEquals(1.5.hours, one(work("2024-10-27 02:30:00", "2024-10-27 04:00:00", "01:30:00")).length)
        val spring = one(work("2024-03-31 01:00:00", "2024-03-31 04:00:00", "02:00:00"))
        assertEquals(2.hours, spring.length)
        assertEquals(emptySet(), spring.issues)
    }

    @Test
    fun durationMismatchIsShown() {
        val i = one(work("2024-02-13 08:00:00", "2024-02-13 12:00:00", "03:00:00"))
        assertEquals(setOf(Issue.DURATION_MISMATCH), i.issues)
        assertEquals(4.hours, i.length)
        assertEquals(Outcome.IMPORT, i.outcome)
    }

    // ---- issues and decisions ----

    @Test
    fun over12hNeedsDecision() {
        assertEquals(Outcome.IMPORT, one(work("2024-02-13 08:00:00", "2024-02-13 20:00:00", "12:00:00")).outcome)
        val row = work("2024-02-13 08:00:00", "2024-02-13 20:00:01", "12:00:01")
        assertEquals(Outcome.OPEN, one(row).outcome)
        assertEquals(setOf(Issue.LONG), one(row).issues)
        assertEquals(Outcome.IMPORT, one(row, acceptAll).outcome)
        assertEquals(setOf(Issue.LONG), one(row, acceptAll).issues)
        assertEquals(Outcome.SKIP, one(row, Decision.Skip).outcome)
    }

    @Test
    fun forgottenStop() {
        val t = togglTable(
            work("2024-11-25 08:00:00", "2024-11-26 14:00:00", "30:00:00"),
            work("2024-11-25 13:00:00", "2024-11-26 15:30:00", "26:30:00"),
        )
        val p = plan(t)
        assertEquals(2, p.open)
        assertTrue(p.items.all { Issue.LONG in it.issues && Issue.OVERLAP_FILE in it.issues })
        fun ldt(s: String) = LocalDateTime.parse(s)
        val edits = mapOf(
            p.items[0].key to Decision.Edit(ldt("2024-11-25T08:00"), ldt("2024-11-25T12:00"), Target.Work),
            p.items[1].key to Decision.Edit(ldt("2024-11-25T13:00"), ldt("2024-11-25T17:00"), Target.Work),
        )
        val fixed = plan(t, edits)
        assertEquals(p.items.map { it.key }, fixed.items.map { it.key })
        assertTrue(fixed.items.all { it.outcome == Outcome.IMPORT && it.issues.isEmpty() && it.length == 4.hours })
        // skipping one resolves the overlap of the other, its length still needs a decision
        val one = plan(t, mapOf(p.items[1].key to Decision.Skip))
        assertEquals(setOf(Issue.LONG, Issue.MIDNIGHT), one.items[0].issues)
    }

    @Test
    fun zeroDuration() {
        val row = work("2024-02-13 08:00:00", "2024-02-13 08:00:00", "00:00:00")
        assertEquals(setOf(Issue.ZERO), one(row).issues)
        assertEquals(Outcome.OPEN, one(row, acceptAll).outcome)
        assertEquals(Outcome.SKIP, one(row, Decision.Skip).outcome)
    }

    @Test
    fun futureEnd() {
        val row = work("2026-11-24 10:30:00", "2026-11-24 11:00:01", "00:30:01")
        assertEquals(setOf(Issue.FUTURE), one(row).issues)
        assertEquals(Outcome.OPEN, one(row, acceptAll).outcome)
    }

    @Test
    fun midnightIsInfoOnly() {
        val i = one(work("2022-08-03 22:00:00", "2022-08-04 01:00:00", "03:00:00"))
        assertEquals(setOf(Issue.MIDNIGHT), i.issues)
        assertEquals(Outcome.IMPORT, i.outcome)
    }

    @Test
    fun unreadableRowIsKeptWithLine() {
        val t = togglTable(
            work("2024-02-13 08:00:00", "2024-02-13 09:00:00", "01:00:00"),
            work("2024-02-31 08:00:00", "2024-02-31 09:00:00", "01:00:00"),   // no such day
            work("2024-02-14 08:00:00", "2024-02-13 09:00:00", "01:00:00"),   // ends before it starts
            "\"Max\",\"\",\"\",\"\",\"\",\"\",\"\",\"2024-02-15\",\"08:00:00\",\"\",\"\",\"\",\"\"",   // still running
        )
        val p = plan(t)
        assertEquals(listOf(Outcome.IMPORT, Outcome.OPEN, Outcome.OPEN, Outcome.OPEN), p.items.map { it.outcome })
        assertTrue(p.items.drop(1).all { it.issues == setOf(Issue.UNREADABLE) })
        assertEquals(3, p.items[1].row.line)
        val edit = Decision.Edit(LocalDateTime.parse("2024-02-15T08:00"), LocalDateTime.parse("2024-02-15T09:00"), Target.Work)
        assertEquals(Outcome.IMPORT, plan(t, mapOf(p.items[3].key to edit)).items[3].outcome)
        assertEquals(Outcome.OPEN, plan(t, mapOf(p.items[3].key to acceptAll)).items[3].outcome)
    }

    @Test
    fun editIsCheckedAgain() {
        val row = work("2024-02-13 08:00:00", "2024-02-14 14:00:00", "30:00:00")
        fun edit(s: String, e: String, t: Target = Target.Work) = Decision.Edit(LocalDateTime.parse(s), LocalDateTime.parse(e), t)
        assertEquals(Outcome.OPEN, one(row, edit("2024-02-13T06:00", "2024-02-13T20:00")).outcome)            // still long: asked again
        assertEquals(Outcome.IMPORT, one(row, edit("2024-02-13T06:00", "2024-02-13T20:00").copy(accepted = setOf(Issue.LONG))).outcome)
        assertEquals(Outcome.OPEN, one(row, edit("2024-02-13T08:00", "2024-02-13T08:00")).outcome)
        assertEquals(Outcome.OPEN, one(row, edit("2024-02-13T09:00", "2024-02-13T08:00")).outcome)
        assertEquals(Outcome.OPEN, one(row, edit("2027-02-13T08:00", "2027-02-13T09:00")).outcome)
        assertEquals(Outcome.OPEN, one(row, edit("2024-02-13T22:00", "2024-02-14T02:00", Target.Absence(AbsenceKind.SICK))).outcome)
        assertEquals(Outcome.SKIP, one(row, edit("2024-02-13T08:00", "2024-02-13T09:00", Target.Skip)).outcome)
    }

    // ---- absences ----

    private fun sick(start: String, end: String, duration: String, tags: String = "", project: String = "Krank") = togglRow(start, end, duration, project, tags)

    @Test
    fun sick8hIsFullDay() {
        val i = one(sick("2024-02-13 08:00:00", "2024-02-13 16:00:00", "08:00:00"))
        assertEquals(Target.Absence(AbsenceKind.SICK), i.target)
        assertEquals(FullDay, i.scope)
        assertEquals(Outcome.IMPORT, i.outcome)
        assertEquals(FullDay, one(sick("2024-02-13 16:00:00", "2024-02-14 00:00:00", "08:00:00")).scope)
    }

    @Test
    fun fullDayToleratesSeconds() {
        assertEquals(FullDay, one(sick("2024-03-14 08:00:20", "2024-03-14 15:59:40", "07:59:20", tags = "Kindkrank")).scope)
        assertEquals(FullDay, one(sick("2024-02-13 08:00:00", "2024-02-13 16:00:02", "08:00:02")).scope)
        assertTrue(one(sick("2024-02-13 08:00:00", "2024-02-13 15:59:00", "07:59:00")).scope is TimeRange)
        assertTrue(one(sick("2024-02-13 08:00:00", "2024-02-13 16:01:00", "08:01:00")).scope is TimeRange)
    }

    @Test
    fun sick3h30IsTimeRange() =
        assertEquals(TimeRange(LocalTime(8, 0), LocalTime(11, 30)), one(sick("2024-02-13 08:00:00", "2024-02-13 11:30:00", "03:30:00")).scope)

    @Test
    fun absenceOverMidnightNeedsDecision() =
        assertEquals(setOf(Issue.ABSENCE_OVER_MIDNIGHT), one(sick("2024-02-13 22:00:00", "2024-02-14 02:00:00", "04:00:00")).issues)

    @Test
    fun sickOnSundayHasInfo() {
        val i = one(sick("2024-02-11 08:00:00", "2024-02-11 16:00:00", "08:00:00"))
        assertEquals(setOf(Issue.ABSENCE_WITHOUT_SOLL), i.issues)
        assertEquals(TimeRange(LocalTime(8, 0), LocalTime(16, 0)), i.scope)
        assertEquals(Outcome.IMPORT, i.outcome)
    }

    @Test
    fun kindkrankTagBeatsProjectKrank() =
        assertEquals(Target.Absence(AbsenceKind.CHILD_SICK), one(sick("2024-03-14 08:00:00", "2024-03-14 16:00:00", "08:00:00", tags = "Kindkrank")).target)

    @Test
    fun absenceDoesNotOverlapWork() {
        val p = plan(togglTable(sick("2024-02-13 08:00:00", "2024-02-13 16:00:00", "08:00:00"), work("2024-02-13 10:00:00", "2024-02-13 11:00:00", "01:00:00")))
        assertEquals(2, p.count(Outcome.IMPORT))
    }

    @Test
    fun holidayOnPublicHolidaySkipped() {
        val i = one(togglRow("2024-05-01 08:00:00", "2024-05-01 16:00:00", "08:00:00", description = "#Feiertag"))
        assertEquals(Outcome.SKIP, i.outcome)
        assertEquals(setOf(Issue.PUBLIC_HOLIDAY), i.issues)
    }

    @Test
    fun holidayElsewhereUnclear() {
        val row = togglRow("2024-05-31 08:00:00", "2024-05-31 12:00:00", "04:00:00", description = "#Feiertag")
        val i = one(row)
        assertEquals(Outcome.OPEN, i.outcome)
        assertEquals(setOf(Issue.HOLIDAY_UNCLEAR), i.issues)
        assertEquals(Target.Absence(AbsenceKind.VACATION), i.target)
        assertEquals(Outcome.IMPORT, one(row, acceptAll).outcome)
        assertEquals(TimeRange(LocalTime(8, 0), LocalTime(12, 0)), one(row, acceptAll).scope)
    }

    @Test
    fun hashAndAtDescriptionsAreWork() {
        for (d in listOf("#", "@")) assertEquals(Target.Work, one(togglRow("2024-02-13 08:00:00", "2024-02-13 09:00:00", "01:00:00", description = d)).target)
    }

    // ---- duplicates and overlaps with existing data ----

    private val workRow = work("2024-02-13 08:00:00", "2024-02-13 12:00:00", "04:00:00")
    private val at = Instant.parse("2026-11-24T09:00:00Z")
    private fun i(s: String) = Instant.parse(s)

    @Test
    fun reimportIsAllDuplicates() {
        val sickRow = sick("2024-02-14 08:00:00", "2024-02-14 16:00:00", "08:00:00")
        val t = togglTable(workRow, sickRow)
        val first = plan(t)
        val log = TestLog().add(listOf(
            WorkStarted(first.items[0].key, first.items[0].start!!, null), WorkStopped(first.items[0].key, first.items[0].end!!),
            AbsenceSet(first.items[1].key, AbsenceKind.SICK, LocalDate(2024, 2, 14), LocalDate(2024, 2, 14), FullDay, true),
        ), at)
        assertEquals(2, plan(t, p = log.projection).count(Outcome.DUPLICATE))
        log.add(listOf(WorkVoided(first.items[0].key), AbsenceVoided(first.items[1].key)), at + 1.minutes)
        val again = plan(t, mapOf(first.items[0].key to acceptAll), log.projection)
        assertEquals(2, again.count(Outcome.DUPLICATE))
    }

    @Test
    fun sameTimesEnteredByHandAreDuplicates() {
        val log = TestLog().add(listOf(
            WorkStarted(EntityId("w"), i("2024-02-13T07:00:00Z"), null), WorkStopped(EntityId("w"), i("2024-02-13T11:00:00Z")),
            AbsenceSet(EntityId("a"), AbsenceKind.SICK, LocalDate(2024, 2, 14), LocalDate(2024, 2, 14), FullDay, true),
        ), at)
        val p = plan(togglTable(workRow, sick("2024-02-14 08:00:00", "2024-02-14 16:00:00", "08:00:00")), p = log.projection)
        assertEquals(2, p.count(Outcome.DUPLICATE))
    }

    @Test
    fun identicalRowsInFileOnce() {
        val p = plan(togglTable(workRow, workRow))
        assertEquals(listOf(Outcome.IMPORT, Outcome.DUPLICATE), p.items.map { it.outcome })
        assertEquals(emptySet(), p.items[0].issues)
    }

    @Test
    fun overlapWithExistingSectionNeedsDecision() {
        val log = TestLog().add(listOf(WorkStarted(EntityId("w"), i("2024-02-13T10:59:59Z"), null), WorkStopped(EntityId("w"), i("2024-02-13T13:00:00Z"))), at)
        val item = one(workRow, p = log.projection)
        assertEquals(setOf(Issue.OVERLAP_EXISTING), item.issues)
        assertEquals(Outcome.OPEN, item.outcome)
        assertEquals(Outcome.IMPORT, one(workRow, acceptAll, log.projection).outcome)
        val running = TestLog().add(WorkStarted(EntityId("r"), i("2026-11-24T07:00:00Z"), null), at)
        assertEquals(setOf(Issue.OVERLAP_EXISTING), one(work("2026-11-24 09:00:00", "2026-11-24 10:00:00", "01:00:00"), p = running.projection).issues)
    }

    @Test
    fun longSectionBeforeManyShortOnesIsFound() {
        val log = TestLog().add(listOf(
            WorkStarted(EntityId("long"), i("2024-02-13T05:00:00Z"), null), WorkStopped(EntityId("long"), i("2024-02-13T16:00:00Z")),
            WorkStarted(EntityId("short"), i("2024-02-13T05:30:00Z"), null), WorkStopped(EntityId("short"), i("2024-02-13T05:40:00Z")),
        ), at)
        assertEquals(setOf(Issue.OVERLAP_EXISTING), one(workRow, p = log.projection).issues)
    }

    @Test
    fun touchingEndsAreFine() {
        val log = TestLog().add(listOf(WorkStarted(EntityId("w"), i("2024-02-13T11:00:00Z"), null), WorkStopped(EntityId("w"), i("2024-02-13T13:00:00Z"))), at)
        assertEquals(Outcome.IMPORT, one(workRow, p = log.projection).outcome)
        val p = plan(togglTable(workRow, work("2024-02-13 12:00:00", "2024-02-13 13:00:00", "01:00:00")))
        assertEquals(2, p.count(Outcome.IMPORT))
    }

    @Test
    fun voidedSectionsDoNotOverlap() {
        val log = TestLog().add(listOf(
            WorkStarted(EntityId("w"), i("2024-02-13T08:00:00Z"), null), WorkStopped(EntityId("w"), i("2024-02-13T13:00:00Z")), WorkVoided(EntityId("w")),
        ), at)
        assertEquals(Outcome.IMPORT, one(workRow, p = log.projection).outcome)
    }

    @Test
    fun severalFilesAreOnePlan() {
        val p = ImportPlanner.plan(listOf(togglTable(workRow), togglTable(work("2024-02-13 11:00:00", "2024-02-13 13:00:00", "02:00:00"))), mapping, emptyMap(), Projection.EMPTY, now)
        assertTrue(p.items.all { Issue.OVERLAP_FILE in it.issues })
    }

    @Test
    fun countsAddUp() {
        val t = togglTable(
            workRow, workRow, work("2024-02-31 08:00:00", "2024-02-31 09:00:00", "01:00:00"),
            togglRow("2024-05-01 08:00:00", "2024-05-01 16:00:00", "08:00:00", description = "#Feiertag"),
            work("2024-03-01 08:00:00", "2024-03-02 08:00:00", "24:00:00"),
        )
        val p = plan(t)
        assertEquals(t.rows.size, Outcome.entries.sumOf { p.count(it) })
        assertEquals(p.open, p.count(Outcome.OPEN))
    }

    @Test
    fun sumsPerYear() {
        val p = plan(togglTable(
            work("2023-12-31 22:00:00", "2024-01-01 01:00:00", "03:00:00"),
            workRow, sick("2024-02-14 08:00:00", "2024-02-14 16:00:00", "08:00:00"),
            work("2024-03-01 08:00:00", "2024-03-02 08:00:00", "24:00:00"),   // open: not counted
        ))
        assertEquals(
            listOf(YearSum(2023, 2.hours, emptyMap(), 1), YearSum(2024, 5.hours, mapOf(AbsenceKind.SICK to 8.hours), 2)),
            p.sums(),
        )
    }

    @Test
    fun keysDifferForDifferentRows() {
        assertNotEquals(one(workRow).key, one(work("2024-02-13 08:00:00", "2024-02-13 12:00:01", "04:00:01")).key)
    }

    // ---- review fixes ----

    @Test
    fun decisionsCoverOnlyTheIssuesTheUserSaw() {
        val row = work("2024-02-13 08:00:00", "2024-02-13 21:00:00", "13:00:00")
        val overlap = TestLog().add(listOf(WorkStarted(EntityId("w"), i("2024-02-13T08:00:00Z"), null), WorkStopped(EntityId("w"), i("2024-02-13T09:00:00Z"))), at).projection
        assertEquals(Outcome.IMPORT, one(row, Decision.Accept(setOf(Issue.LONG))).outcome)
        assertEquals(Outcome.OPEN, one(row, Decision.Accept(setOf(Issue.LONG)), overlap).outcome)          // overlap came later
        val edit = Decision.Edit(LocalDateTime.parse("2024-02-13T09:00"), LocalDateTime.parse("2024-02-13T11:00"), Target.Work)
        assertEquals(Outcome.OPEN, one(row, edit, overlap).outcome)
        assertEquals(Outcome.IMPORT, one(row, edit.copy(accepted = setOf(Issue.OVERLAP_EXISTING)), overlap).outcome)
    }

    @Test
    fun cancelledOrCorrectedEntryUnderAnotherKeyIsAsked() {
        val old = one(workRow)
        val log = TestLog().add(listOf(WorkStarted(old.key, old.start!!, null), WorkStopped(old.key, old.end!!)), at)
        val renamed = togglRow("2024-02-13 08:00:00", "2024-02-13 12:00:00", "04:00:00", description = "neuer Titel")
        assertEquals(Outcome.DUPLICATE, one(renamed, p = log.projection).outcome)
        log.add(de.daywork.core.event.WorkCorrected(old.key, start = i("2024-02-13T13:00:00Z"), end = i("2024-02-13T14:00:00Z")), at + 1.minutes)
        assertEquals(setOf(Issue.KNOWN_CHANGED), one(renamed, p = log.projection).issues)
        log.add(WorkVoided(old.key), at + 2.minutes)
        assertEquals(Outcome.OPEN, one(renamed, p = log.projection).outcome)
        assertEquals(setOf(Issue.KNOWN_CHANGED), one(renamed, p = log.projection).issues)
        assertEquals(Outcome.IMPORT, one(renamed, acceptAll, log.projection).outcome)
        assertEquals(Outcome.DUPLICATE, one(workRow, p = log.projection).outcome)
    }

    @Test
    fun cancelledAbsenceUnderAnotherKeyIsAsked() {
        val d = LocalDate(2024, 2, 14)
        val log = TestLog().add(listOf(AbsenceSet(EntityId("a"), AbsenceKind.SICK, d, d, FullDay, true), AbsenceVoided(EntityId("a"))), at)
        assertEquals(setOf(Issue.KNOWN_CHANGED), one(sick("2024-02-14 08:00:00", "2024-02-14 16:00:00", "08:00:00"), p = log.projection).issues)
    }

    @Test
    fun absencesOnTheSameDayAreAsked() {
        val d = LocalDate(2024, 2, 14)
        val log = TestLog().add(AbsenceSet(EntityId("a"), AbsenceKind.VACATION, d, d, FullDay, true), at)
        assertEquals(setOf(Issue.OVERLAP_ABSENCE), one(sick("2024-02-14 08:00:00", "2024-02-14 10:00:00", "02:00:00"), p = log.projection).issues)
        val file = plan(togglTable(sick("2024-02-14 08:00:00", "2024-02-14 16:00:00", "08:00:00"), sick("2024-02-14 08:00:00", "2024-02-14 10:00:00", "02:00:00", tags = "Kindkrank")))
        assertTrue(file.items.all { it.issues == setOf(Issue.OVERLAP_ABSENCE) })
        val apart = plan(togglTable(sick("2024-02-14 08:00:00", "2024-02-14 10:00:00", "02:00:00"), sick("2024-02-14 10:00:00", "2024-02-14 12:00:00", "02:00:00")))
        assertEquals(2, apart.count(Outcome.IMPORT))
    }

    @Test
    fun timeColumnBeatsMidnightInTheDateCell() {
        assertEquals(Instant.parse("2025-11-05T07:00:00Z") to 2.hours, general("Datum;Von;Bis", "05.11.2025 00:00:00;08:00;10:00").let { it.start to it.length })
        assertEquals(2.hours, general("Startdatum;Startzeit;Enddatum;Endzeit", "2025-11-05 00:00;08:00;2025-11-05 00:00;10:00").length)
        // Excel writes a time of day as a date in 1899
        assertEquals(2.hours, general("Datum;Von;Bis", "05.11.2025;1899-12-30 08:00:00;1899-12-30 10:00:00").length)
    }

    @Test
    fun sameRowReadWithOtherTimesIsShown() {
        val csv = Csv.read("g.csv", "Datum;Von;Bis\n05.11.2025;08:00;10:00".encodeToByteArray())
        val m = ImportMappings.detect(csv, "Europe/Berlin")
        val first = plan(csv, m = m).items.single()
        val log = TestLog().add(listOf(WorkStarted(first.key, first.start!!, null), WorkStopped(first.key, first.end!!)), at)
        assertEquals(emptySet(), plan(csv, p = log.projection, m = m).items.single().issues)
        val again = plan(csv, p = log.projection, m = m.copy(dateOrder = DateOrder.MDY)).items.single()
        assertEquals(Outcome.DUPLICATE, again.outcome)
        assertEquals(setOf(Issue.KNOWN_OTHER_TIMES), again.issues)
        assertTrue(ImportMappings.dateOrderAmbiguous(csv, m))
        assertTrue(!ImportMappings.dateOrderAmbiguous(togglTable(workRow), mapping))
        assertTrue(!ImportMappings.dateOrderAmbiguous(Csv.read("g", "Datum;Von;Bis\n25.11.2025;08:00;10:00".encodeToByteArray()), m))
    }

    @Test
    fun identicalUnreadableRowsAreBothKept() {
        val csv = Csv.read("g.csv", "Datum;Dauer\n05.11.2025;2:00\n05.11.2025;2:00".encodeToByteArray())
        val p = plan(csv, m = ImportMappings.detect(csv, "Europe/Berlin"))
        assertEquals(listOf(Outcome.OPEN, Outcome.OPEN), p.items.map { it.outcome })
        assertNotEquals(p.items[0].key, p.items[1].key)
    }

    @Test
    fun editKeepsTheDoubledHour() {
        val row = work("2024-10-27 02:30:00", "2024-10-27 04:00:00", "01:30:00")
        val edit = Decision.Edit(LocalDateTime.parse("2024-10-27T02:30"), LocalDateTime.parse("2024-10-27T05:00"), Target.Work)
        assertEquals(2.5.hours, one(row, edit).length)
    }

    @Test
    fun twoDigitYearFirst() {
        val csv = Csv.read("g.csv", "Datum;Von;Bis\n24-05-11;08:00;10:00".encodeToByteArray())
        val m = ImportMappings.detect(csv, "Europe/Berlin").copy(dateOrder = DateOrder.YMD)
        assertEquals(Instant.parse("2024-05-11T06:00:00Z"), plan(csv, m = m).items.single().start)
    }

    @Test
    fun timeSkippedInSpring() {
        for ((a, b) in listOf("02:30:00" to "03:15:00", "02:30:00" to "03:30:00", "01:00:00" to "02:30:00", "02:10:00" to "05:00:00")) {
            val i = one(work("2024-03-31 $a", "2024-03-31 $b", "01:00:00"))
            assertEquals(Issue.SKIPPED_TIME, i.issues.single(), "$a $b")
            assertEquals(Outcome.OPEN, i.outcome)
        }
        val row = work("2024-03-31 02:30:00", "2024-03-31 05:00:00", "01:30:00")
        fun edit(t: String) = one(row, Decision.Edit(LocalDateTime.parse("2024-03-31T$t"), LocalDateTime.parse("2024-03-31T05:00"), Target.Work))
        assertEquals(Outcome.OPEN, edit("02:45").outcome)
        assertEquals(Outcome.IMPORT, edit("03:30").outcome)
        assertEquals(1.5.hours, edit("03:30").length)
        assertEquals(setOf(), one(work("2024-03-31 01:00:00", "2024-03-31 03:30:00", "01:30:00")).issues)
    }
}
