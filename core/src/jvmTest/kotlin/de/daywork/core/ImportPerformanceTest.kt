package de.daywork.core

import de.daywork.core.command.TestLog
import de.daywork.core.event.WorkStarted
import de.daywork.core.event.WorkStopped
import de.daywork.core.importer.ImportMappings
import de.daywork.core.importer.ImportPlanner
import de.daywork.core.importer.Outcome
import de.daywork.core.importer.togglRow
import de.daywork.core.importer.togglTable
import de.daywork.core.model.EntityId
import java.lang.management.ManagementFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.plus

class ImportPerformanceTest {
    @Test
    fun plans10kRowsUnderOneSecond() {
        val rows = List(10_000) { i ->
            val d = LocalDate(1990, 1, 1).plus(i, DateTimeUnit.DAY)
            togglRow("$d 08:00:00", "$d 12:00:00", "04:00:00")
        }
        val first = Instant.parse("2010-01-01T14:00:00Z")
        val existing = TestLog().add((0 until 3_000).flatMap { i ->
            val id = EntityId.random()
            listOf(WorkStarted(id, first + i.days, null), WorkStopped(id, first + i.days + 1.hours))
        }, Instant.parse("2026-01-01T00:00:00Z")).projection
        val t = togglTable(*rows.toTypedArray())
        val m = ImportMappings.detect(t, "Europe/Berlin")
        val threads = ManagementFactory.getThreadMXBean()
        val before = threads.currentThreadCpuTime
        val p = ImportPlanner.plan(listOf(t), m, emptyMap(), existing, Instant.parse("2026-11-24T10:00:00Z"))
        val ms = (threads.currentThreadCpuTime - before) / 1_000_000
        println("ImportPerformanceTest: $ms ms cpu")
        assertEquals(10_000, p.count(Outcome.IMPORT))
        assertTrue(ms < 1000, "took $ms ms")
    }

    @Test
    fun import4000EventsUnderTwoSeconds() {
        val dir = TempDir()
        try {
            val rows = List(2_000) { i -> LocalDate(2020, 1, 1).plus(i, DateTimeUnit.DAY).let { d -> togglRow("$d 08:00:00", "$d 12:00:00", "04:00:00") } }
            val t = togglTable(*rows.toTypedArray())
            val zone = kotlinx.datetime.TimeZone.of("Europe/Berlin")
            val clock = de.daywork.core.sync.FakeClock()
            val core = DayWorkCore(de.daywork.core.store.FileEventStore(dir.path, de.daywork.core.model.DeviceId("T_0001"), zone), zone, clock)
            val payloads = de.daywork.core.importer.ImportCommands.payloads(
                ImportPlanner.plan(listOf(t), ImportMappings.detect(t, "Europe/Berlin"), emptyMap(), core.projection, clock.now()))
            val took = kotlin.time.measureTime { core.execute(payloads, "import-2026-11-24-090000.jsonl") }
            println("import4000Events: $took")
            assertEquals(2_000, core.projection.sections.size)
            assertTrue(took.inWholeMilliseconds < 2_000, "took $took")
        } finally {
            dir.delete()
        }
    }
}
