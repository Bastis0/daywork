package de.daywork.core.sync.crypto

import de.daywork.core.store.AtomicFile
import de.daywork.core.store.Lines
import de.daywork.core.sync.Device
import de.daywork.core.sync.FakeRemoteFs
import de.daywork.core.sync.Guarded
import de.daywork.core.sync.RemoteFs
import de.daywork.core.sync.StopReason
import de.daywork.core.sync.SyncGuard
import de.daywork.core.sync.SyncProblem
import de.daywork.core.sync.SyncStateStore
import de.daywork.core.sync.Syncer
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

class EncryptedSyncTest {
    private val remote = FakeRemoteFs()
    private val devices = mutableListOf<Device>()
    private val key1 = ByteArray(32) { 1 }
    private val key2 = ByteArray(32) { 2 }

    /** Answers like the protection layer would; a fresh [ProtectedRemoteFs] every run. */
    private class TestGuard : SyncGuard {
        var keys: Map<String, ByteArray> = emptyMap()
        var write: Pair<String, ByteArray>? = null
        var stop: StopReason? = null
        val finished = mutableListOf<String?>()

        override suspend fun prepare(base: RemoteFs): Guarded =
            stop?.let { Guarded.Stop(it) } ?: Guarded.Go(ProtectedRemoteFs(base, keys, write), write?.first)

        override fun rewriteFinished(generation: String?) {
            finished += generation
        }

        fun on(generation: String, key: ByteArray, vararg old: Pair<String, ByteArray>) {
            keys = mapOf(generation to key) + old
            write = generation to key
        }

        fun off(vararg old: Pair<String, ByteArray>) {
            keys = mapOf(*old)
            write = null
        }
    }

    private fun device(name: String, guard: SyncGuard? = null) = Device(remote, name, guard = guard).also { devices += it }

    @AfterTest
    fun cleanUp() = devices.forEach { it.dir.delete() }

    private fun shareFiles() = remote.files.filterKeys { it.startsWith("devices/") }

    private fun assertAllEncrypted(generation: String) = shareFiles().forEach { (path, v) ->
        assertTrue(SyncCipher.isEncrypted(v.first), "$path is not encrypted")
        assertEquals(generation, SyncCipher.generationOf(v.first), path)
    }

    private fun decrypted(path: String, key: ByteArray, generation: String) =
        SyncCipher.decrypt(key, generation, path, remote.files.getValue(path).first)!!.decodeToString()

    private fun ownFiles(d: Device) = SystemFileSystem.list(Path(d.dir.path, d.eventsDir)).sortedBy { it.name }
        .associate { it.name to AtomicFile.readOrNull(it)!! }

    private fun state(d: Device) = SyncStateStore(d.dir.path).load()

    @Test
    fun switchingOnRewritesAllFoldersItHolds() = runTest {
        val guard = TestGuard()
        val a = device("A", guard)
        val c = device("C")
        a.append("2026-11-24T08:00:00Z")
        c.append("2026-11-24T09:00:00Z")
        a.syncer.sync()
        c.syncer.sync()
        a.syncer.sync()
        val before = a.store.load().events
        val cFile = "${c.eventsDir}/2026-11-24.jsonl"
        val cLines = c.localText(cFile)!!

        guard.on("g1", key1)
        val report = a.syncer.sync()

        // Also no PlainDevice: this run encrypted C's files itself.
        assertTrue(report.problems.isEmpty(), report.problems.toString())
        assertAllEncrypted("g1")
        assertTrue(shareFiles().keys.containsAll(listOf(cFile, "devices/${c.info.id.value}/device.json", "devices/${a.info.id.value}/device.json")))
        assertEquals(cLines, decrypted(cFile, key1, "g1"))
        assertEquals(before, a.store.load().events)
        assertNull(state(a).rewriteFor)
        assertEquals(listOf<String?>("g1"), guard.finished)
        assertTrue(report.finishedAt != null)
    }

    @Test
    fun stoppedRunTouchesNothing() = runTest {
        val guard = TestGuard().apply { stop = StopReason.PASSWORD_NEEDED }
        val a = device("A", guard)
        a.append("2026-11-24T08:00:00Z")
        val report = a.syncer.sync()
        assertTrue(remote.calls.none { "devices" in it }, remote.calls.toString())
        assertEquals(listOf<SyncProblem>(SyncProblem.Protection(StopReason.PASSWORD_NEEDED)), report.problems)
        assertNull(report.finishedAt)
        assertNull(a.syncer.lastSuccess())
        assertTrue(a.syncer.upload().problems.single() is SyncProblem.Protection)
        assertTrue(remote.calls.none { "devices" in it })
    }

