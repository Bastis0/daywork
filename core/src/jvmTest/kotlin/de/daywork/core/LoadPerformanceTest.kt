package de.daywork.core

import de.daywork.core.event.Event
import de.daywork.core.event.EventCodec
import de.daywork.core.event.WorkStarted
import de.daywork.core.event.WorkStopped
import de.daywork.core.model.DeviceId
import de.daywork.core.model.EntityId
import de.daywork.core.report.PeriodKind
import de.daywork.core.store.FileEventStore
import java.lang.management.ManagementFactory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Instant
import kotlin.time.measureTime
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.writeString

class LoadPerformanceTest {
    private val dir = TempDir()
    private val zone = TimeZone.of("Europe/Berlin")
    private val device = DeviceId("Pixel-8_a3f2")

    @AfterTest
    fun cleanUp() = dir.delete()

    @Test
    fun loads50kEventsUnderOneSecond() {
        // 50,000 start/stop pairs spread over 5 years (~27 short sections per day), written as day files.
        val pairs = 50_000
        val first = Instant.parse("2021-01-01T06:00:00Z")
        val perDay = pairs / (5 * 365) + 1
        val byDay = linkedMapOf<LocalDate, StringBuilder>()
        var seq = 0L
        repeat(pairs) { i ->
            val start = first + (i / perDay).days + ((i % perDay) * 20).minutes
            val end = start + 15.minutes
            val section = EntityId.random()
            val date = start.toLocalDateTime(zone).date
            val sb = byDay.getOrPut(date) { StringBuilder() }
            sb.append(EventCodec.encodeLine(Event(EntityId.random(), device, ++seq, start, 60, WorkStarted(section, start, null)))).append('\n')
            sb.append(EventCodec.encodeLine(Event(EntityId.random(), device, ++seq, end, 60, WorkStopped(section, end)))).append('\n')
        }
        val events = Path(dir.path, "devices", device.value, "events")
        SystemFileSystem.createDirectories(events)
        byDay.forEach { (date, sb) -> SystemFileSystem.sink(Path(events, "$date.jsonl")).buffered().use { it.writeString(sb.toString()) } }

        val clock = object : Clock {
            override fun now() = Instant.parse("2025-12-31T12:00:00Z")
        }
        lateinit var core: DayWorkCore
        var yearWork = 0
        // CPU time of this thread is the gate: wall time varies when other builds share the machine.
        val threads = ManagementFactory.getThreadMXBean()
        val cpuBefore = threads.currentThreadCpuTime
        val load = measureTime { core = DayWorkCore(FileEventStore(dir.path, device, zone), zone, clock) }
        val year = measureTime { yearWork = core.period(PeriodKind.YEAR).workMinutes }
        val cpu = (threads.currentThreadCpuTime - cpuBefore).nanoseconds
        println("LoadPerformanceTest: ${2 * pairs} events in ${byDay.size} files, wall: load $load + period(YEAR) $year, cpu: $cpu")
        assertEquals(pairs, core.projection.sections.size)
        assertTrue(yearWork > 0)
        // Windows opens the many small files more slowly (virus scanner) and counts CPU time in steps of 16 ms.
        val limit = if (System.getProperty("os.name").startsWith("Windows")) 1500 else 1000
        assertTrue(cpu.inWholeMilliseconds < limit, "took $cpu cpu (wall ${load + year})")
    }
}
