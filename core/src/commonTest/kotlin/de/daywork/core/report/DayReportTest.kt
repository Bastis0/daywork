package de.daywork.core.report

import de.daywork.core.event.FullDay
import de.daywork.core.event.TimeRange
import de.daywork.core.model.AbsenceKind
import de.daywork.core.model.DeviceId
import de.daywork.core.model.EntityId
import de.daywork.core.model.Place
import de.daywork.core.model.State
import de.daywork.core.projection.Absence
import de.daywork.core.projection.Conflict
import de.daywork.core.projection.Projection
import de.daywork.core.projection.ScheduleRule
import de.daywork.core.projection.Section
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

class DayReportTest {
    private val zone = TimeZone.of("Europe/Berlin")
    private val device = DeviceId("Pixel-8_a3f2")
    private var n = 0
    private fun id() = EntityId("00000000-0000-4000-8000-${(++n).toString().padStart(12, '0')}")
    private fun d(s: String) = LocalDate.parse(s)

    /** Local time in Berlin. */
    private fun at(date: String, hhmm: String): Instant = LocalDateTime(d(date), LocalTime.parse(hhmm)).toInstant(zone)

    private fun section(from: Instant, to: Instant?, place: Place? = null, edited: Boolean = false) =
        Section(id(), from, to, place, device, edited, emptyList())

    private fun day(date: String, vararg ranges: Pair<String, String>) =
        ranges.map { (f, t) -> section(at(date, f), at(date, t)) }

    private fun projection(sections: List<Section> = emptyList(), absences: List<Absence> = emptyList(), conflicts: List<Conflict> = emptyList()) =
        Projection.EMPTY.copy(sections = sections.sortedBy { it.start }, absences = absences, conflicts = conflicts)

    private fun report(p: Projection, date: String, now: Instant = at("2030-01-01", "00:00")) = DayReport.day(p, d(date), zone, now)

    private fun absence(kind: AbsenceKind, date: String, scope: de.daywork.core.event.Scope, credited: Boolean) =
        Absence(id(), kind, d(date), d(date), scope, credited, "")

    @Test
    fun normalDay() {
        val r = report(projection(day("2026-11-24", "08:02" to "10:15", "11:40" to "12:30", "13:10" to "16:57")), "2026-11-24")
        assertEquals(410, r.workMinutes)
        assertEquals(listOf(85L, 40L), r.gaps.map { (it.to - it.from).inWholeMinutes })
        assertEquals(125, r.pauseMinutes)
        assertEquals(480, r.sollMinutes)
        assertEquals(410, r.istMinutes)
        assertEquals(-70, r.diffMinutes)
        assertEquals(at("2026-11-24", "08:02"), r.firstStart)
        assertEquals(at("2026-11-24", "16:57"), r.lastEnd)
        assertNull(r.holiday)
        assertFalse(r.edited)
    }

    @Test
    fun holidayHasZeroSoll() {
        val r = report(projection(), "2026-04-03")
        assertEquals(0, r.sollMinutes)
        assertEquals("Karfreitag", r.holiday)
    }

    @Test
    fun sundayWorkIsExtra() {
        val r = report(projection(day("2026-11-22", "10:00" to "11:30")), "2026-11-22")
        assertEquals(0, r.sollMinutes)
        assertEquals(90, r.diffMinutes)
    }

    @Test
    fun vacationFullDayCredited() {
        val r = report(projection(absences = listOf(absence(AbsenceKind.VACATION, "2026-11-24", FullDay, true))), "2026-11-24")
        assertEquals(480, r.creditMinutes)
        assertEquals(480, r.istMinutes)
        assertEquals(0, r.diffMinutes)
        assertEquals(1, r.absences.size)
    }

    @Test
    fun absenceOnOtherDayIgnored() {
        val r = report(projection(absences = listOf(absence(AbsenceKind.VACATION, "2026-11-25", FullDay, true))), "2026-11-24")
        assertEquals(0, r.creditMinutes)
        assertTrue(r.absences.isEmpty())
    }

    @Test
    fun childSickTimeRangeNotCredited() {
        val p = projection(
            day("2026-11-24", "08:00" to "12:00"),
            listOf(absence(AbsenceKind.CHILD_SICK, "2026-11-24", TimeRange(LocalTime(13, 0), LocalTime(15, 0)), false)),
        )
        val r = report(p, "2026-11-24")
        assertEquals(0, r.creditMinutes)
        assertEquals(-240, r.diffMinutes)
    }

    @Test
    fun creditOverlapsWorkBothCount() {
        val p = projection(
            day("2026-11-24", "11:00" to "16:00"),
            listOf(absence(AbsenceKind.SICK, "2026-11-24", TimeRange(LocalTime(9, 0), LocalTime(12, 0)), true)),
        )
        val r = report(p, "2026-11-24")
        assertEquals(180, r.creditMinutes)
        assertEquals(300, r.workMinutes)
        assertEquals(0, r.diffMinutes)
    }

    @Test
    fun splitsAcrossMidnight() {
        val p = projection(listOf(section(at("2022-08-24", "20:05"), at("2022-08-25", "00:24"))))
        assertEquals(235, report(p, "2022-08-24").workMinutes)
        val next = report(p, "2022-08-25")
        assertEquals(24, next.workMinutes)
        assertEquals(at("2022-08-25", "00:00"), next.firstStart)
    }

    @Test
    fun dstSpringForward() {
        val p = projection(listOf(section(at("2026-03-29", "01:30"), at("2026-03-29", "03:30"))))
        assertEquals(60, report(p, "2026-03-29").workMinutes)
    }

