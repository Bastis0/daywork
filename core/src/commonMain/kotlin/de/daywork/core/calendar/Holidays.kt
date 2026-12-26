package de.daywork.core.calendar

import de.daywork.core.model.State
import de.daywork.core.model.State.BB
import de.daywork.core.model.State.BE
import de.daywork.core.model.State.BW
import de.daywork.core.model.State.BY
import de.daywork.core.model.State.HB
import de.daywork.core.model.State.HE
import de.daywork.core.model.State.HH
import de.daywork.core.model.State.MV
import de.daywork.core.model.State.NI
import de.daywork.core.model.State.NW
import de.daywork.core.model.State.RP
import de.daywork.core.model.State.SH
import de.daywork.core.model.State.SL
import de.daywork.core.model.State.SN
import de.daywork.core.model.State.ST
import de.daywork.core.model.State.TH
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus

/** Statewide public holidays in Germany (no municipal holidays). Names are German display names. */
object Holidays {
    /** Gregorian Easter Sunday (anonymous Gregorian algorithm). */
    fun easterSunday(year: Int): LocalDate {
        val a = year % 19
        val b = year / 100
        val c = year % 100
        val d = b / 4
        val e = b % 4
        val f = (b + 8) / 25
        val g = (b - f + 1) / 3
        val h = (19 * a + b - d - g + 15) % 30
        val i = c / 4
        val k = c % 4
        val l = (32 + 2 * e + 2 * i - h - k) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val month = (h + l - 7 * m + 114) / 31
        val day = (h + l - 7 * m + 114) % 31 + 1
        return LocalDate(year, month, day)
    }

    fun of(year: Int, state: State): Map<LocalDate, String> {
        val easter = easterSunday(year)
        fun easter(offset: Int) = easter.plus(offset, DateTimeUnit.DAY)
        fun date(month: Int, day: Int) = LocalDate(year, month, day)
        val result = linkedMapOf<LocalDate, String>()
        fun add(date: LocalDate, name: String, vararg states: State, since: Int = Int.MIN_VALUE) {
            if (year >= since && (states.isEmpty() || state in states)) result[date] = name
        }

        add(date(1, 1), "Neujahr")
        add(date(1, 6), "Heilige Drei Könige", BW, BY, ST)
        add(date(3, 8), "Internationaler Frauentag", BE, since = 2019)
        add(date(3, 8), "Internationaler Frauentag", MV, since = 2023)
        add(easter(-2), "Karfreitag")
        add(easter, "Ostersonntag", BB)
        add(easter(1), "Ostermontag")
        add(date(5, 1), "Tag der Arbeit")
        if (year == 2020 || year == 2025) add(date(5, 8), "Tag der Befreiung", BE)
        add(easter(39), "Christi Himmelfahrt")
        add(easter(49), "Pfingstsonntag", BB)
        add(easter(50), "Pfingstmontag")
        add(easter(60), "Fronleichnam", BW, BY, HE, NW, RP, SL)
        add(date(8, 15), "Mariä Himmelfahrt", SL)
        add(date(9, 20), "Weltkindertag", TH, since = 2019)
        add(date(10, 3), "Tag der Deutschen Einheit")
        if (year == 2017) {
            add(date(10, 31), "Reformationstag")
        } else {
            add(date(10, 31), "Reformationstag", BB, MV, SN, ST, TH)
            add(date(10, 31), "Reformationstag", HB, HH, NI, SH, since = 2018)
        }
        add(date(11, 1), "Allerheiligen", BW, BY, NW, RP, SL)
        add(bussUndBettag(year), "Buß- und Bettag", SN)
        add(date(12, 25), "1. Weihnachtstag")
        add(date(12, 26), "2. Weihnachtstag")
        return result
    }

    fun isHoliday(date: LocalDate, state: State): Boolean = date in of(date.year, state)

    /** The Wednesday before 23 November. */
    private fun bussUndBettag(year: Int): LocalDate {
        val nov22 = LocalDate(year, 11, 22)
        val back = (nov22.dayOfWeek.isoDayNumber - 3 + 7) % 7
        return nov22.plus(-back, DateTimeUnit.DAY)
    }
}
