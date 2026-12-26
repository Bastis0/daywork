package de.daywork.core.sync

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class SyncerUploadTest {
    private val remote = FakeRemoteFs()
    private val a = Device(remote, "Pixel 8")

    @AfterTest
    fun cleanUp() = a.dir.delete()

    private fun puts() = remote.calls.filter { it.startsWith("PUT ") }

    @Test
    fun firstSyncUploadsAllOwnFilesAndDeviceJson() = runTest {
        a.append("2026-11-23T08:00:00Z")
        a.append("2026-11-24T08:00:00Z")
        val report = a.syncer.sync()
        assertEquals(3, report.uploaded)
        assertFalse(report.offline)
        assertEquals(a.clock.now, report.finishedAt)
        assertEquals(a.localText("${a.eventsDir}/2026-11-24.jsonl"), remote.text("${a.eventsDir}/2026-11-24.jsonl"))
        assertTrue(remote.text("devices/${a.info.id.value}/device.json")!!.contains("Pixel 8"))
    }

    @Test
    fun unchangedFilesAreNotUploadedAgain() = runTest {
        a.append("2026-11-24T08:00:00Z")
        a.syncer.sync()
        remote.calls.clear()
        assertEquals(0, a.syncer.sync().uploaded)
        assertTrue(puts().isEmpty())
    }

    @Test
    fun changedFileUploadedWithIfMatch() = runTest {
        a.append("2026-11-24T08:00:00Z")
        a.syncer.sync()
        a.append("2026-11-24T09:00:00Z")
        assertEquals(1, a.syncer.sync().uploaded)
        assertEquals(2, remote.text("${a.eventsDir}/2026-11-24.jsonl")!!.lines().count { it.isNotBlank() })
    }

    @Test
    fun ownFileChangedRemotelyIsMergedNotOverwritten() = runTest {
        a.append("2026-11-24T08:00:00Z")
        a.syncer.sync()
        val path = "${a.eventsDir}/2026-11-24.jsonl"
        val foreign = "{\"foreign\":1}"
        remote.tamper(path, (remote.text(path)!! + foreign + "\n").encodeToByteArray())
        a.append("2026-11-24T09:00:00Z")
        val report = a.syncer.sync()
        assertTrue(SyncProblem.OwnFileChangedRemotely(path) in report.problems)
        val shared = remote.text(path)!!.lines().filter { it.isNotBlank() }
        assertEquals(3, shared.size)
        assertTrue(foreign in shared)
        assertEquals(shared.toSet(), a.localText(path)!!.lines().filter { it.isNotBlank() }.toSet())
    }

    @Test
    fun truncatedOwnFileOnShareIsRepaired() = runTest {
        a.append("2026-11-24T08:00:00Z")
        a.append("2026-11-24T09:00:00Z")
        a.syncer.sync()
        val path = "${a.eventsDir}/2026-11-24.jsonl"
        val full = remote.text(path)!!
        remote.tamper(path, full.lines().first().plus("\n").encodeToByteArray())
        a.syncer.sync()
        assertEquals(full, remote.text(path))
        assertEquals(full, a.localText(path))
    }

    @Test
    fun offlineStopsRunAndKeepsProgress() = runTest {
        a.append("2026-11-22T08:00:00Z")
        a.append("2026-11-23T08:00:00Z")
        a.append("2026-11-24T08:00:00Z")
        remote.offlineAfter = 4   // list + mkdirs + 2 PUT, then offline
        val first = a.syncer.sync()
        assertTrue(first.offline)
        assertEquals(null, first.finishedAt)
        remote.offlineAfter = null
        remote.calls.clear()
        val second = a.syncer.sync()
        assertEquals(2, second.uploaded)   // the third day file and device.json
    }

    @Test
    fun neverWritesIntoOtherDeviceFolders() = runTest {
        a.append("2026-11-24T08:00:00Z")
        a.syncer.sync()
        val own = "devices/${a.info.id.value}"
        remote.calls.filter { it.startsWith("PUT ") || it.startsWith("MKDIRS ") }.map { it.substringAfter(' ') }.forEach {
            assertTrue(it.startsWith(own), it)
        }
    }

    @Test
    fun noMkdirsWhenFolderExists() = runTest {
        a.append("2026-11-24T08:00:00Z")
        a.syncer.sync()
        a.append("2026-11-24T09:00:00Z")
        remote.calls.clear()
        a.syncer.sync()
        assertTrue(remote.calls.none { it.startsWith("MKDIRS") }, remote.calls.toString())
    }
    @Test
    fun appendDuringMergeIsNeverLost() = runTest {
        a.append("2026-11-24T08:00:00Z")
        a.syncer.sync()
        val path = "${a.eventsDir}/2026-11-24.jsonl"
        remote.tamper(path, (remote.text(path)!! + "{\"foreign\":1}\n").encodeToByteArray())
        var appended: de.daywork.core.event.Event? = null
        val racing = object : RemoteFs by remote {
            override suspend fun get(path: String): Pair<ByteArray, String?>? {
                if (appended == null) appended = a.append("2026-11-24T09:00:00Z")   // user taps while the GET runs
                return remote.get(path)
            }
        }
        Syncer(a.dir.path, a.info, racing, a.clock, a.store).sync()
        assertTrue(a.localText(path)!!.contains(appended!!.id.value), "appended event lost locally")
        a.syncer.sync()
        assertTrue(remote.text(path)!!.contains(appended!!.id.value), "appended event not on share")
    }

    @Test
    fun lostPutResponseIsNoConflict() = runTest {
        a.append("2026-11-24T08:00:00Z")
        val lossy = object : RemoteFs by remote {
            override suspend fun put(path: String, bytes: ByteArray, ifMatch: String?): PutResult {
                remote.put(path, bytes, ifMatch)
                throw RemoteException("timeout", offline = true)
            }
        }
        Syncer(a.dir.path, a.info, lossy, a.clock, a.store).sync()
        val report = a.syncer.sync()
        assertTrue(report.problems.none { it is SyncProblem.OwnFileChangedRemotely }, report.problems.toString())
    }

    @Test
    fun putWithoutEtagIsNoConflict() = runTest {
        val noEtag = object : RemoteFs by remote {
            override suspend fun put(path: String, bytes: ByteArray, ifMatch: String?): PutResult {
                val r = remote.put(path, bytes, ifMatch)
                return if (r is PutResult.Ok) PutResult.Ok(null) else r
            }
        }
        val s = Syncer(a.dir.path, a.info, noEtag, a.clock, a.store)
        a.append("2026-11-24T08:00:00Z")
        s.sync()
        a.append("2026-11-24T09:00:00Z")
        val report = s.sync()
        assertTrue(report.problems.none { it is SyncProblem.OwnFileChangedRemotely }, report.problems.toString())
        assertEquals(a.localText("${a.eventsDir}/2026-11-24.jsonl"), remote.text("${a.eventsDir}/2026-11-24.jsonl"))
    }

    @Test
    fun truncatedOwnFileOnShareIsNotPulledIntoOwnFile() = runTest {
        a.append("2026-11-24T08:00:00Z")
        a.append("2026-11-24T09:00:00Z")
        a.syncer.sync()
        val path = "${a.eventsDir}/2026-11-24.jsonl"
        val full = remote.text(path)!!
        remote.tamper(path, full.substring(0, full.length - 20).encodeToByteArray())
        a.syncer.sync()
        assertTrue(a.store.load().problems.isEmpty())
        assertEquals(full, remote.text(path))
    }

    @Test
    fun unexpectedErrorIsReportedNotThrown() = runTest {
        val broken = object : RemoteFs by remote {
            override suspend fun list(dir: String): List<RemoteEntry>? = throw IllegalStateException("bad answer")
        }
        val report = Syncer(a.dir.path, a.info, broken, a.clock, a.store).sync()
        assertTrue(report.problems.any { it is SyncProblem.Failed })
        assertEquals(null, report.finishedAt)
    }
}