    @Test
    fun dstFallBack() {
        val p = projection(listOf(section(Instant.parse("2026-10-25T01:30:00+02:00"), Instant.parse("2026-10-25T02:30:00+01:00"))))
        assertEquals(120, report(p, "2026-10-25").workMinutes)
    }

    @Test
    fun overlapCountedOnce() {
        val sections = day("2026-11-24", "08:00" to "12:00", "09:00" to "10:00")
        val p = projection(sections, conflicts = listOf(Conflict(sections.map { it.id }.toSet())))
        val r = report(p, "2026-11-24")
        assertEquals(240, r.workMinutes)
        assertTrue(r.gaps.isEmpty())
        assertTrue(r.hasConflict)
    }

    @Test
    fun conflictOnOtherDayDoesNotMark() {
        val sections = day("2026-11-23", "08:00" to "12:00", "09:00" to "10:00")
        val p = projection(sections + day("2026-11-24", "08:00" to "09:00"), conflicts = listOf(Conflict(sections.map { it.id }.toSet())))
        assertFalse(report(p, "2026-11-24").hasConflict)
    }

    @Test
    fun runningCountsUntilNow() {
        val p = projection(listOf(section(at("2026-11-24", "08:00"), null)))
        val r = report(p, "2026-11-24", now = at("2026-11-24", "10:30"))
        assertEquals(150, r.workMinutes)
        assertNull(r.lastEnd)
    }

    @Test
    fun placesAndEditedCollected() {
        val p = projection(
            listOf(
                section(at("2026-11-24", "08:00"), at("2026-11-24", "09:00"), Place.OFFICE),
                section(at("2026-11-24", "10:00"), at("2026-11-24", "11:00"), Place.HOME, edited = true),
                section(at("2026-11-24", "12:00"), at("2026-11-24", "13:00"), null),
            ),
        )
        val r = report(p, "2026-11-24")
        assertEquals(setOf(Place.OFFICE, Place.HOME), r.places)
        assertTrue(r.edited)
    }

    @Test
    fun pauseHints() {
        fun hint(vararg ranges: Pair<String, String>) = report(projection(day("2026-11-24", *ranges)), "2026-11-24").pauseHint
        assertEquals(PauseHint.BELOW_30_AFTER_6H, hint("08:00" to "14:20"))
        assertEquals(PauseHint.BELOW_45_AFTER_9H, hint("07:00" to "12:00", "12:30" to "16:45"))
        assertEquals(PauseHint.NONE, hint("07:00" to "12:00", "12:30" to "16:30"))
        assertEquals(PauseHint.NONE, hint("08:00" to "12:00", "12:45" to "16:45"))
        assertEquals(PauseHint.NONE, hint("08:00" to "14:00"))
    }

    @Test
    fun scheduleChangeFromDate() {
        val rules = listOf(ScheduleRule(d("2027-01-01"), listOf(360, 360, 360, 360, 360, 0, 0), State.NW))
        assertEquals(480, DayReport.soll(d("2026-12-31"), rules))
        assertEquals(360, DayReport.soll(d("2027-01-04"), rules))
        assertEquals(0, DayReport.soll(d("2027-01-01"), rules))   // Neujahr
    }

    @Test
    fun scheduleStateDecidesHoliday() {
        val rules = listOf(ScheduleRule(d("2020-01-01"), listOf(480, 480, 480, 480, 480, 0, 0), State.SN))
        assertEquals(0, DayReport.soll(d("2026-11-18"), rules))      // Buß- und Bettag in Sachsen
        assertEquals(480, DayReport.soll(d("2026-11-18"), emptyList()))
    }
    @Test
    fun overlappingFullDayAbsencesCreditOnce() {
        val p = projection(absences = listOf(
            absence(AbsenceKind.VACATION, "2026-11-24", FullDay, true),
            absence(AbsenceKind.SICK, "2026-11-24", FullDay, true),
        ))
        assertEquals(480, report(p, "2026-11-24").creditMinutes)
    }

    @Test
    fun fullDayAndTimeRangeCreditOnlySoll() {
        val p = projection(absences = listOf(
            absence(AbsenceKind.VACATION, "2026-11-24", FullDay, true),
            absence(AbsenceKind.SICK, "2026-11-24", TimeRange(LocalTime(9, 0), LocalTime(12, 0)), true),
        ))
        assertEquals(480, report(p, "2026-11-24").creditMinutes)
    }

    @Test
    fun overlappingTimeRangesCreditUnion() {
        val p = projection(absences = listOf(
            absence(AbsenceKind.SICK, "2026-11-24", TimeRange(LocalTime(9, 0), LocalTime(12, 0)), true),
            absence(AbsenceKind.CHILD_SICK, "2026-11-24", TimeRange(LocalTime(11, 0), LocalTime(13, 0)), true),
            absence(AbsenceKind.OVERTIME_COMP, "2026-11-24", TimeRange(LocalTime(15, 0), LocalTime(16, 0)), true),
        ))
        assertEquals(300, report(p, "2026-11-24").creditMinutes)
    }

    @Test
    fun invalidSectionNeedsAttention() {
        val bad = section(at("2026-11-24", "08:00"), at("2026-11-24", "07:50"))
        val r = report(projection(listOf(bad)).copy(invalidSections = setOf(bad.id)), "2026-11-24")
        assertEquals(0, r.workMinutes)
        assertTrue(r.needsAttention)
        assertFalse(report(projection(day("2026-11-24", "08:00" to "09:00")), "2026-11-24").needsAttention)
    }

    @Test
    fun correctionConflictNeedsAttention() {
        val s = day("2026-11-24", "08:00" to "09:00")
        val p = projection(s).copy(correctionConflicts = listOf(de.daywork.core.projection.CorrectionConflict(s.single().id, emptyList())))
        assertTrue(report(p, "2026-11-24").needsAttention)
    }
}