    @Test
    fun oldSyncerAgainstEncryptedShareKeepsLocalData() = runTest {
        val guardA = TestGuard().apply { on("g1", key1) }
        val a = device("A", guardA)
        a.append("2026-11-23T08:00:00Z")   // stays unchanged after B's plain run
        a.append("2026-11-24T08:00:00Z")
        a.syncer.sync()
        assertAllEncrypted("g1")

        val b = device("B")
        b.append("2026-11-24T10:00:00Z")
        val bOwnBefore = ownFiles(b)
        val report = b.syncer.sync()   // plain Syncer, as in 1.4.x
        assertTrue(report.problems.all { it is SyncProblem.DamagedRemoteLines }, report.problems.toString())
        assertTrue(report.problems.isNotEmpty())
        assertEquals(bOwnBefore.keys, ownFiles(b).keys)
        bOwnBefore.forEach { (name, bytes) -> assertContentEquals(bytes, ownFiles(b).getValue(name)) }

        a.append("2026-11-24T12:00:00Z")
        a.syncer.sync()

        val guardB = TestGuard().apply { on("g1", key1) }
        val guarded = Syncer(b.dir.path, b.info, remote, b.clock, b.store, guardB)
        val r2 = guarded.sync()
        assertTrue(r2.problems.none { it is SyncProblem.Unreadable || it is SyncProblem.NotRewritten || it is SyncProblem.Failed }, r2.problems.toString())
        for (name in listOf("2026-11-23.jsonl", "2026-11-24.jsonl")) {
            assertEquals(a.localText("${a.eventsDir}/$name"), b.localText("${a.eventsDir}/$name"), name)
        }
        assertEquals(a.store.load().events.filter { it.device == a.info.id }.toSet(), b.store.load().events.filter { it.device == a.info.id }.toSet())
        assertEquals(3, b.store.load().events.count { it.device == a.info.id })
        // B's device.json mirror of A is repaired (the plain run stored ciphertext there).
        assertEquals(2, remote.files.keys.count { it.endsWith("device.json") })
        assertTrue(Lines.isComplete(b.localText("devices/${a.info.id.value}/device.json")!!))
        assertAllEncrypted("g1")
    }

    @Test
    fun interruptedRewriteResumes() = runTest {
        val guard = TestGuard()
        val a = device("A", guard)
        val c = device("C")
        for (day in 20..24) a.append("2026-11-${day}T08:00:00Z")
        for (day in 20..24) c.append("2026-11-${day}T09:00:00Z")
        c.syncer.sync()
        a.syncer.sync()
        val linesBefore = shareFiles().mapValues { Lines.of(it.value.first).toSet() }

        guard.on("g1", key1)
        remote.offlineAfter = remote.calls.size + 12
        val first = a.syncer.sync()
        assertTrue(first.offline)
        val mid = state(a)
        assertTrue(mid.rewriteFor == "g1" && mid.rewritten.isNotEmpty(), mid.toString())
        assertTrue(guard.finished.isEmpty())

        remote.offlineAfter = null
        val second = a.syncer.sync()
        assertTrue(second.problems.none { it is SyncProblem.NotRewritten }, second.problems.toString())
        assertNull(state(a).rewriteFor)
        assertAllEncrypted("g1")
        for ((path, lines) in linesBefore) {
            if (!path.endsWith(".jsonl")) continue
            assertTrue(Lines.of(decrypted(path, key1, "g1").encodeToByteArray()).toSet().containsAll(lines), path)
        }
        assertEquals(listOf<String?>("g1"), guard.finished)
    }

    @Test
    fun unreadableFileIsNotRecordedNorOverwritten() = runTest {
        val guard = TestGuard()
        val a = device("A", guard)
        val c = device("C")
        c.append("2026-11-24T09:00:00Z")
        c.syncer.sync()
        a.syncer.sync()
        val cFile = "${c.eventsDir}/2026-11-24.jsonl"

        // Someone writes C's file under a generation A does not know.
        val foreign = SyncCipher.encrypt(key2, "g9", cFile, "{\"x\":1}\n".encodeToByteArray())
        remote.tamper(cFile, foreign)
        guard.on("g1", key1)
        val report = a.syncer.sync()

        assertTrue(SyncProblem.Unreadable(cFile) in report.problems, report.problems.toString())
        assertTrue(SyncProblem.NotRewritten(cFile) in report.problems, report.problems.toString())
        assertFalse(cFile in state(a).files)
        assertContentEquals(foreign, remote.files.getValue(cFile).first)
        assertEquals("g1", state(a).rewriteFor)
        assertTrue(guard.finished.isEmpty())
        // The folder is fetched again next run (its ETag is not taken as "complete").
        assertFalse("devices/${c.info.id.value}" in state(a).dirs)
    }

