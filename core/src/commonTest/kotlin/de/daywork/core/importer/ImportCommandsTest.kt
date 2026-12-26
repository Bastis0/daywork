package de.daywork.core.importer

import de.daywork.core.DayWorkCore
import de.daywork.core.TempDir
import de.daywork.core.command.AbsenceCommands
import de.daywork.core.command.WorkCommands
import de.daywork.core.event.AbsenceSet
import de.daywork.core.event.FullDay
import de.daywork.core.event.TimeRange
import de.daywork.core.event.WorkStarted
import de.daywork.core.event.WorkStopped
import de.daywork.core.model.AbsenceKind
import de.daywork.core.model.DeviceId
import de.daywork.core.projection.Projection
import de.daywork.core.store.FileEventStore
import de.daywork.core.sync.FakeClock
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone

class ImportCommandsTest {
    private val dir = TempDir()
    private val zone = TimeZone.of("Europe/Berlin")
    private val clock = FakeClock(Instant.parse("2026-11-24T10:00:00Z"))
    private val core = DayWorkCore(FileEventStore(dir.path, DeviceId("Test_0001"), zone), zone, clock)

    @AfterTest fun cleanUp() = dir.delete()

    private val table = togglTable(
        togglRow("2024-02-13 08:00:00", "2024-02-13 12:00:00", "04:00:00"),
        togglRow("2024-02-14 08:00:00", "2024-02-14 16:00:00", "08:00:00", project = "Krank", tags = ""),
        togglRow("2024-03-14 08:00:00", "2024-03-14 10:00:00", "02:00:00", project = "Krank", tags = "Kindkrank"),
        togglRow("2024-05-01 08:00:00", "2024-05-01 16:00:00", "08:00:00", description = "#Feiertag"),
    )
    private val mapping = ImportMappings.detect(table, "Europe/Berlin")
    private fun plan(p: Projection = core.projection) = ImportPlanner.plan(listOf(table), mapping, emptyMap(), p, clock.now())

    @Test
    fun workBecomesStartAndStopAbsencesAreCreditedByDefaultRule() {
        val plan = plan()
        val (work, sick, child) = plan.items
        assertEquals(
            listOf(
                WorkStarted(work.key, work.start!!, null), WorkStopped(work.key, work.end!!),
                AbsenceSet(sick.key, AbsenceKind.SICK, LocalDate(2024, 2, 14), LocalDate(2024, 2, 14), FullDay, true),
                AbsenceSet(child.key, AbsenceKind.CHILD_SICK, LocalDate(2024, 3, 14), LocalDate(2024, 3, 14), TimeRange(LocalTime(8, 0), LocalTime(10, 0)), false),
            ),
            ImportCommands.payloads(plan),
        )
        core.execute(ImportCommands.payloads(plan))
        val s = core.projection.sections.single()
        assertNull(s.place)
        assertFalse(s.edited)
    }

    @Test
    fun openItemsBlockImport() {
        val t = togglTable(togglRow("2024-02-13 08:00:00", "2024-02-14 14:00:00", "30:00:00"))
        assertFailsWith<IllegalArgumentException> { ImportCommands.payloads(ImportPlanner.plan(listOf(t), mapping, emptyMap(), Projection.EMPTY, clock.now())) }
    }

    @Test
    fun reimportKeepsVoidedAndCorrected() {
        core.execute(ImportCommands.payloads(plan()))
        val section = core.projection.sections.single()
        val sick = core.projection.absences.first { it.kind == AbsenceKind.SICK }
        clock.now += 1.minutes
        core.execute(WorkCommands.correct(core.projection, section.id, end = Instant.parse("2024-02-13T10:00:00Z")))
        core.execute(AbsenceCommands.void(core.projection, sick.id))
        val before = core.projection
        assertEquals(3, plan().count(Outcome.DUPLICATE))
        core.execute(ImportCommands.payloads(plan()))
        assertEquals(before, core.projection)
        core.execute(WorkCommands.void(core.projection, section.id, ""))
        assertEquals(3, plan().count(Outcome.DUPLICATE))
        assertEquals(emptyList(), ImportCommands.payloads(plan()))
    }

    @Test
    fun correctedEntryFileImportedAgainAfterRestart() {
        core.execute(ImportCommands.payloads(plan()), file = "import-2026-11-24-110000.jsonl")
        val again = DayWorkCore(FileEventStore(dir.path, DeviceId("Test_0001"), zone), zone, clock)
        assertEquals(core.projection, again.projection)
        assertEquals(3, plan(again.projection).count(Outcome.DUPLICATE))
    }
}
