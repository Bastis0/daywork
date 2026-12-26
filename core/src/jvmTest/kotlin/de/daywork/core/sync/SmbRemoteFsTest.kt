package de.daywork.core.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

private const val HOUR = 36_000_000_000L

/** In-memory share. [failAt]: the n-th call from now fails with [failWith]. */
private class FakeShare : SmbShare {
    val files = linkedMapOf<String, Pair<ByteArray, Long>>()
    val dirs = linkedSetOf("")
    var clock = 100 * HOUR
    var failAt: Int? = null
    var failWith = SmbError.OFFLINE
    val failures = mutableMapOf<String, SmbError>()
    val calls = mutableListOf<String>()
    @Volatile var closed = 0

    private fun call(name: String) {
        calls += name
        failures[name.substringBefore(' ')]?.let { throw SmbFailure(it, "fake") }
        failAt?.let { if (it == 0) { failAt = null; throw SmbFailure(failWith, "fake") } else failAt = it - 1 }
    }

    private fun parent(p: String) = p.substringBeforeLast('/', "")
    private fun name(p: String) = p.substringAfterLast('/')
    private fun missing(): Nothing = throw SmbFailure(SmbError.NOT_FOUND, "fake")

    override fun list(dir: String): List<SmbFile> {
        call("list $dir")
        if (dir !in dirs) missing()
        return dirs.filter { it.isNotEmpty() && parent(it) == dir }.map { SmbFile(name(it), true, 1, 0) } +
            files.filter { parent(it.key) == dir }.map { SmbFile(name(it.key), false, it.value.second, it.value.first.size.toLong()) }
    }

    override fun stat(path: String): SmbFile {
        call("stat $path")
        if (path in dirs) return SmbFile(name(path), true, 1, 0)
        return files[path]?.let { SmbFile(name(path), false, it.second, it.first.size.toLong()) } ?: missing()
    }

    override fun read(path: String): Pair<ByteArray, SmbFile> {
        call("read $path")
        return files[path]?.let { it.first to SmbFile(name(path), false, it.second, it.first.size.toLong()) } ?: missing()
    }

    override fun create(path: String, bytes: ByteArray) {
        call("create $path")
        if (parent(path) !in dirs) missing()
        if (path in files) throw SmbFailure(SmbError.EXISTS, "fake")
        files[path] = bytes to ++clock
    }

    override fun rename(from: String, to: String, replace: Boolean) {
        call("rename $from $to")
        if (to in files && !replace) throw SmbFailure(SmbError.EXISTS, "fake")
        files[to] = files.remove(from) ?: missing()
    }

    override fun mkdir(dir: String) {
        call("mkdir $dir")
        if (!dirs.add(dir)) throw SmbFailure(SmbError.EXISTS, "fake")
    }

    override fun delete(path: String) {
        call("delete $path")
        files.remove(path) ?: missing()
    }

    override fun close() { closed++ }
}

class SmbRemoteFsTest {
    private val share = FakeShare()
    private var connects = 0
    private val fs = SmbRemoteFs("Däy Work/sub") { connects++; share }
    private fun b(s: String) = s.encodeToByteArray()
    private fun text(p: String) = share.files["Däy Work/sub/$p"]?.first?.decodeToString()
    private fun tmps() = share.files.keys.filter { it.endsWith(".tmp") }

    private suspend fun put(s: String, etag: String? = null) = fs.put("devices/a.jsonl", b(s), etag)

    private suspend fun ready() = fs.mkdirs("devices")

    @Test
    fun createReadAndReplace() = runTest {
        ready()
        val first = (put("one") as PutResult.Ok).etag
        assertEquals("one" to first, fs.get("devices/a.jsonl")!!.let { it.first.decodeToString() to it.second })
        assertEquals(listOf(RemoteEntry("a.jsonl", false, first)), fs.list("devices"))
        val second = (put("two", first) as PutResult.Ok).etag
        assertTrue(first != second)
        assertEquals("two", text("devices/a.jsonl"))
        assertEquals(emptyList(), tmps())
    }

    @Test
    fun createOnlyRefusesExistingFile() = runTest {
        ready()
        put("one")
        assertEquals(PutResult.PreconditionFailed, put("two"))
        assertEquals("one", text("devices/a.jsonl"))
        assertEquals(emptyList(), tmps())
    }

    @Test
    fun putWithOldEtagIsRefused() = runTest {
        ready()
        val first = (put("one") as PutResult.Ok).etag
        put("two", first)
        assertEquals(PutResult.PreconditionFailed, put("three", first))
        assertEquals("two", text("devices/a.jsonl"))
    }

    @Test
    fun putOnDeletedFileIsRefused() = runTest {
        ready()
        assertEquals(PutResult.PreconditionFailed, put("x", "1-1"))
        assertNull(text("devices/a.jsonl"))
    }

    /** Someone else creates the file between our check and the rename. */
    @Test
    fun renameCollisionIsRefused() = runTest {
        ready()
        share.failures["rename"] = SmbError.EXISTS
        assertEquals(PutResult.PreconditionFailed, put("x"))
        assertEquals(emptyList(), tmps())
    }

    @Test
    fun interruptedPutLeavesOldFile() = runTest {
        ready()
        val first = (put("one") as PutResult.Ok).etag
        for (n in 0..2) {   // create, stat, rename
            share.failAt = n
            share.failWith = SmbError.FULL   // not retried
            assertFailsWith<RemoteException> { put("two", first) }
            share.failAt = null
            assertEquals("one", text("devices/a.jsonl"), "call $n")
        }
        // Only the answer is lost: the new file is complete.
        share.failAt = 3
        assertFailsWith<RemoteException> { put("two", first) }
        assertEquals("two", text("devices/a.jsonl"))
    }

