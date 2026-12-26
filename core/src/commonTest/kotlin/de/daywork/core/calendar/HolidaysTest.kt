package de.daywork.core.calendar

import de.daywork.core.model.State
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate

class HolidaysTest {
    private fun d(s: String) = LocalDate.parse(s)

    @Test
    fun easterDates() {
        mapOf(2022 to "2022-04-17", 2024 to "2024-03-31", 2025 to "2025-04-20", 2026 to "2026-04-05", 2027 to "2027-03-28")
            .forEach { (year, date) -> assertEquals(d(date), Holidays.easterSunday(year)) }
    }

    @Test
    fun nrw2024() {
        val h = Holidays.of(2024, State.NW)
        listOf("2024-03-29", "2024-05-09", "2024-05-20", "2024-05-30", "2024-11-01").forEach { assertTrue(d(it) in h, it) }
        assertEquals(11, h.size)
    }

    @Test
    fun nrw2026() {
        val h = Holidays.of(2026, State.NW)
        listOf("2026-04-03", "2026-05-14", "2026-05-25", "2026-06-04").forEach { assertTrue(d(it) in h, it) }
        assertFalse(d("2026-10-31") in h)
        assertEquals("Karfreitag", h[d("2026-04-03")])
    }

    @Test
    fun bridgeDayIsNoHoliday() = assertFalse(Holidays.isHoliday(d("2024-05-31"), State.NW))

    @Test
    fun saxonyBussUndBettag() {
        assertTrue(Holidays.isHoliday(d("2024-11-20"), State.SN))
        assertTrue(Holidays.isHoliday(d("2026-11-18"), State.SN))
        assertFalse(Holidays.isHoliday(d("2026-11-18"), State.NW))
    }

    @Test
    fun reformationDayNorthSince2018() {
        assertTrue(Holidays.isHoliday(d("2017-10-31"), State.NI))
        assertTrue(Holidays.isHoliday(d("2017-10-31"), State.NW))
        assertFalse(Holidays.isHoliday(d("2016-10-31"), State.NI))
        assertTrue(Holidays.isHoliday(d("2018-10-31"), State.NI))
        assertFalse(Holidays.isHoliday(d("2018-10-31"), State.NW))
    }

    @Test
    fun womensDayBerlinAndMecklenburg() {
        assertFalse(Holidays.isHoliday(d("2018-03-08"), State.BE))
        assertTrue(Holidays.isHoliday(d("2019-03-08"), State.BE))
        assertFalse(Holidays.isHoliday(d("2022-03-08"), State.MV))
        assertTrue(Holidays.isHoliday(d("2023-03-08"), State.MV))
    }

    @Test
    fun berlinLiberationDayOneOffs() {
        assertTrue(Holidays.isHoliday(d("2020-05-08"), State.BE))
        assertTrue(Holidays.isHoliday(d("2025-05-08"), State.BE))
        assertFalse(Holidays.isHoliday(d("2024-05-08"), State.BE))
    }

    @Test
    fun regionalHolidays() {
        assertTrue(Holidays.isHoliday(d("2026-01-06"), State.BY))
        assertFalse(Holidays.isHoliday(d("2026-01-06"), State.NW))
        assertTrue(Holidays.isHoliday(d("2026-08-15"), State.SL))
        assertTrue(Holidays.isHoliday(d("2026-09-20"), State.TH))
        assertFalse(Holidays.isHoliday(d("2018-09-20"), State.TH))
    }
}
