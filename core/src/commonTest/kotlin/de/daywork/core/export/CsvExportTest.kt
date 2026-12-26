package de.daywork.core.export

import de.daywork.core.command.TestLog
import de.daywork.core.event.AbsenceSet
import de.daywork.core.event.FullDay
import de.daywork.core.event.TimeRange
import de.daywork.core.event.WorkCorrected
import de.daywork.core.event.WorkStarted
import de.daywork.core.event.WorkStopped
import de.daywork.core.event.WorkVoided
import de.daywork.core.importer.Csv
import de.daywork.core.importer.ImportCommands
import de.daywork.core.importer.ImportMappings
import de.daywork.core.importer.ImportPlanner
import de.daywork.core.importer.Issue
import de.daywork.core.importer.Outcome
import de.daywork.core.projection.Projection
import de.daywork.core.model.AbsenceKind
import de.daywork.core.model.EntityId
import de.daywork.core.model.Place
import de.daywork.core.report.PeriodKind
import de.daywork.core.report.PeriodReport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone

class CsvExportTest {
    private val zone = TimeZone.of("Europe/Berlin")
    private val now = Instant.parse("2026-11-24T10:00:00Z")
    private val labels = CsvLabels(
        listOf("Art", "Beginn Datum", "Beginn Zeit", "Ende Datum", "Ende Zeit", "Dauer", "Arbeitsort", "Gutgeschrieben", "Bearbeitet", "Notiz", "Hinweis"),
        "Arbeit", AbsenceKind.entries.associateWith { it.name }, mapOf(Place.OFFICE to "Büro", Place.HOME to "Homeoffice"), "ja", "nein", "Überschneidung", "läuft",
    )
    private val log = TestLog()
    private var n = 0
    private fun work(from: String, to: String?, place: Place? = null): EntityId {
        val id = EntityId("w${n++}")
        log.add(WorkStarted(id, Instant.parse(from), place), now)
        if (to != null) log.add(WorkStopped(id, Instant.parse(to)), now)
        return id
    }
    private fun absence(from: LocalDate, to: LocalDate, scope: de.daywork.core.event.Scope, credited: Boolean, note: String = "") =
        log.add(AbsenceSet(EntityId("a${n++}"), AbsenceKind.SICK, from, to, scope, credited, note), now)
    private fun bytes(from: LocalDate = nov(1), to: LocalDate = nov(30), sep: Char = ';') = CsvExport.write(log.projection, from, to, zone, now, labels, sep, notes = true)
    private fun rows(from: LocalDate = nov(1), to: LocalDate = nov(30)) = Csv.read("x", bytes(from, to)).rows.map { it.cells }
    private fun nov(d: Int) = LocalDate(2026, 11, d)

    @Test
    fun layout() {
        work("2026-11-23T07:00:00Z", "2026-11-23T11:30:05Z", Place.OFFICE)
        val text = bytes().decodeToString()
        assertEquals(
            "﻿Art;Beginn Datum;Beginn Zeit;Ende Datum;Ende Zeit;Dauer;Arbeitsort;Gutgeschrieben;Bearbeitet;Notiz;Hinweis\r\n" +
                "Arbeit;2026-11-23;08:00:00;2026-11-23;12:30:05;4:30:05;Büro;;nein;;\r\n",
            text,
        )
        assertTrue(bytes(sep = ',').decodeToString().startsWith("﻿Art,Beginn Datum,"))
    }

    @Test
    fun sectionsClippedToPeriod() {
        work("2026-11-22T22:00:00Z", "2026-11-23T01:00:00Z")   // 23:00–02:00
        assertEquals(listOf("2026-11-23", "00:00:00", "2026-11-23", "02:00:00", "2:00:00"), rows(nov(23), nov(23)).single().subList(1, 6))
        assertEquals(listOf("2026-11-22", "23:00:00", "2026-11-23", "00:00:00", "1:00:00"), rows(nov(22), nov(22)).single().subList(1, 6))
        assertEquals("3:00:00", rows().single()[5])
        assertEquals(emptyList(), rows(nov(24), nov(24)))
    }

    @Test
    fun overlapCountsOnce() {
        work("2026-11-23T07:00:00Z", "2026-11-23T11:00:00Z")
        work("2026-11-23T08:00:00Z", "2026-11-23T09:00:00Z")
        work("2026-11-23T10:00:00Z", "2026-11-23T12:00:00Z")
        val r = rows()
        assertEquals(listOf("4:00:00", "0:00:00", "1:00:00"), r.map { it[5] })
        assertEquals(listOf("", "Überschneidung", "Überschneidung"), r.map { it[10] })
        assertEquals(300, PeriodReport.of(log.projection, PeriodKind.MONTH, nov(1), zone, now).workMinutes)
    }

    @Test
    fun runningSectionMarked() {
        work("2026-11-24T08:00:00Z", null)
        assertEquals(listOf("2026-11-24", "09:00:00", "", "", "2:00:00"), rows().single().subList(1, 6))
        assertEquals("läuft", rows().single()[10])
    }

