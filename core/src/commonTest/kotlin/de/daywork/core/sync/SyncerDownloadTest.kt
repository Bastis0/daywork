package de.daywork.core.sync

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class SyncerDownloadTest {
    private val remote = FakeRemoteFs()
    private val a = Device(remote, "Pixel 8")
    private val b = Device(remote, "Laptop")

    @AfterTest
    fun cleanUp() {
        a.dir.delete()
        b.dir.delete()
    }

    private fun gets() = remote.calls.count { it.startsWith("GET ") && it.endsWith(".jsonl") }

    @Test
    fun downloadsOtherDevicesFiles() = runTest {
        a.append("2026-11-24T08:00:00Z")
        a.syncer.sync()
        val report = b.syncer.sync()
        assertEquals(1, report.downloaded)
        assertEquals(a.localText("${a.eventsDir}/2026-11-24.jsonl"), b.localText("${a.eventsDir}/2026-11-24.jsonl"))
        assertTrue(b.localText("devices/${a.info.id.value}/device.json")!!.contains("Pixel 8"))
        assertEquals(1, b.store.load().events.size)
    }

    @Test
    fun unchangedEtagNotDownloaded() = runTest {
        a.append("2026-11-24T08:00:00Z")
        a.syncer.sync()
        b.syncer.sync()
        remote.calls.clear()
        assertEquals(0, b.syncer.sync().downloaded)
        assertEquals(0, gets())
    }

    @Test
    fun resumesAfterInterruptedRun() = runTest {
        repeat(10) { a.append("2026-11-${10 + it}T08:00:00Z") }
        a.syncer.sync()
        b.syncer.sync()   // nothing of its own yet; establishes b's folder state
        remote.calls.clear()
        var interrupted = 0
        // go offline after the 3rd download of a day file
        val counting = object : RemoteFs by remote {
            override suspend fun get(path: String): Pair<ByteArray, String?>? {
                if (path.endsWith(".jsonl") && ++interrupted > 3) throw RemoteException("offline", offline = true)
                return remote.get(path)
            }
        }
        val c = Device(remote, "Tablet")
        val cSyncer = Syncer(c.dir.path, c.info, counting, c.clock, c.store)
        assertTrue(cSyncer.sync().offline)
        assertEquals(3, c.store.load().events.size)
        remote.calls.clear()
        val second = c.syncer.sync()
        assertEquals(7, second.downloaded)
        assertEquals(7, gets())
        assertEquals(10, c.store.load().events.size)
        c.dir.delete()
    }

    @Test
    fun remoteLostLinesKeepsLocalLines() = runTest {
        a.append("2026-11-24T08:00:00Z")
        a.append("2026-11-24T09:00:00Z")
        a.syncer.sync()
        b.syncer.sync()
        val path = "${a.eventsDir}/2026-11-24.jsonl"
        val lines = remote.text(path)!!.lines().filter { it.isNotBlank() }
        remote.tamper(path, (lines[1] + "\n").encodeToByteArray())
        val report = b.syncer.sync()
        assertTrue(SyncProblem.RemoteLostLines(path, 1) in report.problems)
        assertEquals(lines.toSet(), b.localText(path)!!.lines().filter { it.isNotBlank() }.toSet())
        assertEquals(2, b.store.load().events.size)
    }

    @Test
    fun truncatedRemoteLineReported() = runTest {
        a.append("2026-11-24T08:00:00Z")
        a.append("2026-11-24T09:00:00Z")
        a.syncer.sync()
        val path = "${a.eventsDir}/2026-11-24.jsonl"
        val text = remote.text(path)!!
        remote.tamper(path, text.substring(0, text.length - 20).encodeToByteArray())
        val report = b.syncer.sync()
        assertTrue(SyncProblem.DamagedRemoteLines(path, 1) in report.problems, report.problems.toString())
        val loaded = b.store.load()
        assertEquals(1, loaded.events.size)
        assertTrue(loaded.problems.isEmpty())
    }

    @Test
    fun ownFolderOnShareIsNeverDownloadedOver() = runTest {
        b.append("2026-11-24T08:00:00Z")
        b.syncer.sync()
        val path = "${b.eventsDir}/2026-11-24.jsonl"
        val before = b.localText(path)
        a.syncer.sync()
        remote.calls.clear()
        a.syncer.sync()
        assertTrue(remote.calls.none { it == "GET devices/${a.info.id.value}/events/2026-11-24.jsonl" })
        assertEquals(before, b.localText(path))
    }

    @Test
    fun unsafeRemoteNamesAreIgnored() = runTest {
        val evil = object : RemoteFs by remote {
            override suspend fun list(dir: String): List<RemoteEntry>? = when (dir) {
                "devices" -> listOf(RemoteEntry("..", true, "x"), RemoteEntry("ok_0001", true, "y"))
                "devices/ok_0001" -> listOf(RemoteEntry("events", true, null))
                "devices/ok_0001/events" -> listOf(
                    RemoteEntry("../../../escape.jsonl", false, "1"),
                    RemoteEntry("a\\b.jsonl", false, "2"),
                    RemoteEntry("2026-11-24.jsonl", false, "3"),
                )
                else -> remote.list(dir)
            }
            override suspend fun get(path: String): Pair<ByteArray, String?>? = "{}\n".encodeToByteArray() to "e"
        }
        val syncer = Syncer(b.dir.path, b.info, evil, b.clock, b.store)
        syncer.sync()
        assertTrue(b.localText("devices/ok_0001/events/2026-11-24.jsonl") != null)
        assertEquals(null, b.localText("escape.jsonl"))
        assertEquals(null, b.localText("../escape.jsonl"))
    }
    @Test
    fun deviceWithLeadingDashIsSynced() = runTest {
        val odd = Device(remote, "x")
        val legacy = "devices/-ber-PC_8ce4/events/2026-11-24.jsonl"
        odd.append("2026-11-24T08:00:00Z")
        remote.mkdirs("devices/-ber-PC_8ce4/events")
        remote.put(legacy, odd.localText("${odd.eventsDir}/2026-11-24.jsonl")!!.encodeToByteArray(), null)
        assertEquals(1, b.syncer.sync().downloaded)
        odd.dir.delete()
    }
}
