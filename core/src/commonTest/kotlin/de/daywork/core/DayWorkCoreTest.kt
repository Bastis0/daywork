package de.daywork.core

import de.daywork.core.command.Reminder
import de.daywork.core.command.WorkCommands
import de.daywork.core.model.DeviceId
import de.daywork.core.model.Place
import de.daywork.core.report.PeriodKind
import de.daywork.core.store.FileEventStore
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.writeString

class DayWorkCoreTest {
    private val dir = TempDir()
    private val zone = TimeZone.of("Europe/Berlin")
    private val device = DeviceId("Pixel-8_a3f2")

    private class FakeClock(var now: Instant) : Clock {
        override fun now() = now
    }

    private val clock = FakeClock(Instant.parse("2026-11-24T07:00:00Z"))   // 08:00 Berlin

    private fun core() = DayWorkCore(FileEventStore(dir.path, device, zone), zone, clock)

    @AfterTest
    fun cleanUp() = dir.delete()

    @Test
    fun startStopThroughCoreUpdatesToday() {
        val core = core()
        core.execute(WorkCommands.start(core.projection, clock.now(), Place.OFFICE))
        clock.now = Instant.parse("2026-11-24T09:30:00Z")
        assertEquals(150, core.today().workMinutes)
        assertNull(core.today().lastEnd)
        core.execute(WorkCommands.stop(core.projection, clock.now()))
        clock.now = Instant.parse("2026-11-24T10:00:00Z")
        val today = core.today()
        assertEquals(LocalDate(2026, 11, 24), today.date)
        assertEquals(150, today.workMinutes)
        assertEquals(setOf(Place.OFFICE), today.places)
    }

    @Test
    fun restartRestoresState() {
        val core = core()
        core.execute(WorkCommands.start(core.projection, clock.now(), null))
        clock.now = Instant.parse("2026-11-24T11:00:00Z")
        core.execute(WorkCommands.stop(core.projection, clock.now()))
        assertEquals(core.today(), core().today())
        assertEquals(core.period(PeriodKind.WEEK), core().period(PeriodKind.WEEK))
    }

    @Test
    fun loadProblemsExposed() {
        val file = Path(dir.path, "devices", "Laptop_0b1c", "events", "2026-11-24.jsonl")
        SystemFileSystem.createDirectories(file.parent!!)
        SystemFileSystem.sink(file).buffered().use { it.writeString("{\"type\":\"work.sto\n") }
        val core = core()
        assertEquals(1, core.loadProblems.size)
        assertTrue(core.projection.sections.isEmpty())
    }

    @Test
    fun reloadPicksUpOtherDevices() {
        val core = core()
        val laptop = FileEventStore(dir.path, DeviceId("Laptop_0b1c"), zone)
        WorkCommands.start(core.projection, clock.now(), null).forEach { laptop.append(it, clock.now()) }
        assertTrue(core.projection.sections.isEmpty())
        core.reload()
        assertEquals(1, core.projection.sections.size)
    }

    @Test
    fun remindersUseClock() {
        val core = core()
        core.execute(WorkCommands.start(core.projection, Instant.parse("2026-11-23T15:30:00Z"), null))
        assertTrue(Reminder.RunningSinceYesterday(Instant.parse("2026-11-23T15:30:00Z")) in core.reminders())
    }
}
