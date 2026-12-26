package de.daywork.core.export

import de.daywork.core.command.TestLog
import de.daywork.core.event.AbsenceSet
import de.daywork.core.event.FullDay
import de.daywork.core.event.QuestCountsAsWork
import de.daywork.core.event.QuestCreated
import de.daywork.core.event.TaskCreated
import de.daywork.core.event.TaskTimerStarted
import de.daywork.core.event.TaskTimerStopped
import de.daywork.core.event.TimeRange
import de.daywork.core.event.WorkStarted
import de.daywork.core.event.WorkStopped
import de.daywork.core.model.AbsenceKind
import de.daywork.core.model.EntityId
import de.daywork.core.model.Place
import de.daywork.core.report.PeriodKind
import de.daywork.core.report.PeriodReport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone

class MonthReportTest {
    private val zone = TimeZone.of("Europe/Berlin")
    private val now = Instant.parse("2026-11-24T10:00:00Z")
    private val log = TestLog()
    private var n = 0
    private fun i(s: String) = Instant.parse(s)
    private fun work(from: String, to: String?, place: Place? = Place.OFFICE) {
        val id = EntityId("w${n++}")
        log.add(WorkStarted(id, i(from), place), now)
        if (to != null) log.add(WorkStopped(id, i(to)), now)
    }
    private fun nov(d: Int) = LocalDate(2026, 11, d)
    private fun absence(d: LocalDate, scope: de.daywork.core.event.Scope, credited: Boolean, note: String = "") =
        log.add(AbsenceSet(EntityId("a${n++}"), AbsenceKind.CHILD_SICK, d, d, scope, credited, note), now)
    private fun report(gapNotes: Boolean = false, month: LocalDate = nov(15)) = MonthReport.of(log.projection, month, zone, now, gapNotes, absenceNotes = true)
    private fun row(d: Int, gapNotes: Boolean = false) = report(gapNotes).rows.single { it.date == nov(d) }

    @Test
    fun sumsEqualPeriodReport() {
        work("2026-11-02T07:00:00Z", "2026-11-02T15:30:00Z")
        work("2026-11-23T07:00:00Z", "2026-11-23T12:00:00Z")
        absence(nov(3), FullDay, true)
        val p = PeriodReport.of(log.projection, PeriodKind.MONTH, nov(1), zone, now)
        val r = report()
        assertEquals(30, r.rows.size)
        assertEquals(listOf(p.istMinutes, p.sollToDateMinutes, p.diffToDateMinutes), listOf(r.ist, r.soll, r.diff))
        assertEquals(r.ist, r.weeks.sumOf { it.ist })
        assertEquals(r.soll, r.weeks.sumOf { it.soll })
        assertEquals(listOf(nov(1), nov(2), nov(9), nov(16), nov(23), nov(30)), r.weeks.map { it.from })
    }

    @Test
    fun gapsArePauses() {
        work("2026-11-23T07:00:00Z", "2026-11-23T09:00:00Z")
        work("2026-11-23T09:45:00Z", "2026-11-23T11:00:00Z", Place.HOME)
        val r = row(23)
        assertEquals(45, r.pause)
        assertEquals(LocalTime(8, 0) to LocalTime(12, 0), r.start to r.end)
        assertEquals(setOf(Place.OFFICE, Place.HOME), r.places)
        assertEquals(195, r.ist)
        assertEquals(-285, r.diff)
    }

    @Test
    fun creditedAndNotCreditedRemarks() {
        absence(nov(10), TimeRange(LocalTime(8, 0), LocalTime(10, 0)), true, "Attest")
        absence(nov(11), FullDay, false)
        assertEquals(listOf<ReportRemark>(ReportRemark.Absence(AbsenceKind.CHILD_SICK, TimeRange(LocalTime(8, 0), LocalTime(10, 0)), true, "Attest")), row(10).remarks)
        assertEquals(120, row(10).ist)
        assertEquals(listOf<ReportRemark>(ReportRemark.Absence(AbsenceKind.CHILD_SICK, FullDay, false, "")), row(11).remarks)
        assertEquals(0, row(11).ist)
    }

