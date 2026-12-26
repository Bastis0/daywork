package de.daywork.core.sync.google

import de.daywork.core.DayWorkCore
import de.daywork.core.TempDir
import de.daywork.core.command.WorkCommands
import de.daywork.core.report.PeriodKind
import de.daywork.core.store.FileEventStore
import de.daywork.core.store.LocalDevice
import de.daywork.core.sync.FakeClock
import de.daywork.core.sync.Syncer
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone

/** The multi-device scenarios of MultiDeviceTest, with every device on Google Drive (plan 9.9, task 3). */
class DriveMultiDeviceTest {
    private val drive = FakeDrive()
    private val zone = TimeZone.of("Europe/Berlin")
    private val nodes = mutableListOf<Node>()

    inner class Node(name: String) {
        val dir = TempDir()
        val clock = FakeClock(Instant.parse("2026-11-24T07:00:00Z"))
        val info = LocalDevice.loadOrCreate(dir.path, name, "test")
        val store = FileEventStore(dir.path, info.id, zone)
        val syncer = Syncer(dir.path, info, DriveRemoteFs({ drive.token }, "DayWork", drive.engine), clock, store)
        val core = DayWorkCore(store, zone, clock)
        fun at(utc: String) = apply { clock.now = Instant.parse("2026-11-24T$utc:00Z") }
        init { nodes += this }
    }

    @AfterTest
    fun cleanUp() = nodes.forEach { it.dir.delete() }

    @Test
    fun offlineStartOnTwoDevicesConverges() = runTest {
        val a = Node("Pixel")
        val b = Node("Laptop")
        a.at("07:00").core.execute(WorkCommands.start(a.core.projection, a.clock.now(), null))
        b.at("07:05").core.execute(WorkCommands.start(b.core.projection, b.clock.now(), null))
        a.at("11:00").core.execute(WorkCommands.stop(a.core.projection, a.clock.now()))
        b.at("11:00").core.execute(WorkCommands.stop(b.core.projection, b.clock.now()))
        a.core.sync(a.syncer)
        b.core.sync(b.syncer)
        a.core.sync(a.syncer)
        assertEquals(a.core.today(), b.core.today())
        assertEquals(240, a.core.today().workMinutes)
        assertEquals(1, a.core.projection.conflicts.size)
        assertEquals(1, b.core.syncStatus(b.syncer).conflicts)
    }

    @Test
    fun newDeviceRestoresEverything() = runTest {
        val a = Node("Pixel")
        a.core.execute(WorkCommands.start(a.core.projection, a.clock.now(), null))
        a.at("11:00").core.execute(WorkCommands.stop(a.core.projection, a.clock.now()))
        a.core.sync(a.syncer)
        val c = Node("Tablet").at("11:00")
        c.core.sync(c.syncer)
        assertEquals(a.core.period(PeriodKind.WEEK), c.core.period(PeriodKind.WEEK))
    }

    @Test
    fun twoDevicesCreatingTheFolderAtOnceLoseNothing() = runTest {
        // Both devices find no "DayWork" and each creates one: Drive allows two folders of one name.
        val first = drive.add("DayWork", folder = true)
        drive.add("DayWork", folder = true)
        val a = Node("Pixel")
        val b = Node("Laptop")
        a.core.execute(WorkCommands.start(a.core.projection, a.clock.now(), null))
        a.at("09:00").core.execute(WorkCommands.stop(a.core.projection, a.clock.now()))
        b.at("10:00").core.execute(WorkCommands.start(b.core.projection, b.clock.now(), null))
        b.at("11:00").core.execute(WorkCommands.stop(b.core.projection, b.clock.now()))
        repeat(2) { a.core.sync(a.syncer); b.core.sync(b.syncer) }
        assertEquals(180, a.core.today().workMinutes)
        assertEquals(a.core.today(), b.core.today())
        assertTrue(drive.child(first.id, "devices").isNotEmpty(), "everything went into the oldest folder")
        assertEquals(0, drive.files.values.count { it.trashed })
    }
}