    @Test
    fun unreadableFileArrivesOnceTheKeyIsKnown() = runTest {
        val guardA = TestGuard().apply { on("g1", key1) }
        val a = device("A", guardA)
        a.append("2026-11-24T08:00:00Z")
        a.syncer.sync()

        // B knows only an unrelated key at first: A's files are unreadable for it.
        val guardB = TestGuard().apply { keys = mapOf("g0" to key2); write = "g1" to key2 }
        val b = device("B", guardB)
        val r1 = b.syncer.sync()
        assertTrue(r1.problems.any { it is SyncProblem.Unreadable }, r1.problems.toString())
        assertNull(b.localText("${a.eventsDir}/2026-11-24.jsonl"))

        guardB.on("g1", key1)
        val r2 = b.syncer.sync()
        assertTrue(r2.problems.none { it is SyncProblem.Unreadable }, r2.problems.toString())
        assertEquals(a.localText("${a.eventsDir}/2026-11-24.jsonl"), b.localText("${a.eventsDir}/2026-11-24.jsonl"))
    }

    @Test
    fun plainDeviceIsReported() = runTest {
        val guard = TestGuard()
        val a = device("A", guard)
        val c = device("C")
        c.append("2026-11-24T09:00:00Z")
        c.syncer.sync()
        a.syncer.sync()
        guard.on("g1", key1)
        a.syncer.sync()

        c.append("2026-11-24T10:00:00Z")
        c.syncer.sync()   // old version: writes plaintext again
        val plain = listOf<SyncProblem>(SyncProblem.PlainDevice(c.info.id.value))
        assertEquals(plain, a.syncer.sync().problems.filterIsInstance<SyncProblem.PlainDevice>())
        assertEquals(c.localText("${c.eventsDir}/2026-11-24.jsonl"), a.localText("${c.eventsDir}/2026-11-24.jsonl"))
        // Unchanged since: still reported on every run.
        assertEquals(plain, a.syncer.sync().problems.filterIsInstance<SyncProblem.PlainDevice>())
        assertEquals(plain, a.syncer.sync().problems.filterIsInstance<SyncProblem.PlainDevice>())
        // C updates and writes encrypted: the warning goes away.
        val cFile = "${c.eventsDir}/2026-11-24.jsonl"
        remote.tamper(cFile, SyncCipher.encrypt(key1, "g1", cFile, c.localText(cFile)!!.encodeToByteArray()))
        assertTrue(a.syncer.sync().problems.none { it is SyncProblem.PlainDevice })
    }

    @Test
    fun switchingOffRewritesPlain() = runTest {
        val guard = TestGuard().apply { on("g1", key1) }
        val a = device("A", guard)
        val c = device("C")
        c.append("2026-11-24T09:00:00Z")
        c.syncer.sync()
        a.append("2026-11-24T08:00:00Z")
        a.syncer.sync()
        assertAllEncrypted("g1")

        guard.off("g1" to key1)
        val report = a.syncer.sync()
        assertTrue(report.problems.isEmpty(), report.problems.toString())
        shareFiles().forEach { (path, v) -> assertFalse(SyncCipher.isEncrypted(v.first), path) }
        assertEquals(a.localText("${a.eventsDir}/2026-11-24.jsonl"), remote.text("${a.eventsDir}/2026-11-24.jsonl"))
        assertEquals(c.localText("${c.eventsDir}/2026-11-24.jsonl"), remote.text("${c.eventsDir}/2026-11-24.jsonl"))
        assertNull(state(a).rewriteFor)
        assertEquals(listOf<String?>("g1", null), guard.finished)
    }

    @Test
    fun uploadDuringRewriteGoesThroughTheMerge() = runTest {
        val guard = TestGuard()
        val a = device("A", guard)
        a.append("2026-11-24T08:00:00Z")
        a.syncer.sync()
        val aFile = "${a.eventsDir}/2026-11-24.jsonl"
        // Another installation with the same id added a line; the recorded etag still matches (e.g. a Drive copy).
        val extra = "{\"other\":1}"
        val etag = remote.files.getValue(aFile).second
        remote.files[aFile] = (remote.text(aFile)!! + "$extra\n").encodeToByteArray() to etag

        guard.on("g1", key1)
        a.append("2026-11-24T09:00:00Z")
        a.syncer.upload()
        a.syncer.sync()
        val onShare = Lines.of(decrypted(aFile, key1, "g1").encodeToByteArray())
        assertTrue(extra in onShare, onShare.toString())
        assertEquals(3, onShare.size)
        assertTrue(extra in a.localText(aFile)!!)
        assertAllEncrypted("g1")
    }