    @Test
    fun mkdirsIsIdempotent() = runTest {
        ready(); ready()
        assertEquals(listOf("", "Däy Work", "Däy Work/sub", "Däy Work/sub/devices"), share.dirs.toList())
    }

    @Test
    fun missingFolderAndFileAreNull() = runTest {
        assertNull(fs.list("devices"))
        assertNull(fs.get("devices/x"))
    }

    @Test
    fun hiddenFilesAreNotListed() = runTest {
        ready()
        share.create("Däy Work/sub/devices/.x.jsonl.12345678.tmp", b(""))
        assertEquals(emptyList(), fs.list("devices"))
    }

    @Test
    fun ownLeftoversOlderThanAnHourAreRemoved() = runTest {
        ready()
        val d = "Däy Work/sub/devices"
        share.create("$d/.a.jsonl.0123abcd.tmp", b("old"))
        share.create("$d/.other.tmp", b("not ours"))
        share.create("$d/b.jsonl", b("data"))
        share.clock += 2 * HOUR
        share.create("$d/.a.jsonl.89abcdef.tmp", b("young"))
        put("one")
        assertEquals(setOf(".other.tmp", "b.jsonl", ".a.jsonl.89abcdef.tmp", "a.jsonl"), share.files.keys.map { it.substringAfterLast('/') }.toSet())
    }

    @Test
    fun errorsAreMapped() = runTest {
        for ((e, offline, status) in listOf(
            Triple(SmbError.AUTH, false, 401), Triple(SmbError.NO_SHARE, false, 404), Triple(SmbError.OFFLINE, true, null), Triple(SmbError.BUSY, true, null),
            Triple(SmbError.FULL, false, null), Triple(SmbError.OTHER, false, null),
        )) {
            share.failures["list"] = e
            val x = assertFailsWith<RemoteException> { fs.list("devices") }
            assertEquals(offline to status, x.offline to x.status, e.name)
        }
    }

    /** No right to replace a file someone has open: try again later, do not ask for the password. */
    @Test
    fun fileInUseIsOffline() = runTest {
        ready()
        val first = (put("one") as PutResult.Ok).etag
        share.failures["rename"] = SmbError.AUTH
        assertTrue(assertFailsWith<RemoteException> { put("two", first) }.offline)
        assertEquals(emptyList(), tmps())
    }

    @Test
    fun lostSessionIsOpenedAgainOnce() = runTest {
        ready()
        assertEquals(1, connects)
        share.failAt = 0
        share.failWith = SmbError.SESSION_LOST
        assertEquals(emptyList(), fs.list("devices"))
        assertEquals(2, connects)
        repeat(200) { if (share.closed == 0) Thread.sleep(10) }   // closed in the background
        assertEquals(1, share.closed)
        share.failures["list"] = SmbError.SESSION_LOST
        assertTrue(assertFailsWith<RemoteException> { fs.list("devices") }.offline)
        assertEquals(3, connects)
    }

    @Test
    fun closedStaysClosed() = runTest {
        ready()
        fs.close()
        assertTrue(assertFailsWith<RemoteException> { fs.list("devices") }.offline)
        assertEquals(1, connects)
    }

    @Test
    fun passwordNeverInMessages() {
        assertFalse("secret" in SmbTarget("h", "s", "d", "u", "secret").toString())
    }

    @Test
    fun serverAwayIsOffline() = runTest {
        val x = assertFailsWith<RemoteException> { smbRemoteFs(SmbTarget("127.0.0.1:1", "s", "", "u", "secret")).list("") }
        assertTrue(x.offline)
        assertFalse("secret" in x.stackTraceToString())
    }

    /** The limit before an action must hold although smbj blocks; nothing may overtake the blocked call. */
    @Test
    fun blockedCallDoesNotHoldTheCaller() = kotlinx.coroutines.runBlocking {
        val gate = java.util.concurrent.CountDownLatch(1)
        val inner = FakeShare()
        val blocking = object : SmbShare by inner {
            override fun list(dir: String): List<SmbFile> { gate.await(); return inner.list(dir) }
        }
        val fs = SmbRemoteFs("") { blocking }
        val before = System.nanoTime()
        assertNull(kotlinx.coroutines.withTimeoutOrNull(200) { fs.list("") })
        assertTrue((System.nanoTime() - before) / 1_000_000 < 3_000)
        assertNull(kotlinx.coroutines.withTimeoutOrNull(200) { fs.get("a") })
        assertTrue(inner.calls.isEmpty(), "waits for the running call")
        gate.countDown()
        assertNull(fs.get("a"))
        assertEquals(listOf("list ", "read a"), inner.calls)
    }

    @Test
    fun closingADeadConnectionDoesNotHoldTheCaller() {
        val gate = java.util.concurrent.CountDownLatch(1)
        val inner = FakeShare()
        val fs = SmbRemoteFs("") { object : SmbShare by inner { override fun close() { gate.await() } } }
        kotlinx.coroutines.runBlocking { fs.list("") }
        val before = System.nanoTime()
        fs.close()
        assertTrue((System.nanoTime() - before) / 1_000_000 < 3_000)
        gate.countDown()
    }

    @Test
    fun missingRightsAreNotReportedAsOffline() = runTest {
        ready()
        share.failures["rename"] = SmbError.AUTH
        assertTrue(assertFailsWith<RemoteException> { put("one") }.offline)
        share.failures["delete"] = SmbError.AUTH
        assertEquals(401, assertFailsWith<RemoteException> { put("one") }.status)
    }
}
