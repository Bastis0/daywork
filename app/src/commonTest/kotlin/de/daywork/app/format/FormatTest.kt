package de.daywork.app.format

import de.daywork.app.settings.HourFormat.CLOCK
import de.daywork.app.settings.HourFormat.DECIMAL
import de.daywork.core.model.AbsenceKind
import de.daywork.core.model.Place
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

class FormatTest {
    private fun d(s: String) = LocalDate.parse(s)

    @Test
    fun durationClock() {
        assertEquals("0:00", Format.duration(0, CLOCK))
        assertEquals("7:36", Format.duration(456, CLOCK))
        assertEquals("121:30", Format.duration(7290, CLOCK))
        assertEquals("−0:45", Format.duration(-45, CLOCK))
    }

    @Test
    fun durationDecimal() {
        assertEquals("7,6 h", Format.duration(456, DECIMAL))
        assertEquals("0,0 h", Format.duration(0, DECIMAL))
        assertEquals("−0,8 h", Format.duration(-45, DECIMAL))
        assertEquals("121,5 h", Format.duration(7290, DECIMAL))
    }

    @Test
    fun durationNegativeAndZero() {
        assertEquals("−2:20", Format.duration(-140, CLOCK))
        assertEquals("0:01", Format.duration(1, CLOCK))
    }

    @Test
    fun diffIsAlwaysSigned() {
        assertEquals("+0:51", Format.diff(51, CLOCK))
        assertEquals("−2:20", Format.diff(-140, CLOCK))
        assertEquals("±0:00", Format.diff(0, CLOCK))
        assertEquals("+1,5 h", Format.diff(90, DECIMAL))
    }

    @Test
    fun times() {
        assertEquals("08:02", Format.time(LocalTime(8, 2), true))
        assertEquals("8:02 AM", Format.time(LocalTime(8, 2), false))
        assertEquals("1:10 PM", Format.time(LocalTime(13, 10), false))
    }

    @Test
    fun twelveHourMidnightAndNoon() {
        assertEquals("12:00 AM", Format.time(LocalTime(0, 0), false))
        assertEquals("12:00 PM", Format.time(LocalTime(12, 0), false))
    }

    @Test
    fun dates() {
        assertEquals("Dienstag, 24. November", Format.dayTitle(d("2026-11-24")))
        assertEquals("Di 24.", Format.dayShort(d("2026-11-24")))
        assertEquals("Di 24. Nov", Format.dayShortMonth(d("2026-11-24")))
        assertEquals("24.11.2026", Format.date(d("2026-11-24")))
        assertEquals("KW 48 · 23.–29. Nov", Format.weekLabel(d("2026-11-23"), d("2026-11-29")))
        assertEquals("KW 49 · 30. Nov – 6. Dez", Format.weekLabel(d("2026-11-30"), d("2026-12-06")))
        assertEquals("November 2026", Format.monthTitle(2026, 11))
        assertEquals("März", Format.monthName(3))
    }

    @Test
    fun isoWeekAtYearEnd() {
        assertEquals(53, Format.isoWeek(d("2026-12-28")))
        assertEquals(1, Format.isoWeek(d("2027-01-04")))
        assertEquals(53, Format.isoWeek(d("2027-01-01")))
    }

    @Test
    fun placesAndAbsences() {
        assertEquals("Büro", Format.place(Place.OFFICE))
        assertEquals("Homeoffice", Format.place(Place.HOME))
        assertEquals("–", Format.place(null))
        assertEquals("Urlaub", Format.absenceKind(AbsenceKind.VACATION))
        assertEquals("Krank", Format.absenceKind(AbsenceKind.SICK))
        assertEquals("Kind krank", Format.absenceKind(AbsenceKind.CHILD_SICK))
        assertEquals("Überstunden-Ausgleich", Format.absenceKind(AbsenceKind.OVERTIME_COMP))
        assertEquals(
            "Urlaub 1 · Krank 1 · Kind krank 0,5",
            Format.absenceDays(mapOf(AbsenceKind.VACATION to 1.0, AbsenceKind.SICK to 1.0, AbsenceKind.CHILD_SICK to 0.5)),
        )
        assertEquals("", Format.absenceDays(emptyMap()))
    }

    @Test
    fun weekSchedules() {
        assertEquals("Mo–Fr 8:00", Format.weekSchedule(listOf(480, 480, 480, 480, 480, 0, 0)))
        assertEquals("Mo–Do 8:00, Fr 6:00", Format.weekSchedule(listOf(480, 480, 480, 480, 360, 0, 0)))
        assertEquals("–", Format.weekSchedule(List(7) { 0 }))
        assertEquals("Nordrhein-Westfalen", Format.stateName(de.daywork.core.model.State.NW))
    }
}