    @Test
    fun holidayRemark() {
        val r = MonthReport.of(log.projection, LocalDate(2026, 5, 1), zone, now, false, false).rows.first()
        assertEquals(listOf<ReportRemark>(ReportRemark.Holiday("Tag der Arbeit")), r.remarks)
        assertEquals(0, r.soll)
    }

    @Test
    fun noPauseHintAnywhere() {
        work("2026-11-23T07:00:00Z", "2026-11-23T17:00:00Z")   // 10 h without a break
        assertEquals(emptyList(), row(23).remarks)
    }

    @Test
    fun gapNotesOnlyWhenOn() {
        val q = EntityId("work-quest")
        val private = EntityId("private-quest")
        log.add(listOf(
            QuestCreated(q, "Cast", "rocket", de.daywork.core.model.QuestColor.Palette(0), 1.0), QuestCountsAsWork(q, true),
            QuestCreated(private, "Familie", "heart", de.daywork.core.model.QuestColor.Palette(1), 2.0),
        ), now)
        fun entry(title: String, quest: EntityId?, from: String, to: String) {
            val task = EntityId("t${n++}")
            val timer = EntityId("e${n++}")
            log.add(listOf(TaskCreated(task, title, nov(23), quest, 1.0), TaskTimerStarted(timer, task, quest, i(from)), TaskTimerStopped(timer, i(to))), now)
        }
        work("2026-11-23T07:00:00Z", "2026-11-23T09:00:00Z")
        work("2026-11-23T11:00:00Z", "2026-11-23T13:00:00Z")
        entry("Anna zum Arzt", private, "2026-11-23T08:50:00Z", "2026-11-23T10:00:00Z")
        entry("Einkauf", null, "2026-11-23T10:15:00Z", "2026-11-23T10:30:00Z")
        entry("Kundentermin", q, "2026-11-23T10:30:00Z", "2026-11-23T10:45:00Z")
        entry("Abendessen", private, "2026-11-23T17:00:00Z", "2026-11-23T18:00:00Z")   // not in a gap
        assertEquals(emptyList(), row(23).remarks)
        assertEquals(
            listOf<ReportRemark>(
                ReportRemark.GapNote("Anna zum Arzt", LocalTime(10, 0), LocalTime(11, 0)),
                ReportRemark.GapNote("Einkauf", LocalTime(11, 15), LocalTime(11, 30)),
            ),
            row(23, gapNotes = true).remarks,
        )
    }

    @Test
    fun nightWorkOnBothDays() {
        work("2026-11-22T21:00:00Z", "2026-11-23T01:00:00Z")   // 22:00–02:00
        assertEquals(LocalTime(22, 0) to true, row(22).start to row(22).endsAtMidnight)
        assertEquals(120, row(22).ist)
        assertEquals(LocalTime(0, 0) to LocalTime(2, 0), row(23).start to row(23).end)
    }

    @Test
    fun runningDay() {
        work("2026-11-24T08:00:00Z", null)
        assertTrue(row(24).running)
        assertEquals(null, row(24).end)
        assertEquals(120, row(24).ist)
    }

    @Test
    fun futureDaysDoNotCount() {
        val r = report()
        assertTrue(r.rows.filter { it.date > nov(24) }.all { it.future && it.ist == 0 && it.diff == 0 })
        assertEquals(480, row(25).soll)
        assertEquals(17 * 480, r.soll)   // 2.–24. November
    }

    @Test
    fun emptyMonth() {
        val r = MonthReport.of(log.projection, LocalDate(2027, 2, 1), zone, now, false, false)
        assertEquals(28, r.rows.size)
        assertEquals(listOf(0, 0, 0), listOf(r.ist, r.soll, r.diff))
    }

    @Test
    fun absenceNotesOnlyWhenOn() {
        absence(nov(10), FullDay, true, "Zahnarzt")
        fun note(on: Boolean) = (MonthReport.of(log.projection, nov(15), zone, now, gapNotes = false, absenceNotes = on).rows
            .single { it.date == nov(10) }.remarks.single() as ReportRemark.Absence).note
        assertEquals("", note(false))
        assertEquals("Zahnarzt", note(true))
    }
}
