package de.daywork.app.format

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.daywork.app.settings.HourFormat
import de.daywork.core.model.AbsenceKind
import de.daywork.core.model.Place
import kotlin.math.abs
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.number
import kotlinx.datetime.plus

/** Number and date patterns and the few fixed words that code outside composables needs, per [language]. */
object Format {
    /** Observable: composables that format something recompose when it changes. Set by AppState only. */
    var language: Language by mutableStateOf(Language.DE)

    private const val MINUS = "−"

    private class Words(
        val weekdays: List<String>, val weekdaysShort: List<String>,
        val months: List<String>, val monthsShort: List<String>,
        val office: String, val absences: Map<AbsenceKind, String>, val comma: Char,
    )

    private val german = Words(
        listOf("Montag", "Dienstag", "Mittwoch", "Donnerstag", "Freitag", "Samstag", "Sonntag"),
        listOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"),
        listOf("Januar", "Februar", "März", "April", "Mai", "Juni", "Juli", "August", "September", "Oktober", "November", "Dezember"),
        listOf("Jan", "Feb", "Mär", "Apr", "Mai", "Jun", "Jul", "Aug", "Sep", "Okt", "Nov", "Dez"),
        "Büro",
        mapOf(AbsenceKind.VACATION to "Urlaub", AbsenceKind.SICK to "Krank", AbsenceKind.CHILD_SICK to "Kind krank",
            AbsenceKind.OVERTIME_COMP to "Überstunden-Ausgleich"),
        ',',
    )
    private val english = Words(
        listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"),
        listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"),
        listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December"),
        listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"),
        "Office",
        mapOf(AbsenceKind.VACATION to "Vacation", AbsenceKind.SICK to "Sick", AbsenceKind.CHILD_SICK to "Child sick",
            AbsenceKind.OVERTIME_COMP to "Time off in lieu"),
        '.',
    )
    private val czech = Words(
        listOf("pondělí", "úterý", "středa", "čtvrtek", "pátek", "sobota", "neděle"),
        listOf("po", "út", "st", "čt", "pá", "so", "ne"),
        listOf("leden", "únor", "březen", "duben", "květen", "červen", "červenec", "srpen", "září", "říjen", "listopad", "prosinec"),
        listOf("led", "úno", "bře", "dub", "kvě", "čvn", "čvc", "srp", "zář", "říj", "lis", "pro"),
        "Kancelář",
        mapOf(AbsenceKind.VACATION to "Dovolená", AbsenceKind.SICK to "Nemoc", AbsenceKind.CHILD_SICK to "Nemoc dítěte",
            AbsenceKind.OVERTIME_COMP to "Náhradní volno"),
        ',',
    )
    private val csMonthsGenitive = listOf("ledna", "února", "března", "dubna", "května", "června", "července", "srpna", "září",
        "října", "listopadu", "prosince")

    private val words: Words get() = when (language) { Language.DE, Language.BAR -> german; Language.EN -> english; Language.CS -> czech }

    fun duration(minutes: Int, f: HourFormat): String {
        val sign = if (minutes < 0) MINUS else ""
        val m = abs(minutes)
        return when (f) {
            HourFormat.CLOCK -> "$sign${m / 60}:${(m % 60).toString().padStart(2, '0')}"
            HourFormat.DECIMAL -> {
                val tenths = (m * 10 + 30) / 60
                val s = if (tenths == 0) "" else sign
                "$s${tenths / 10}${words.comma}${tenths % 10} h"
            }
        }
    }

    fun diff(minutes: Int, f: HourFormat): String = when {
        minutes > 0 -> "+" + duration(minutes, f)
        minutes < 0 -> duration(minutes, f)
        else -> "±" + duration(0, f)
    }

    fun time(t: LocalTime, clock24h: Boolean): String {
        val mm = t.minute.toString().padStart(2, '0')
        if (clock24h) return "${t.hour.toString().padStart(2, '0')}:$mm"
        val h = if (t.hour % 12 == 0) 12 else t.hour % 12
        return "$h:$mm ${if (t.hour < 12) "AM" else "PM"}"
    }

    /** `15:30–17:00`, `3:30 PM–5:00 PM` */
    fun timeRange(from: LocalTime, to: LocalTime, clock24h: Boolean) = "${time(from, clock24h)}–${time(to, clock24h)}"

    fun weekdayName(d: LocalDate) = words.weekdays[d.dayOfWeek.isoDayNumber - 1]
    fun weekdayShort(d: LocalDate) = words.weekdaysShort[d.dayOfWeek.isoDayNumber - 1]
    /** Monday first. */
    val weekdaysShort: List<String> get() = words.weekdaysShort
    fun monthName(month: Int) = words.months[month - 1]
    fun monthShort(month: Int) = words.monthsShort[month - 1]

