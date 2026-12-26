package de.daywork.core.sync

import com.hierynomus.mssmb2.SMB2Dialect
import de.daywork.core.TempDir
import de.daywork.core.event.WorkStopped
import de.daywork.core.model.EntityId
import de.daywork.core.store.FileEventStore
import de.daywork.core.store.LocalDevice
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone
import org.junit.Assume.assumeTrue

/** Against a real server: DAYWORK_SMB_TEST=host[:port]/share/user and SMB_PASSWORD (spikes/smb/samba.sh). */
class SmbIntegrationTest {
    private val place = System.getenv("DAYWORK_SMB_TEST")
    private val folder = "DayWork-Test ä " + Random.nextInt().toUInt().toString(16)

    private fun target(password: String? = null): SmbTarget {
        assumeTrue(place != null)
        val (host, share, user) = place!!.split('/')
        return SmbTarget(host, share, "", user, password ?: System.getenv("SMB_PASSWORD"), folder)
    }

    private val dirs = mutableListOf<TempDir>()

    private inner class Node(name: String) {
        val dir = TempDir().also { dirs += it }
        val clock = FakeClock()
        val info = LocalDevice.loadOrCreate(dir.path, name, "test")
        val store = FileEventStore(dir.path, info.id, TimeZone.of("Europe/Berlin"))
        val fs = smbRemoteFs(target())
        val syncer = Syncer(dir.path, info, fs, clock, store)
        fun append(at: String) = store.append(WorkStopped(EntityId.random(), Instant.parse(at)), Instant.parse(at))
        fun events() = store.load().events.size
    }

    private fun run(block: suspend () -> Unit) = runBlocking {
        target()
        try { block() } finally { dirs.forEach { it.delete() } }
    }

    @Test
    fun filesAndFolders() = run {
        val fs = smbRemoteFs(target())
        assertNull(fs.list(""))
        assertNull(fs.get("a/b"))
        fs.mkdirs("a/b"); fs.mkdirs("a/b")
        val e1 = assertIs<PutResult.Ok>(fs.put("a/b/x.jsonl", "one".encodeToByteArray(), null)).etag
        assertEquals(PutResult.PreconditionFailed, fs.put("a/b/x.jsonl", "two".encodeToByteArray(), null))
        assertEquals(e1, fs.list("a/b")!!.single().etag)
        assertEquals(e1, fs.get("a/b/x.jsonl")!!.second)
        val e2 = assertIs<PutResult.Ok>(fs.put("a/b/x.jsonl", "two!".encodeToByteArray(), e1)).etag
        assertEquals(PutResult.PreconditionFailed, fs.put("a/b/x.jsonl", "three".encodeToByteArray(), e1))
        assertEquals("two!" to e2, fs.get("a/b/x.jsonl")!!.let { it.first.decodeToString() to it.second })
        assertEquals(listOf(RemoteEntry("b", true, null)), fs.list("a"))
        val big = ByteArray(2_500_000) { (it % 251).toByte() }
        fs.put("a/big", big, null)
        assertTrue(big.contentEquals(fs.get("a/big")!!.first))
        (fs as AutoCloseable).close()
    }

    @Test
    fun devicesConverge() = run {
        val a = Node("A"); val b = Node("B")
        a.append("2026-11-24T08:00:00Z"); b.append("2026-11-24T09:00:00Z")
        repeat(2) { for (n in listOf(a, b)) assertEquals(emptyList(), n.syncer.sync().problems) }
        assertEquals(2 to 2, a.events() to b.events())
        repeat(5) { a.append("2026-11-24T1$it:00:00Z"); assertEquals(emptyList(), a.syncer.sync().problems) }
        b.syncer.sync()
        assertEquals(7, b.events())
        // Nothing to do: nothing is uploaded or downloaded.
        val r = b.syncer.sync()
        assertEquals(0 to 0, r.uploaded to r.downloaded)
    }

    @Test
    fun manyDevicesAtOnce() = run {
        val nodes = (1..6).map { Node("N$it") }
        nodes.forEachIndexed { i, n -> repeat(3) { k -> n.append("2026-11-2${k + 1}T1$i:00:00Z") } }
        runBlocking { nodes.map { async { it.syncer.sync() } }.awaitAll() }.forEach { assertTrue(it.problems.none { p -> p is SyncProblem.OwnFileChangedRemotely }, it.problems.toString()) }
        nodes.forEach { it.syncer.sync() }
        nodes.forEach { assertEquals(emptyList(), it.syncer.sync().problems); assertEquals(18, it.events()) }
    }

    /** From one target to the other, with a device that is no longer used. */
    @Test
    fun moveFromWebDavToSmb() = run {
        val old = FakeRemoteFs()
        val a = Node("A"); val b = Node("B")
        b.append("2026-11-24T09:00:00Z"); a.append("2026-11-24T08:00:00Z")
        Syncer(b.dir.path, b.info, old, b.clock, b.store).sync()
        Syncer(a.dir.path, a.info, old, a.clock, a.store).sync()
        SyncStateStore(a.dir.path).startMove("smb")
        assertEquals(emptyList(), a.syncer.sync().problems)
        val c = Node("C")
        c.syncer.sync()
        assertEquals(2, c.events())
    }

    @Test
    fun wrongPasswordAndMissingShare() = run {
        assertEquals(ConnectionResult.OK, ConnectionCheck.check(smbRemoteFs(target().copy(folder = ""))))
        assertEquals(ConnectionResult.AUTH_FAILED, ConnectionCheck.check(smbRemoteFs(target("falsch").copy(folder = ""))))
        assertEquals(ConnectionResult.NOT_FOUND, ConnectionCheck.check(smbRemoteFs(target().copy(share = "gibtsnicht", folder = ""))))
        val x = assertFailsWith<RemoteException> { smbRemoteFs(target().copy(share = "leer")).mkdirs("x") }
        assertEquals(401, x.status)
    }

    /** A server without encryption (SMB 2.1): signed instead. */
    @Test
    fun oldDialectWithoutEncryption() = run {
        SmbjShare.open(target(), arrayOf(SMB2Dialect.SMB_2_1), encrypt = false).use { s ->
            s.mkdir(folder)
            s.create("$folder/x", "signed".encodeToByteArray())
            assertEquals("signed", s.read("$folder/x").first.decodeToString())
        }
    }
}
