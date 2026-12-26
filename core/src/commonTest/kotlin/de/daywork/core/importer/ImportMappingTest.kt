package de.daywork.core.importer

import de.daywork.core.model.AbsenceKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ImportMappingTest {
    private val toggl = "User,Email,Client,Project,Task,Description,Billable,Start date,Start time,End date,End time,Duration,Tags"
    private fun table(vararg lines: String) = Csv.read("a.csv", lines.joinToString("\n").encodeToByteArray())

    @Test
    fun togglPreset() {
        val t = table(toggl, "M,m@x,,Arbeit,,,No,2024-02-13,08:00:00,2024-02-13,12:00:00,04:00:00,Taegliche Arbeit")
        val m = ImportMappings.detect(t, "Europe/Prague")
        assertTrue(ImportMappings.isToggl(t.header))
        assertTrue(m.isComplete())
        assertEquals(Field.entries.toSet(), m.columns.keys)
        assertEquals(7, m.columns[Field.START_DATE])
        assertEquals(12, m.columns[Field.TAGS])
        assertEquals(DateOrder.YMD, m.dateOrder)
        assertEquals("Europe/Berlin", m.zoneId)
        assertEquals(Target.Work, m.fallback)
        assertEquals(
            listOf(
                ImportRule(Field.TAGS, "Kindkrank", Target.Absence(AbsenceKind.CHILD_SICK)),
                ImportRule(Field.TAGS, "Krank", Target.Absence(AbsenceKind.SICK)),
                ImportRule(Field.PROJECT, "Krank", Target.Absence(AbsenceKind.SICK)),
                ImportRule(Field.TAGS, "Urlaub", Target.Absence(AbsenceKind.VACATION)),
                ImportRule(Field.DESCRIPTION, "#Feiertag", Target.Holiday),
            ),
            m.rules,
        )
    }

    @Test
    fun firstRuleWinsIgnoringCaseAndSplittingTags() {
        val t = table(toggl)
        val m = ImportMappings.detect(t, "Europe/Berlin")
        fun target(project: String, desc: String, tags: String) =
            m.target(CsvRow("a", 2, listOf("", "", "", project, "", desc, "", "", "", "", "", "", tags)))
        assertEquals(Target.Absence(AbsenceKind.CHILD_SICK), target("Krank", "", "Taegliche Arbeit, kindkrank"))
        assertEquals(Target.Absence(AbsenceKind.SICK), target("KRANK", "", ""))
        assertEquals(Target.Absence(AbsenceKind.SICK), target("Arbeit", "", "Krank"))
        assertEquals(Target.Absence(AbsenceKind.VACATION), target("Arbeit", "", "Urlaub"))
        assertEquals(Target.Holiday, target("Arbeit", " #Feiertag ", ""))
        assertEquals(Target.Work, target("Arbeit", "#", ""))
        assertEquals(Target.Work, target("Arbeit", "@", "Krankenkasse"))
    }

    @Test
    fun germanHeaderDetected() {
        val m = ImportMappings.detect(table("Datum;Beginn;Ende;Dauer;Projekt;Beschreibung", "24.11.2026;8:00;12:00;4:00;x;y"), "Europe/Vienna")
        assertEquals(mapOf(Field.START_DATE to 0, Field.START_TIME to 1, Field.END_TIME to 2, Field.DURATION to 3, Field.PROJECT to 4, Field.DESCRIPTION to 5), m.columns)
        assertEquals(DateOrder.DMY, m.dateOrder)
        assertEquals("Europe/Vienna", m.zoneId)
        assertEquals(emptyList(), m.rules)
        assertTrue(m.isComplete())
    }

    @Test
    fun dateOrderDetected() {
        fun order(vararg d: String) = ImportMappings.detect(table("Date;Start;End", *d.map { "$it;8:00;9:00" }.toTypedArray()), "Europe/Berlin").dateOrder
        assertEquals(DateOrder.DMY, order("01/02/2024", "13/02/2024"))
        assertEquals(DateOrder.MDY, order("01/02/2024", "02/13/2024"))
        assertEquals(DateOrder.DMY, order("01/02/2024"))
        assertEquals(DateOrder.YMD, order("2024-02-13"))
        assertEquals(DateOrder.YMD, order("2024/02/13 08:00"))
        assertEquals(DateOrder.DMY, order())
    }

    @Test
    fun unknownHeaderGivesIncompleteMapping() {
        val m = ImportMappings.detect(table("foo,bar", "1,2"), "Europe/Berlin")
        assertEquals(emptyMap(), m.columns)
        assertFalse(m.isComplete())
    }

    @Test
    fun completeNeedsDateAndEndOrDuration() {
        val m = ImportMapping(mapOf(Field.START_DATE to 0), DateOrder.YMD, "Europe/Berlin", emptyList(), Target.Work)
        assertFalse(m.isComplete())
        assertTrue(m.copy(columns = m.columns + (Field.DURATION to 1)).isComplete())
        assertTrue(m.copy(columns = m.columns + (Field.END_TIME to 1)).isComplete())
        assertFalse(m.copy(columns = mapOf(Field.END_TIME to 1)).isComplete())
        assertFalse(m.copy(columns = m.columns + (Field.END_TIME to 1), zoneId = "Mars/Base").isComplete())
    }

    @Test
    fun valuesWithCounts() {
        val t = table(toggl, "M,,,Arbeit,,,,,,,,,\"A, B\"", "M,,,Krank,,,,,,,,,A", "M,,,Arbeit,,,,,,,,,")
        val m = ImportMappings.detect(t, "Europe/Berlin")
        assertEquals(listOf("Arbeit" to 2, "Krank" to 1), ImportMappings.values(t, m, Field.PROJECT))
        assertEquals(listOf("A" to 2, "B" to 1), ImportMappings.values(t, m, Field.TAGS))
        assertEquals(emptyList(), ImportMappings.values(t, m.copy(columns = emptyMap()), Field.TAGS))
    }
}