    /** `Dienstag, 24. November`, `Tuesday, 24 November`, `úterý 24. listopadu` */
    fun dayTitle(d: LocalDate) = when (language) {
        Language.DE, Language.BAR -> "${weekdayName(d)}, ${d.day}. ${monthName(d.month.number)}"
        Language.EN -> "${weekdayName(d)}, ${d.day} ${monthName(d.month.number)}"
        Language.CS -> "${weekdayName(d)} ${d.day}. ${csMonthsGenitive[d.month.number - 1]}"
    }

    /** `24.`, English `24` */
    private fun dayNumber(d: LocalDate) = if (language == Language.EN) "${d.day}" else "${d.day}."

    /** `24. Nov`, `24 Nov`, `24. 11.` */
    private fun dayMonth(d: LocalDate) = "${dayNumber(d)} ${monthInDate(d)}"
    private fun monthInDate(d: LocalDate) = if (language == Language.CS) "${d.month.number}." else monthShort(d.month.number)

    /** `Di 24.`, `Tue 24` */
    fun dayShort(d: LocalDate) = "${weekdayShort(d)} ${dayNumber(d)}"

    /** `Fr 4.12.`, `Fri 4/12`, `pá 4.12.`: weekday with a short numeric date. */
    fun weekdayDate(d: LocalDate) = "${weekdayShort(d)} " + if (language == Language.EN) "${d.day}/${d.month.number}" else "${d.day}.${d.month.number}."

    /** `Di 24. Nov`, `Tue 24 Nov`, `út 24. 11.` */
    fun dayShortMonth(d: LocalDate) = "${weekdayShort(d)} ${dayMonth(d)}"

    /** `24.11.2026`, English day-first `24/11/2026`; always readable by parseDateInput. */
    fun date(d: LocalDate) = if (language == Language.EN) "${dateNoYear(d)}/${d.year}" else "${dateNoYear(d)}${d.year}"

    /** `24.11.`, English `24/11` */
    fun dateNoYear(d: LocalDate): String {
        val dd = d.day.toString().padStart(2, '0')
        val mm = d.month.number.toString().padStart(2, '0')
        return if (language == Language.EN) "$dd/$mm" else "$dd.$mm."
    }

    fun monthTitle(year: Int, month: Int) = "${monthName(month)} $year"

    /** ISO 8601 week number. */
    fun isoWeek(d: LocalDate): Int {
        val thursday = d.plus(4 - d.dayOfWeek.isoDayNumber, DateTimeUnit.DAY)
        return (thursday.dayOfYear - 1) / 7 + 1
    }

    /** `KW 48`, `W48`, `48. týden` */
    fun week(d: LocalDate) = when (language) {
        Language.DE, Language.BAR -> "KW ${isoWeek(d)}"
        Language.EN -> "W${isoWeek(d)}"
        Language.CS -> "${isoWeek(d)}. týden"
    }

    /** `KW 48 · 23.–29. Nov`, across months `KW 49 · 30. Nov – 6. Dez`. */
    fun weekLabel(from: LocalDate, to: LocalDate): String {
        val range = if (from.month == to.month) "${dayNumber(from)}–${dayMonth(to)}" else "${dayMonth(from)} – ${dayMonth(to)}"
        val week = if (language == Language.EN) "Week ${isoWeek(from)}" else week(from)
        return "$week · $range"
    }

    fun place(p: Place?) = when (p) {
        Place.OFFICE -> words.office
        Place.HOME -> if (language == Language.DE || language == Language.BAR) "Homeoffice" else "Home office"
        null -> "–"
    }

    /** Names of the absences in all languages (a file may have been exported in another one). */
    val absenceKindNames: Map<String, AbsenceKind> get() =
        listOf(german, english, czech).flatMap { w -> w.absences.map { (k, name) -> name to k } }.toMap()

    fun absenceKind(k: AbsenceKind) = words.absences.getValue(k)

    /** Display name of a holiday; [germanName] as in `Holidays`. Unknown names stay as they are. */
    fun holiday(germanName: String): String = when (language) {
        Language.DE, Language.BAR -> germanName
        Language.EN -> holidays[germanName]?.first ?: germanName
        Language.CS -> holidays[germanName]?.second ?: germanName
    }

