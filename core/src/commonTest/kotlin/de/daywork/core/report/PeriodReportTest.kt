package de.daywork.core.report

import de.daywork.core.event.FullDay
import de.daywork.core.event.TimeRange
import de.daywork.core.model.AbsenceKind
import de.daywork.core.model.DeviceId
import de.daywork.core.model.EntityId
import de.daywork.core.projection.Absence
import de.daywork.core.projection.Projection
import de.daywork.core.projection.Section
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

class PeriodReportTest {
    private val zone = TimeZone.of("Europe/Berlin")
    private var n = 0
    private fun id() = EntityId("00000000-0000-4000-8000-${(++n).toString().padStart(12, '0')}")
    private fun d(s: String) = LocalDate.parse(s)
    private fun at(date: String, hhmm: String): Instant = LocalDateTime(d(date), LocalTime.parse(hhmm)).toInstant(zone)
    private fun work(date: String, from: String, to: String) =
        Section(id(), at(date, from), at(date, to), null, DeviceId("Pixel-8_a3f2"), false, emptyList())
    private fun p(sections: List<Section> = emptyList(), absences: List<Absence> = emptyList()) =
        Projection.EMPTY.copy(sections = sections.sortedBy { it.start }, absences = absences)
    private val later = at("2030-01-01", "00:00")

    @Test
    fun weekIsMondayToSunday() {
        val r = PeriodReport.of(p(), PeriodKind.WEEK, d("2026-11-24"), zone, later)
        assertEquals(d("2026-11-23"), r.from)
        assertEquals(d("2026-11-29"), r.to)
        assertEquals(7, r.days.size)
    }

    @Test
    fun sollOnlyUntilToday() {
        val r = PeriodReport.of(p(), PeriodKind.WEEK, d("2026-11-24"), zone, at("2026-11-25", "12:00"))
        assertEquals(1440, r.sollToDateMinutes)
        assertEquals(-1440, r.diffToDateMinutes)
    }

    @Test
    fun futureCreditNotCountedYet() {
        val vacation = Absence(id(), AbsenceKind.VACATION, d("2026-11-27"), d("2026-11-27"), FullDay, true, "")
        val r = PeriodReport.of(p(absences = listOf(vacation)), PeriodKind.WEEK, d("2026-11-24"), zone, at("2026-11-25", "12:00"))
        assertEquals(0, r.istMinutes)
        assertEquals(1.0, r.absenceDays[AbsenceKind.VACATION])
    }

    @Test
    fun monthSums() {
        val sections = listOf(work("2026-11-02", "08:00", "15:00"), work("2026-11-03", "08:00", "15:00"), work("2026-11-04", "08:00", "15:00"))
        val r = PeriodReport.of(p(sections), PeriodKind.MONTH, d("2026-11-15"), zone, later)
        assertEquals(d("2026-11-01"), r.from)
        assertEquals(d("2026-11-30"), r.to)
        assertEquals(1260, r.istMinutes)
        assertEquals(1260, r.workMinutes)
        assertEquals(21 * 480, r.sollToDateMinutes)
    }

    @Test
    fun avgIgnoresDaysWithoutWork() {
        val sections = listOf(work("2026-11-23", "08:00", "16:00"), work("2026-11-24", "08:00", "12:00"))
        val r = PeriodReport.of(p(sections), PeriodKind.WEEK, d("2026-11-24"), zone, later)
        assertEquals(360, r.avgWorkPerWorkday)
        assertEquals(0, PeriodReport.of(p(), PeriodKind.WEEK, d("2026-11-24"), zone, later).avgWorkPerWorkday)
    }

    @Test
    fun absenceDaysFractional() {
        val childSick = Absence(id(), AbsenceKind.CHILD_SICK, d("2026-11-24"), d("2026-11-24"), TimeRange(LocalTime(13, 0), LocalTime(15, 0)), false, "")
        val r = PeriodReport.of(p(absences = listOf(childSick)), PeriodKind.WEEK, d("2026-11-24"), zone, later)
        assertEquals(0.25, r.absenceDays[AbsenceKind.CHILD_SICK])
    }

    @Test
    fun absenceDaysSkipDaysWithoutSoll() {
        // Fri 27.11. to Mon 30.11.2026: weekend has no soll → 2 vacation days
        val vacation = Absence(id(), AbsenceKind.VACATION, d("2026-11-27"), d("2026-11-30"), FullDay, true, "")
        val r = PeriodReport.of(p(absences = listOf(vacation)), PeriodKind.MONTH, d("2026-11-01"), zone, later)
        assertEquals(2.0, r.absenceDays[AbsenceKind.VACATION])
    }

    @Test
    fun yearSpans365Days() {
        val r = PeriodReport.of(p(), PeriodKind.YEAR, d("2026-06-15"), zone, later)
        assertEquals(d("2026-01-01"), r.from)
        assertEquals(d("2026-12-31"), r.to)
        assertEquals(365, r.days.size)
        assertEquals(366, PeriodReport.of(p(), PeriodKind.YEAR, d("2028-02-01"), zone, later).days.size)
    }
}