    @Test
    fun foreignDeviceJsonIsTakenFromTheShare() = runTest {
        val guard = TestGuard()
        val a = device("A", guard)
        val c = device("C")
        c.syncer.sync()
        a.syncer.sync()
        val cInfo = "devices/${c.info.id.value}/device.json"
        // A's local mirror is broken (as a 1.4.x would leave it after reading ciphertext).
        val original = remote.text(cInfo)
        AtomicFile.write(Path(a.dir.path, cInfo), "DWENC1garbage".encodeToByteArray())

        guard.on("g1", key1)
        a.syncer.sync()
        assertEquals(original, decrypted(cInfo, key1, "g1"))
        assertTrue(Lines.isComplete(a.localText(cInfo)!!))
    }

    @Test
    fun plainOwnCopyIsEncryptedAgain() = runTest {
        val guard = TestGuard().apply { on("g1", key1) }
        val a = device("A", guard)
        a.append("2026-11-24T08:00:00Z")
        a.syncer.sync()
        val aFile = "${a.eventsDir}/2026-11-24.jsonl"
        // A 1.4.x installation (or anyone) puts the same content back in plaintext.
        remote.tamper(aFile, a.localText(aFile)!!.encodeToByteArray())
        a.syncer.sync()
        assertTrue(SyncCipher.isEncrypted(remote.files.getValue(aFile).first))
        assertEquals(a.localText(aFile), decrypted(aFile, key1, "g1"))
        assertAllEncrypted("g1")
    }

    @Test
    fun rewriteKeepsDamagedLinesOfOtherDevices() = runTest {
        val guard = TestGuard()
        val a = device("A", guard)
        val c = device("C")
        c.append("2026-11-24T09:00:00Z")
        c.syncer.sync()
        a.syncer.sync()
        val cFile = "${c.eventsDir}/2026-11-24.jsonl"
        remote.tamper(cFile, (remote.text(cFile)!! + "{\"half\n").encodeToByteArray())

        guard.on("g1", key1)
        a.syncer.sync()
        val onShare = Lines.of(decrypted(cFile, key1, "g1").encodeToByteArray())
        assertTrue("{\"half" in onShare, onShare.toString())
        assertTrue(Lines.of(c.localText(cFile)!!.encodeToByteArray()).all { it in onShare })
        assertFalse("{\"half" in a.localText(cFile)!!)   // never taken over locally
    }

    /** Lets the owner write between the rewrite's read and its put, [times] times. */
    private class RacingRemote(val inner: FakeRemoteFs, val path: String, var times: Int, val write: () -> ByteArray) : RemoteFs by inner {
        override suspend fun put(path: String, bytes: ByteArray, ifMatch: String?): de.daywork.core.sync.PutResult {
            if (path == this.path && ifMatch != null && times > 0) {
                times--
                inner.tamper(path, write())
            }
            return inner.put(path, bytes, ifMatch)
        }
    }

    @Test
    fun rewriteRetriesAfterTheOwnerWrote() = runTest {
        val c = device("C")
        c.append("2026-11-24T09:00:00Z")
        c.syncer.sync()
        val cFile = "${c.eventsDir}/2026-11-24.jsonl"
        val ownerLine = "{\"owner\":1}"
        val racing = RacingRemote(remote, cFile, times = 1) {
            SyncCipher.encrypt(key1, "g1", cFile, (c.localText(cFile)!! + "$ownerLine\n").encodeToByteArray())
        }
        val guard = object : SyncGuard {
            override suspend fun prepare(base: RemoteFs) = Guarded.Go(ProtectedRemoteFs(racing, mapOf("g1" to key1), "g1" to key1), "g1")
        }
        val a = device("A", guard)
        a.append("2026-11-24T08:00:00Z")
        val report = a.syncer.sync()
        assertTrue(report.problems.none { it is SyncProblem.NotRewritten }, report.problems.toString())
        val onShare = Lines.of(decrypted(cFile, key1, "g1").encodeToByteArray())
        assertTrue(ownerLine in onShare)
        assertTrue(Lines.of(c.localText(cFile)!!.encodeToByteArray()).all { it in onShare })
        assertTrue(ownerLine in a.localText(cFile)!!)

        // The owner wins twice: not rewritten, nothing lost, tried again next run.
        val other = device("B", object : SyncGuard {
            override suspend fun prepare(base: RemoteFs) = Guarded.Go(ProtectedRemoteFs(racing, mapOf("g1" to key1), "g1" to key1), "g1")
        })
        racing.times = 2
        val r2 = other.syncer.sync()
        assertTrue(SyncProblem.NotRewritten(cFile) in r2.problems, r2.problems.toString())
        assertTrue(ownerLine in decrypted(cFile, key1, "g1"))
        assertEquals("g1", state(other).rewriteFor)
    }

    @Test
    fun noGuardLeavesStateFieldsUntouched() = runTest {
        val a = device("A")
        a.append("2026-11-24T08:00:00Z")
        a.syncer.sync()
        val s = state(a)
        assertNull(s.seenGeneration)
        assertNull(s.rewriteFor)
        assertTrue(s.rewritten.isEmpty())
    }
}
