package de.daywork.app.ui.dialogs

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone

class TimeInputTest {
    @Test
    fun acceptedTimes() {
        assertEquals(LocalTime(8, 0), parseTimeInput("8"))
        assertEquals(LocalTime(8, 30), parseTimeInput("830"))
        assertEquals(LocalTime(8, 30), parseTimeInput("8:30"))
        assertEquals(LocalTime(8, 30), parseTimeInput("08.30"))
        assertEquals(LocalTime(8, 30), parseTimeInput("0830"))
        assertEquals(LocalTime(23, 59), parseTimeInput(" 23:59 "))
        assertEquals(LocalTime(0, 0), parseTimeInput("0"))
    }

    @Test
    fun rejectedTimes() {
        for (s in listOf("25:00", "8:60", "", "abc", "12345", "-1", "24:00")) assertNull(parseTimeInput(s), s)
    }

    @Test
    fun dates() {
        assertEquals(LocalDate(2026, 11, 24), parseDateInput("24.11.2026", 2026))
        assertEquals(LocalDate(2026, 11, 24), parseDateInput("24.11.", 2026))
        assertEquals(LocalDate(2026, 11, 24), parseDateInput("2026-11-24", 2026))
        assertEquals(LocalDate(2026, 3, 5), parseDateInput("5.3.2026", 2026))
        for (s in listOf("31.02.2026", "", "11/24/2026", "1.13.2026")) assertNull(parseDateInput(s, 2026), s)
    }

    @Test
    fun combineAcrossDstGap() {
        val zone = TimeZone.of("Europe/Berlin")
        assertEquals(Instant.parse("2027-03-28T01:00:00Z"), combine(LocalDate(2027, 3, 28), LocalTime(2, 30), zone))
        assertEquals(Instant.parse("2026-11-24T07:30:00Z"), combine(LocalDate(2026, 11, 24), LocalTime(8, 30), zone))
    }

    @Test
    fun combineAmbiguousTakesEarlier() {
        val zone = TimeZone.of("Europe/Berlin")
        assertEquals(Instant.parse("2026-10-25T00:30:00Z"), combine(LocalDate(2026, 10, 25), LocalTime(2, 30), zone))
    }

    @Test
    fun endAfterMidnight() {
        val zone = TimeZone.of("Europe/Berlin")
        val d = LocalDate(2026, 11, 24)
        assertEquals(Instant.parse("2026-11-25T00:30:00Z"), endInstant(d, LocalTime(22, 0), LocalTime(1, 30), zone))
        assertEquals(Instant.parse("2026-11-24T16:00:00Z"), endInstant(d, LocalTime(8, 0), LocalTime(17, 0), zone))
    }

    @Test
    fun datesOfOtherLanguages() {
        val d = kotlinx.datetime.LocalDate(2026, 11, 24)
        kotlin.test.assertEquals(d, parseDateInput("24/11/2026", 2026))
        kotlin.test.assertEquals(d, parseDateInput("24/11", 2026))
        kotlin.test.assertEquals(d, parseDateInput("24. 11. 2026", 2026))
        kotlin.test.assertNull(parseDateInput("11/24/2026", 2026))
    }
}
