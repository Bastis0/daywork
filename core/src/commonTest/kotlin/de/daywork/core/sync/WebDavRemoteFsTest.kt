package de.daywork.core.sync

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class WebDavRemoteFsTest {
    private val config = SyncConfig("https://cloud.example.org/remote.php/dav/files/daywork/", "daywork", "s3cret-app-pass")
    private val requests = mutableListOf<HttpRequestData>()

    private fun fs(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        WebDavRemoteFs(config, MockEngine { req -> requests += req; handler(req) })

    @Test
    fun listSendsPropfindDepth1() = runTest {
        val fs = fs { respond(NextcloudSamples.EVENTS_DIR.replace("/remote.php/dav/files/daywork/", "/remote.php/dav/files/daywork/"), HttpStatusCode.MultiStatus) }
        val entries = fs.list("devices/Pixel-8_a3f2/events")!!
        assertEquals(2, entries.size)
        val r = requests.single()
        assertEquals("PROPFIND", r.method.value)
        assertEquals("1", r.headers["Depth"])
        assertEquals("https://cloud.example.org/remote.php/dav/files/daywork/DayWork/devices/Pixel-8_a3f2/events", r.url.toString())
        assertTrue(r.headers[HttpHeaders.Authorization]!!.startsWith("Basic "))
    }

    @Test
    fun list404IsNull() = runTest {
        assertNull(fs { respond("", HttpStatusCode.NotFound) }.list("devices"))
    }

    @Test
    fun getReturnsBodyAndEtag() = runTest {
        val fs = fs { respond("line\n", HttpStatusCode.OK, headersOf(HttpHeaders.ETag, "\"x1\"")) }
        val (bytes, etag) = fs.get("devices/A/events/2026-11-24.jsonl")!!
        assertContentEquals("line\n".encodeToByteArray(), bytes)
        assertEquals("x1", etag)
        assertNull(fs { respond("", HttpStatusCode.NotFound) }.get("x"))
    }

    @Test
    fun putFirstTimeUsesIfNoneMatch() = runTest {
        val result = fs { respond("", HttpStatusCode.Created, headersOf(HttpHeaders.ETag, "\"n1\"")) }.put("a/f", byteArrayOf(1), null)
        assertEquals(PutResult.Ok("n1"), result)
        assertEquals("*", requests.single().headers[HttpHeaders.IfNoneMatch])
        assertNull(requests.single().headers[HttpHeaders.IfMatch])
    }

    @Test
    fun putWithEtagUsesIfMatch() = runTest {
        fs { respond("", HttpStatusCode.NoContent) }.put("a/f", byteArrayOf(1), "old")
        assertEquals("\"old\"", requests.single().headers[HttpHeaders.IfMatch])
    }

    @Test
    fun put412IsPreconditionFailed() = runTest {
        assertEquals(PutResult.PreconditionFailed, fs { respond("", HttpStatusCode.PreconditionFailed) }.put("a/f", byteArrayOf(1), "old"))
    }

    @Test
    fun mkdirsCreatesEachLevel() = runTest {
        fs { req -> if (req.url.encodedPath.endsWith("/DayWork")) respond("", HttpStatusCode.MethodNotAllowed) else respond("", HttpStatusCode.Created) }
            .mkdirs("devices/A/events")
        assertEquals(listOf("MKCOL"), requests.map { it.method.value }.distinct())
        assertEquals(
            listOf("DayWork", "DayWork/devices", "DayWork/devices/A", "DayWork/devices/A/events"),
            requests.map { it.url.encodedPath.substringAfter("/daywork/") },
        )
    }

    @Test
    fun authFailureIsNotOffline() = runTest {
        val e = assertFailsWith<RemoteException> { fs { respond("", HttpStatusCode.Unauthorized) }.list("devices") }
        assertFalse(e.offline)
        assertFalse(e.message!!.contains("s3cret"))
    }

    @Test
    fun networkErrorIsOffline() = runTest {
        val e = assertFailsWith<RemoteException> { fs { throw kotlinx.io.IOException("connection refused") }.get("x") }
        assertTrue(e.offline)
    }

    @Test
    fun serverErrorIsOffline() = runTest {
        assertTrue(assertFailsWith<RemoteException> { fs { respond("", HttpStatusCode.ServiceUnavailable) }.get("x") }.offline)
    }

    @Test
    fun passwordNeverInToString() {
        assertFalse(config.toString().contains("s3cret"))
    }

    @Test
    fun nextcloudUrlFromDomainAndUser() {
        assertEquals("https://cloud.example.org/remote.php/dav/files/anna%20maria/", SyncConfig.nextcloudUrl("cloud.example.org", "anna maria"))
        assertTrue(SyncConfig.EXAMPLE_URL.contains("/remote.php/dav/files/"))
    }
}
