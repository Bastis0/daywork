package de.daywork.core.sync

import de.daywork.core.DayWorkCore
import de.daywork.core.TempDir
import de.daywork.core.command.WorkCommands
import de.daywork.core.model.EntityId
import de.daywork.core.report.PeriodKind
import de.daywork.core.store.FileEventStore
import de.daywork.core.store.LocalDevice
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone

class MultiDeviceTest {
    private val remote = FakeRemoteFs()
    private val zone = TimeZone.of("Europe/Berlin")
    private val nodes = mutableListOf<Node>()

    inner class Node(name: String) {
        val dir = TempDir()
        val clock = FakeClock(Instant.parse("2026-11-24T07:00:00Z"))   // 08:00 Berlin
        val info = LocalDevice.loadOrCreate(dir.path, name, "test")
        val store = FileEventStore(dir.path, info.id, zone)
        var syncer = Syncer(dir.path, info, remote, clock, store)
        val core = DayWorkCore(store, zone, clock)

        fun at(utc: String) = apply { clock.now = Instant.parse("2026-11-24T$utc:00Z") }

        init {
            nodes += this
        }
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
    fun stopFromOtherDevice() = runTest {
        val a = Node("Pixel")
        val b = Node("Laptop")
        a.core.execute(WorkCommands.start(a.core.projection, a.clock.now(), null))
        a.core.sync(a.syncer)
        b.core.sync(b.syncer)
        b.at("11:00").core.execute(WorkCommands.stop(b.core.projection, b.clock.now()))
        b.core.sync(b.syncer)
        a.at("11:01").core.sync(a.syncer)
        assertNull(a.core.projection.runningSection)
        assertEquals(240, a.core.today().workMinutes)
    }

    @Test
    fun concurrentCorrectionsSurfaceOnBothDevices() = runTest {
        val a = Node("Pixel")
        val b = Node("Laptop")
        a.core.execute(WorkCommands.start(a.core.projection, a.clock.now(), null))
        a.at("11:00").core.execute(WorkCommands.stop(a.core.projection, a.clock.now()))
        a.core.sync(a.syncer)
        b.at("11:00").core.sync(b.syncer)
        val id = a.core.projection.sections.single().id
        a.at("12:00").core.execute(WorkCommands.correct(a.core.projection, id, end = Instant.parse("2026-11-24T10:00:00Z")))
        b.at("12:05").core.execute(WorkCommands.correct(b.core.projection, id, end = Instant.parse("2026-11-24T10:30:00Z")))
        a.core.sync(a.syncer)
        b.core.sync(b.syncer)
        a.core.sync(a.syncer)
        assertEquals(1, a.core.syncStatus(a.syncer).conflicts)
        assertEquals(1, b.core.syncStatus(b.syncer).conflicts)
        assertEquals(a.core.today(), b.core.today())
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
    fun actSeesTimerStartedElsewhere() = runTest {
        val a = Node("Pixel")
        val b = Node("Laptop")
        a.core.act(a.syncer) { WorkCommands.startTimer(it, EntityId.random(), null, a.clock.now(), null) }
        b.at("07:10").core.act(b.syncer) { WorkCommands.startTimer(it, EntityId.random(), null, b.clock.now(), null) }
        a.at("07:11").core.sync(a.syncer)
        listOf(a, b).forEach { n ->
            assertEquals(2, n.core.projection.timers.size)
            assertEquals(1, n.core.projection.timers.count { it.end == null })
        }
    }

    @Test
    fun actWorksOffline() = runTest {
        val a = Node("Pixel")
        remote.offlineAfter = 0
        val status = a.core.act(a.syncer) { WorkCommands.start(it, a.clock.now(), null) }!!
        assertTrue(status.offline)
        assertTrue(a.core.projection.runningSection != null)
        remote.offlineAfter = null
        a.core.sync(a.syncer)
        assertTrue(remote.files.keys.any { it.startsWith("devices/${a.info.id.value}/events/") })
    }

    @Test
    fun actWithoutSyncerRunsLocally() = runTest {
        val a = Node("Pixel")
        assertNull(a.core.act(null) { WorkCommands.start(it, a.clock.now(), null) })
        assertTrue(a.core.projection.runningSection != null)
    }

    @Test
    fun statusKeepsLastSuccessAfterRestart() = runTest {
        val a = Node("Pixel")
        a.core.sync(a.syncer)
        val restarted = Syncer(a.dir.path, a.info, remote, a.clock, a.store)
        val fresh = DayWorkCore(FileEventStore(a.dir.path, a.info.id, zone), zone, a.clock)
        assertEquals(a.clock.now(), fresh.syncStatus(restarted).lastSuccess)
    }
    @Test
    fun actExecutesEvenIfSyncBreaks() = runTest {
        val a = Node("Pixel")
        val broken = object : RemoteFs by remote {
            override suspend fun list(dir: String): List<RemoteEntry>? = throw IllegalStateException("bad answer")
        }
        a.core.act(Syncer(a.dir.path, a.info, broken, a.clock, a.store)) { WorkCommands.start(it, a.clock.now(), null) }
        assertTrue(a.core.projection.runningSection != null)
    }

    private val importTable = de.daywork.core.importer.togglTable(
        de.daywork.core.importer.togglRow("2026-11-23 08:00:00", "2026-11-23 12:00:00", "04:00:00"),
        de.daywork.core.importer.togglRow("2026-11-20 08:00:00", "2026-11-20 16:00:00", "08:00:00", project = "Krank", tags = ""),
    )

    private fun Node.importAll() = core.execute(
        de.daywork.core.importer.ImportCommands.payloads(
            de.daywork.core.importer.ImportPlanner.plan(listOf(importTable), de.daywork.core.importer.ImportMappings.detect(importTable, "Europe/Berlin"),
                emptyMap(), core.projection, clock.now()),
        ),
        "import-2026-11-24-080000.jsonl",
    )

    @Test
    fun importFileIsUploadedAndReadByOtherDevice() = runTest {
        val a = Node("Pixel")
        val b = Node("Laptop")
        a.importAll()
        a.core.sync(a.syncer)
        b.core.sync(b.syncer)
        assertEquals(a.core.projection, b.core.projection)
        assertEquals(1, b.core.projection.sections.size)
        assertTrue(a.core.sync(a.syncer).problems.isEmpty())
    }

    @Test
    fun importOnTwoDevicesConverges() = runTest {
        val a = Node("Pixel")
        val b = Node("Laptop")
        a.importAll()
        b.at("07:05").importAll()
        a.core.sync(a.syncer)
        b.core.sync(b.syncer)
        a.core.sync(a.syncer)
        for (n in listOf(a, b)) {
            assertEquals(1, n.core.projection.sections.size)
            assertEquals(1, n.core.projection.absences.size)
            assertEquals(emptyList(), n.core.projection.conflicts)
            assertEquals(720, n.core.period(PeriodKind.MONTH).istMinutes)
        }
    }
}
