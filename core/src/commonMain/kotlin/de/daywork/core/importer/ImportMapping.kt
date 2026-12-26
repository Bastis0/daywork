package de.daywork.core.importer

import de.daywork.core.model.AbsenceKind
import kotlinx.datetime.TimeZone

enum class Field { START_DATE, START_TIME, END_DATE, END_TIME, DURATION, PROJECT, TAGS, DESCRIPTION }

enum class DateOrder { YMD, DMY, MDY }

/** What a row becomes. */
sealed interface Target {
    data object Work : Target
    data class Absence(val kind: AbsenceKind) : Target

    /** Public holidays come from the calendar; other days need a decision. */
    data object Holiday : Target
    data object Skip : Target
}

/** If [field] is [value] (ignoring case; one of the tags for [Field.TAGS]) the row becomes [target]. */
data class ImportRule(val field: Field, val value: String, val target: Target)

data class ImportMapping(
    /** Column index per field. */
    val columns: Map<Field, Int>,
    val dateOrder: DateOrder,
    /** Zone the file's local times are meant in. */
    val zoneId: String,
    /** First match wins. */
    val rules: List<ImportRule>,
    val fallback: Target,
    /** "Credited" column of DayWork's own export; only such files may hold whole days without times. */
    val creditedColumn: Int? = null,
) {
    /** The start time may be missing: the date cell can hold it. */
    fun isComplete(): Boolean = Field.START_DATE in columns && (Field.END_TIME in columns || Field.DURATION in columns) &&
        runCatching { TimeZone.of(zoneId) }.isSuccess

    /** Trimmed cell, empty if the column is not assigned or missing. */
    fun cell(row: CsvRow, f: Field): String = columns[f]?.let { row.cells.getOrNull(it) }?.trim().orEmpty()

    fun credited(row: CsvRow): Boolean? = when (creditedColumn?.let { row.cells.getOrNull(it) }?.trim()?.lowercase()) {
        "ja", "yes", "ano" -> true
        "nein", "no", "ne" -> false
        else -> null
    }

    fun target(row: CsvRow): Target = rules.firstOrNull { r -> values(row, r.field).any { it.equals(r.value.trim(), ignoreCase = true) } }?.target ?: fallback

    internal fun values(row: CsvRow, f: Field): List<String> =
        (if (f == Field.TAGS) cell(row, f).split(',').map { it.trim() } else listOf(cell(row, f))).filter { it.isNotEmpty() }
}

object ImportMappings {
    private val names: Map<Field, List<String>> = mapOf(
        Field.START_DATE to listOf("start date", "startdatum", "datum", "date", "beginn datum", "datum von", "začátek datum", "start"),
        Field.START_TIME to listOf("start time", "startzeit", "beginn", "beginn zeit", "von", "start", "from", "začátek", "začátek čas"),
        Field.END_DATE to listOf("end date", "enddatum", "ende datum", "datum bis", "konec datum"),
        Field.END_TIME to listOf("end time", "endzeit", "ende", "ende zeit", "bis", "end", "stop", "to", "konec", "konec čas"),
        Field.DURATION to listOf("duration", "dauer", "trvání", "délka"),
        Field.PROJECT to listOf("project", "projekt", "art", "type", "druh"),
        Field.TAGS to listOf("tags", "tag", "schlagworte", "štítky"),
        Field.DESCRIPTION to listOf("description", "beschreibung", "notiz", "note", "popis", "poznámka"),
    )

    private val creditedNames = setOf("gutgeschrieben", "credited", "započteno")

    private val togglHeader = listOf("Project", "Description", "Start date", "Start time", "End date", "End time", "Duration", "Tags")

    private val togglRules = listOf(
        ImportRule(Field.TAGS, "Kindkrank", Target.Absence(AbsenceKind.CHILD_SICK)),
        ImportRule(Field.TAGS, "Krank", Target.Absence(AbsenceKind.SICK)),
        ImportRule(Field.PROJECT, "Krank", Target.Absence(AbsenceKind.SICK)),
        ImportRule(Field.TAGS, "Urlaub", Target.Absence(AbsenceKind.VACATION)),
        ImportRule(Field.DESCRIPTION, "#Feiertag", Target.Holiday),
    )

    fun isToggl(header: List<String>): Boolean = header.containsAll(togglHeader)

    /**
     * Best guess from the column names and the dates; possibly incomplete. Toggl files get the Toggl preset, DayWork's
     * own export its [kinds] (names of the absences in all languages).
     */
    fun detect(t: CsvTable, defaultZone: String, kinds: Map<String, AbsenceKind> = emptyMap()): ImportMapping {
        val toggl = isToggl(t.header)
        val lower = t.header.map { it.lowercase() }
        val columns = mutableMapOf<Field, Int>()
        for ((field, candidates) in names) {
            candidates.map { lower.indexOf(it) }.firstOrNull { it >= 0 && it !in columns.values }?.let { columns[field] = it }
        }
        val own = lower.indexOfFirst { it in creditedNames }.takeIf { it >= 0 && !toggl && Field.PROJECT in columns }
        val ownRules = kinds.map { (name, kind) -> ImportRule(Field.PROJECT, name, Target.Absence(kind)) }
            .filter { r -> t.rows.any { row -> columns[Field.PROJECT]?.let { row.cells.getOrNull(it) }?.trim().equals(r.value, ignoreCase = true) } }
        // A lone "Start" column holds date and time; "Date" + "Start" are two columns (names are tried in order).
        return ImportMapping(
            columns, dateOrder(t, columns[Field.START_DATE]), if (toggl) "Europe/Berlin" else defaultZone,
            if (toggl) togglRules else if (own != null) ownRules else emptyList(), Target.Work, own,
        )
    }

    private val slashDate = Regex("""^(\d{1,2})[/.\-](\d{1,2})[/.\-]\d{2,4}\b.*""")

    private fun dateOrder(t: CsvTable, column: Int?): DateOrder {
        val dates = t.rows.mapNotNull { r -> column?.let { r.cells.getOrNull(it)?.trim() } }.filter { it.isNotEmpty() }
        if (dates.any { Regex("""^\d{4}\D.*""").matches(it) }) return DateOrder.YMD
        val parts = dates.mapNotNull { slashDate.matchEntire(it)?.groupValues }
        return if (parts.any { it[2].toInt() > 12 } && parts.none { it[1].toInt() > 12 }) DateOrder.MDY else DateOrder.DMY
    }

    /** The dates would also be valid with day and month swapped. */
    fun dateOrderAmbiguous(t: CsvTable, m: ImportMapping): Boolean {
        if (m.dateOrder == DateOrder.YMD) return false
        val parts = t.rows.mapNotNull { slashDate.matchEntire(m.cell(it, Field.START_DATE))?.groupValues }
        return parts.isNotEmpty() && parts.none { it[1].toInt() > 12 || it[2].toInt() > 12 } && parts.any { it[1] != it[2] }
    }

    /** Distinct values of a column with their number of rows, most frequent first (tags one by one). */
    fun values(t: CsvTable, m: ImportMapping, f: Field): List<Pair<String, Int>> =
        t.rows.flatMap { m.values(it, f) }.groupingBy { it }.eachCount().toList().sortedWith(compareBy({ -it.second }, { it.first }))
}