    @Test
    fun voidedLeftOutAndEditedMarked() {
        val a = work("2026-11-23T07:00:00Z", "2026-11-23T08:00:00Z")
        val b = work("2026-11-23T09:00:00Z", "2026-11-23T10:00:00Z")
        log.add(WorkVoided(a), now)
        log.add(WorkCorrected(b, end = Instant.parse("2026-11-23T11:00:00Z")), now)
        assertEquals(listOf("ja"), rows().map { it[8] })
        assertEquals("2:00:00", rows().single()[5])
    }

    @Test
    fun absencesOneRowPerDayAndCountedOnce() {
        absence(nov(19), nov(23), FullDay, true)                                                 // Thu, Fri, weekend, Mon
        absence(nov(20), nov(20), TimeRange(LocalTime(8, 0), LocalTime(10, 0)), true)           // inside the whole day
        absence(nov(24), nov(24), TimeRange(LocalTime(8, 0), LocalTime(10, 0)), true)
        absence(nov(24), nov(24), TimeRange(LocalTime(9, 0), LocalTime(11, 0)), true)
        absence(nov(25), nov(25), TimeRange(LocalTime(13, 0), LocalTime(15, 0)), false)
        val r = rows()
        assertEquals(
            listOf("2026-11-19 8:00:00", "2026-11-20 8:00:00", "2026-11-20 0:00:00", "2026-11-21 0:00:00", "2026-11-22 0:00:00", "2026-11-23 8:00:00",
                "2026-11-24 2:00:00", "2026-11-24 1:00:00", "2026-11-25 0:00:00"),
            r.map { "${it[1]} ${it[5]}" },
        )
        assertEquals("nein", r.last()[7])
        assertEquals(listOf("", ""), listOf(r[0][2], r[0][4]))
        assertEquals("SICK", r[0][0])
        assertEquals(2, rows(nov(23), nov(24)).count { it[0] == "SICK" && it[1] == "2026-11-24" })
    }

    @Test
    fun quotingAndFormulaInjection() {
        for ((note, expected) in listOf("=1+1" to "'=1+1", "+49" to "'+49", "-x" to "'-x", "@a" to "'@a", "a;b \"c\"\nd" to "a;b \"c\"\nd")) {
            val p = TestLog().add(AbsenceSet(EntityId("a"), AbsenceKind.SICK, nov(2), nov(2), FullDay, true, note), now).projection
            assertEquals(expected, Csv.read("x", CsvExport.write(p, nov(1), nov(30), zone, now, labels, ';', notes = true)).rows.single().cells[9])
        }
    }

    @Test
    fun ownExportCanBeMapped() {
        work("2026-11-23T07:00:00Z", "2026-11-23T11:00:00Z")
        assertTrue(ImportMappings.detect(Csv.read("x", bytes()), "Europe/Berlin").isComplete())
    }

    @Test
    fun notesOnlyWhenOn() {
        absence(nov(10), nov(10), FullDay, true, "Zahnarzt")
        val without = CsvExport.write(log.projection, nov(1), nov(30), zone, now, labels, ';', notes = false)
        assertEquals("", Csv.read("x", without).rows.single().cells[9])
        assertEquals("Zahnarzt", rows().single()[9])
    }

    @Test
    fun ownExportComesBackAsItWas() {
        work("2026-11-16T07:00:00Z", "2026-11-16T11:00:00Z")
        absence(nov(19), nov(22), FullDay, true)                                          // Thu to Sun
        absence(nov(17), nov(17), FullDay, false)
        absence(nov(18), nov(18), TimeRange(LocalTime(8, 0), LocalTime(10, 0)), false)
        absence(nov(26), nov(27), FullDay, true)                                          // planned
        val t = Csv.read("x", bytes())
        val m = ImportMappings.detect(t, "Europe/Berlin", mapOf("SICK" to AbsenceKind.SICK, "Nemoc" to AbsenceKind.SICK))
        assertEquals(1, m.rules.size)
        val plan = ImportPlanner.plan(listOf(t), m, emptyMap(), Projection.EMPTY, now)
        assertEquals(0, plan.open, plan.items.filter { it.outcome == Outcome.OPEN }.toString())
        val copy = TestLog().also { l -> ImportCommands.payloads(plan).forEach { l.add(it, now) } }.projection
        fun days(p: Projection) = p.absences.flatMap { a -> (a.fromDate.toEpochDays()..a.toDate.toEpochDays()).map { listOf(it, a.scope, a.credited, a.kind) } }.toSet()
        assertEquals(days(log.projection), days(copy))
        assertEquals(log.projection.sections.map { it.start to it.end }, copy.sections.map { it.start to it.end })
        // Into the same DayWork again: nothing new.
        assertTrue(ImportPlanner.plan(listOf(t), m, emptyMap(), log.projection, now).items.all { it.outcome == Outcome.DUPLICATE })
    }

    @Test
    fun dayWithoutTimesIsNoWork() {
        val t = Csv.read("x", "Art;Beginn Datum;Beginn Zeit;Ende Datum;Ende Zeit;Dauer;Gutgeschrieben\nArbeit;2026-11-16;;2026-11-16;;8:00:00;\n".encodeToByteArray())
        val i = ImportPlanner.plan(listOf(t), ImportMappings.detect(t, "Europe/Berlin"), emptyMap(), Projection.EMPTY, now).items.single()
        assertEquals(setOf(Issue.UNREADABLE), i.issues)
    }
}
