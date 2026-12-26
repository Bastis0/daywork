package de.daywork.core.sync

import de.daywork.core.store.AtomicFile
import de.daywork.core.store.Lines
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.io.files.Path

/** Moving to another target takes the data of all devices along. */
class MoveTargetTest {
    private val old = FakeRemoteFs()
    private val new = FakeRemoteFs(dirEtags = false)
    private val devices = mutableListOf<Device>()

    private fun device(name: String) = Device(old, name).also { devices += it }

    @AfterTest
    fun cleanUp() = devices.forEach { it.dir.delete() }

    private fun Device.states() = SyncStateStore(dir.path)

    private fun Device.moved(to: FakeRemoteFs = new) = Syncer(dir.path, info, to, clock, store)

    private fun Device.lines(d: Device) = localText(d.file())?.let { Lines.of(it.encodeToByteArray()) }.orEmpty()
    private fun Device.file() = "$eventsDir/2026-11-24.jsonl"
    private fun FakeRemoteFs.lines(d: Device) = text(d.file())?.let { Lines.of(it.encodeToByteArray()) }.orEmpty()

    /** A (will move) and B (no longer used), both on the old target. */
    private suspend fun setUp(): Pair<Device, Device> {
        val a = device("A")
        val b = device("B")
        b.append("2026-11-24T08:00:00Z"); b.append("2026-11-24T09:00:00Z")
        a.append("2026-11-24T10:00:00Z")
        b.syncer.sync(); a.syncer.sync()
        assertEquals(2, a.lines(b).size)
        return a to b
    }

    /** Two devices move at the same moment: a refused union is tried again in the next run, not forgotten. */
    @Test
    fun refusedUnionIsCarriedInTheNextRun() = runTest {
        val (a, b) = setUp()
        new.mkdirs(b.eventsDir)
        new.put(b.file(), (a.lines(b).first() + "\n").encodeToByteArray(), null)
        var refuse = true
        val racing = object : RemoteFs by new {
            override suspend fun put(path: String, bytes: ByteArray, ifMatch: String?): PutResult =
                if (refuse && path == b.file() && ifMatch != null) PutResult.PreconditionFailed else new.put(path, bytes, ifMatch)
        }
        val syncer = Syncer(a.dir.path, a.info, racing, a.clock, a.store)
        a.states().startMove("new")
        assertTrue(syncer.sync().problems.any { it is SyncProblem.Failed })
        assertTrue(a.states().load().carryOver)
        refuse = false
        syncer.sync()
        assertEquals(2, new.lines(b).size)
        assertFalse(a.states().load().carryOver)
    }

    @Test
    fun moveCarriesRetiredDevice() = runTest {
        val (a, b) = setUp()
        val before = old.files.mapValues { it.value.first.decodeToString() }
        a.states().startMove("new")
        val r = a.moved().sync()
        assertEquals(emptyList(), r.problems)
        assertEquals(2, new.lines(b).size)
        assertEquals(1, new.lines(a).size)
        assertTrue("devices/${b.info.id.value}/device.json" in new.files)
        assertFalse(a.states().load().carryOver)
        assertEquals("new", a.states().load().target)
        // Nothing changed at the old target; a third device gets everything from the new one.
        assertEquals(before, old.files.mapValues { it.value.first.decodeToString() })
        val c = device("C")
        c.moved().sync()
        assertEquals(2, c.lines(b).size)
        assertEquals(1, c.lines(a).size)
    }

    @Test
    fun deviceJsonIsUploadedToTheNewTarget() = runTest {
        val (a, _) = setUp()
        a.states().startMove("new")
        a.moved().sync()
        assertTrue("devices/${a.info.id.value}/device.json" in new.files)
    }

    @Test
    fun interruptedMoveContinues() = runTest {
        val (a, b) = setUp()
        a.states().startMove("ref")
        val ref = FakeRemoteFs(dirEtags = false)
        a.moved(ref).sync()
        val calls = ref.calls.size
        assertTrue(calls > 5)
        for (n in 0 until calls) {
            val target = FakeRemoteFs(offlineAfter = n, dirEtags = false)
            a.states().startMove("t$n")
            a.moved(target).sync()
            assertTrue(a.states().load().carryOver, "interrupted at call $n")
            target.offlineAfter = null
            a.moved(target).sync()
            assertFalse(a.states().load().carryOver, "call $n")
            assertEquals(ref.files.mapValues { it.value.first.decodeToString() }, target.files.mapValues { it.value.first.decodeToString() }, "call $n")
            assertEquals(2, a.lines(b).size)
        }
    }

    /** Another device moved before and carried an older copy: its lines stay, missing ones are added. */
    @Test
    fun existingFilesAreCompletedNeverOverwritten() = runTest {
        val (a, b) = setUp()
        val full = a.lines(b)
        val foreign = """{"id":"x","only":"there"}"""
        new.mkdirs(b.eventsDir)
        new.tamper(b.file(), (full[0] + "\n" + foreign + "\n").encodeToByteArray())
        new.tamper("devices/${b.info.id.value}/device.json", "{\"id\":\"there\"}".encodeToByteArray())
        a.states().startMove("new")
        val r = a.moved().sync()
        assertEquals(setOf(full[0], foreign, full[1]), new.lines(b).toSet())
        assertEquals(3, new.lines(b).size)
        assertEquals("{\"id\":\"there\"}", new.text("devices/${b.info.id.value}/device.json"))
        assertEquals(setOf(full[0], foreign, full[1]), a.lines(b).toSet())
        assertTrue(r.problems.none { it is SyncProblem.RemoteLostLines }, r.problems.toString())
    }

    /** B was carried by A and moves itself later, with more lines. */
    @Test
    fun movedDeviceLaterMergesItsOwnLines() = runTest {
        val (a, b) = setUp()
        a.states().startMove("new")
        a.moved().sync()
        b.append("2026-11-24T11:00:00Z")
        b.states().startMove("new")
        val r = b.moved().sync()
        assertEquals(emptyList(), r.problems)
        assertEquals(3, new.lines(b).size)
        assertEquals(3, new.lines(b).toSet().size)
        assertEquals(1, b.lines(a).size)
        val again = a.moved().sync()
        assertEquals(emptyList(), again.problems)
        assertEquals(3, a.lines(b).size)
        // Quiet from now on.
        val uploads = new.calls.count { it.startsWith("PUT") }
        a.moved().sync(); b.moved().sync()
        assertEquals(uploads, new.calls.count { it.startsWith("PUT") })
    }

    /** Files of 1.0.x know neither field. */
    @Test
    fun oldStateFileLoads() = runTest {
        val a = device("A")
        AtomicFile.write(Path(a.dir.path, "sync-state.json"), """{"files":{"x":{"etag":"e","hash":"h"}},"lastSuccess":"2026-11-24T08:00:00Z"}""".encodeToByteArray())
        val s = a.states().load()
        assertEquals(FileState("e", "h"), s.files["x"])
        assertFalse(s.carryOver)
        assertEquals(null, s.target)
    }
}
