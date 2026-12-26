package de.daywork.app.format

import de.daywork.app.settings.HourFormat.DECIMAL
import de.daywork.app.ui.dialogs.parseDateInput
import de.daywork.core.calendar.Holidays
import de.daywork.core.model.AbsenceKind
import de.daywork.core.model.Place
import de.daywork.core.model.State
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlinx.datetime.LocalDate

class FormatLanguageTest {
    private val d = LocalDate(2026, 11, 24)
    private val mon = LocalDate(2026, 11, 23)
    private val sun = LocalDate(2026, 11, 29)

    @AfterTest fun reset() { Format.language = Language.DE }

    @Test
    fun resolvesDeviceLanguage() {
        assertEquals(Language.CS, resolveLanguage(null, "cs-CZ"))
        assertEquals(Language.DE, resolveLanguage(null, "de"))
        assertEquals(Language.EN, resolveLanguage(null, "fr-FR"))
        assertEquals(Language.DE, resolveLanguage(Language.DE, "en-US"))
    }

    @Test
    fun english() {
        Format.language = Language.EN
        assertEquals("Tuesday, 24 November", Format.dayTitle(d))
        assertEquals("Tue 24", Format.dayShort(d))
        assertEquals("Tue 24 Nov", Format.dayShortMonth(d))
        assertEquals("24/11/2026", Format.date(d))
        assertEquals("24/11", Format.dateNoYear(d))
        assertEquals("November 2026", Format.monthTitle(2026, 11))
        assertEquals("Week 48 · 23–29 Nov", Format.weekLabel(mon, sun))
        assertEquals("Week 49 · 30 Nov – 6 Dec", Format.weekLabel(LocalDate(2026, 11, 30), LocalDate(2026, 12, 6)))
        assertEquals("W48", Format.week(d))
        assertEquals("7.6 h", Format.duration(456, DECIMAL))
        assertEquals("2.1", Format.questHours(126))
        assertEquals("0.5", Format.days(0.5))
        assertEquals("Office", Format.place(Place.OFFICE))
        assertEquals("Home office", Format.place(Place.HOME))
        assertEquals("Mon–Fri 8:00", Format.weekSchedule(listOf(480, 480, 480, 480, 480, 0, 0)))
        assertEquals(listOf("Vacation", "Sick", "Child sick", "Time off in lieu"), AbsenceKind.entries.map { Format.absenceKind(it) })
    }

    @Test
    fun czech() {
        Format.language = Language.CS
        assertEquals("úterý 24. listopadu", Format.dayTitle(d))
        assertEquals("listopad 2026", Format.monthTitle(2026, 11))
        assertEquals("út 24.", Format.dayShort(d))
        assertEquals("út 24. 11.", Format.dayShortMonth(d))
        assertEquals("24.11.2026", Format.date(d))
        assertEquals("48. týden · 23.–29. 11.", Format.weekLabel(mon, sun))
        assertEquals("49. týden · 30. 11. – 6. 12.", Format.weekLabel(LocalDate(2026, 11, 30), LocalDate(2026, 12, 6)))
        assertEquals("7,6 h", Format.duration(456, DECIMAL))
        assertEquals("Kancelář", Format.place(Place.OFFICE))
        assertEquals("Home office", Format.place(Place.HOME))
        assertEquals(listOf("Dovolená", "Nemoc", "Nemoc dítěte", "Náhradní volno"), AbsenceKind.entries.map { Format.absenceKind(it) })
    }

    @Test
    fun holidaysTranslatedInEveryLanguage() {
        val names = State.entries.flatMap { s -> (2017..2026).flatMap { Holidays.of(it, s).values } }.toSet()
        for (l in listOf(Language.EN, Language.CS)) {
            Format.language = l
            for (n in names) assertNotEquals(n, Format.holiday(n), "$l $n")
        }
        Format.language = Language.DE
        for (n in names) assertEquals(n, Format.holiday(n))
    }

    @Test
    fun formattedDatesParseBack() {
        for (l in Language.entries) {
            Format.language = l
            assertEquals(d, parseDateInput(Format.date(d), 2000), "$l")
        }
    }
}