    private val holidays = mapOf(
        "Neujahr" to ("New Year's Day" to "Nový rok"),
        "Heilige Drei Könige" to ("Epiphany" to "Tři králové"),
        "Internationaler Frauentag" to ("International Women's Day" to "Mezinárodní den žen"),
        "Karfreitag" to ("Good Friday" to "Velký pátek"),
        "Ostersonntag" to ("Easter Sunday" to "Velikonoční neděle"),
        "Ostermontag" to ("Easter Monday" to "Velikonoční pondělí"),
        "Tag der Arbeit" to ("Labour Day" to "Svátek práce"),
        "Tag der Befreiung" to ("Liberation Day" to "Den osvobození"),
        "Christi Himmelfahrt" to ("Ascension Day" to "Nanebevstoupení Páně"),
        "Pfingstsonntag" to ("Whit Sunday" to "Svatodušní neděle"),
        "Pfingstmontag" to ("Whit Monday" to "Svatodušní pondělí"),
        "Fronleichnam" to ("Corpus Christi" to "Boží tělo"),
        "Mariä Himmelfahrt" to ("Assumption Day" to "Nanebevzetí Panny Marie"),
        "Weltkindertag" to ("World Children's Day" to "Světový den dětí"),
        "Tag der Deutschen Einheit" to ("German Unity Day" to "Den německé jednoty"),
        "Reformationstag" to ("Reformation Day" to "Den reformace"),
        "Allerheiligen" to ("All Saints' Day" to "Svátek Všech svatých"),
        "Buß- und Bettag" to ("Day of Repentance and Prayer" to "Den pokání a modliteb"),
        "1. Weihnachtstag" to ("Christmas Day" to "1. svátek vánoční"),
        "2. Weihnachtstag" to ("Boxing Day" to "2. svátek vánoční"),
    )

    /** `1`, `0,5`, `2,25` */
    fun days(v: Double): String {
        val hundredths = kotlin.math.round(v * 100).toLong()
        val whole = hundredths / 100
        val frac = (hundredths % 100).toString().padStart(2, '0').trimEnd('0')
        return if (frac.isEmpty()) "$whole" else "$whole${words.comma}$frac"
    }

    /** `Urlaub 1 · Krank 1 · Kind krank 0,5` in enum order, zero entries left out. */
    fun absenceDays(map: Map<AbsenceKind, Double>): String =
        AbsenceKind.entries.filter { (map[it] ?: 0.0) > 0 }.joinToString(" · ") { "${absenceKind(it)} ${days(map.getValue(it))}" }

    fun stateName(s: de.daywork.core.model.State) = when (s) {
        de.daywork.core.model.State.BW -> "Baden-Württemberg"
        de.daywork.core.model.State.BY -> "Bayern"
        de.daywork.core.model.State.BE -> "Berlin"
        de.daywork.core.model.State.BB -> "Brandenburg"
        de.daywork.core.model.State.HB -> "Bremen"
        de.daywork.core.model.State.HH -> "Hamburg"
        de.daywork.core.model.State.HE -> "Hessen"
        de.daywork.core.model.State.MV -> "Mecklenburg-Vorpommern"
        de.daywork.core.model.State.NI -> "Niedersachsen"
        de.daywork.core.model.State.NW -> "Nordrhein-Westfalen"
        de.daywork.core.model.State.RP -> "Rheinland-Pfalz"
        de.daywork.core.model.State.SL -> "Saarland"
        de.daywork.core.model.State.SN -> "Sachsen"
        de.daywork.core.model.State.ST -> "Sachsen-Anhalt"
        de.daywork.core.model.State.SH -> "Schleswig-Holstein"
        de.daywork.core.model.State.TH -> "Thüringen"
    }

    /** `Mo–Fr 8:00` or `Mo–Do 8:00, Fr 6:00` for a week of soll minutes (Mon..Sun). */
    fun weekSchedule(minutes: List<Int>): String {
        val names = weekdaysShort
        val parts = mutableListOf<String>()
        var i = 0
        while (i < 7) {
            if (minutes[i] == 0) { i++; continue }
            var j = i
            while (j + 1 < 7 && minutes[j + 1] == minutes[i]) j++
            val days = if (j == i) names[i] else "${names[i]}–${names[j]}"
            parts += "$days ${duration(minutes[i], HourFormat.CLOCK)}"
            i = j + 1
        }
        return parts.joinToString(", ").ifEmpty { "–" }
    }

    /** Topic hours with one decimal, rounded half up ("2,1"). */
    fun questHours(minutes: Int): String {
        val tenths = (minutes * 10 + 30) / 60
        return "${tenths / 10}${words.comma}${tenths % 10}"
    }
}
