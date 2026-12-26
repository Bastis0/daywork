package de.daywork.core.sync.crypto

import de.daywork.core.sync.FakeRemoteFs
import de.daywork.core.sync.PutResult
import de.daywork.core.sync.RemoteRead
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class ProtectedRemoteFsTest {
    private val remote = FakeRemoteFs()
    private val old = ByteArray(32) { 1 }
    private val key = ByteArray(32) { 2 }
    private val path = "f.jsonl"
    private val lines = "{\"a\":1}\n".encodeToByteArray()

    private fun fs() = ProtectedRemoteFs(remote, mapOf("g1" to old, "g2" to key), "g2" to key)

    @Test
    fun putStoresCiphertextGetReturnsPlain() = runTest {
        val fs = fs()
        val written = assertIs<PutResult.Ok>(fs.put(path, lines, null))
        val stored = remote.files.getValue(path).first
        assertEquals("g2", SyncCipher.generationOf(stored))
        assertFalse("{\"a\":1}" in stored.decodeToString())
        val (bytes, etag) = fs.get(path)!!
        assertContentEquals(lines, bytes)
        assertEquals(written.etag, etag)
        assertFalse(assertIs<RemoteRead.Content>(fs.read(path)).plain)
        assertTrue(fs.plainPaths.isEmpty() && fs.unreadablePaths.isEmpty())
        assertEquals(PutResult.PreconditionFailed, fs.put(path, lines, null))
    }

    @Test
    fun missingFile() = runTest {
        assertEquals(RemoteRead.Missing, fs().read(path))
        assertNull(fs().get(path))
    }

    @Test
    fun plaintextFileIsReadAndReported() = runTest {
        remote.tamper(path, lines)
        val fs = fs()
        val read = assertIs<RemoteRead.Content>(fs.read(path))
        assertContentEquals(lines, read.bytes)
        assertTrue(read.plain)
        assertEquals(setOf(path), fs.plainPaths)
    }

    @Test
    fun oldGenerationReadableWithItsKey() = runTest {
        remote.tamper(path, SyncCipher.encrypt(old, "g1", path, lines))
        assertContentEquals(lines, fs().get(path)!!.first)
    }

    @Test
    fun unknownGenerationIsUnreadable() = runTest {
        remote.tamper(path, SyncCipher.encrypt(key, "g9", path, lines))
        val fs = fs()
        assertEquals(RemoteRead.Unreadable(remote.files.getValue(path).second), fs.read(path))
        assertNull(fs.get(path))
        assertEquals(setOf(path), fs.unreadablePaths)
    }

    @Test
    fun fileCopiedToAnotherPathIsUnreadable() = runTest {
        remote.tamper(path, SyncCipher.encrypt(key, "g2", "other.jsonl", lines))
        assertIs<RemoteRead.Unreadable>(fs().read(path))
    }

    @Test
    fun markerPassesThrough() = runTest {
        val marker = "{\"enabled\":true}".encodeToByteArray()
        val fs = fs()
        assertIs<PutResult.Ok>(fs.put(Markers.PATH, marker, null))
        assertContentEquals(marker, remote.files.getValue(Markers.PATH).first)
        assertContentEquals(marker, fs.get(Markers.PATH)!!.first)
        assertTrue(fs.plainPaths.isEmpty())
    }

    @Test
    fun writeNullWritesPlaintext() = runTest {
        val fs = ProtectedRemoteFs(remote, mapOf("g2" to key), null)
        fs.put(path, lines, null)
        assertContentEquals(lines, remote.files.getValue(path).first)
    }
}
