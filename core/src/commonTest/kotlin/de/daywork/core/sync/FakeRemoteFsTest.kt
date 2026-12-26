package de.daywork.core.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class FakeRemoteFsTest {
    private val bytes = "x".encodeToByteArray()

    @Test
    fun putIfNoneMatchFailsWhenExists() = runTest {
        val fs = FakeRemoteFs()
        fs.mkdirs("a/b")
        assertIs<PutResult.Ok>(fs.put("a/b/f", bytes, null))
        assertEquals(PutResult.PreconditionFailed, fs.put("a/b/f", bytes, null))
    }

    @Test
    fun putIfMatchFailsOnStaleEtag() = runTest {
        val fs = FakeRemoteFs()
        fs.mkdirs("a")
        val first = fs.put("a/f", bytes, null) as PutResult.Ok
        fs.tamper("a/f", "y".encodeToByteArray())
        assertEquals(PutResult.PreconditionFailed, fs.put("a/f", bytes, first.etag))
    }

    @Test
    fun listShowsDirsAndFiles() = runTest {
        val fs = FakeRemoteFs()
        fs.mkdirs("devices/A/events")
        fs.put("devices/A/events/1.jsonl", bytes, null)
        assertEquals(listOf("A"), fs.list("devices")!!.map { it.name })
        assertTrue(fs.list("devices/A/events")!!.single().etag != null)
        assertEquals(null, fs.list("nope"))
    }

    @Test
    fun offlineAfterThrows() = runTest {
        val fs = FakeRemoteFs(offlineAfter = 1)
        fs.list("")
        val e = assertFailsWith<RemoteException> { fs.list("") }
        assertTrue(e.offline)
    }
}
