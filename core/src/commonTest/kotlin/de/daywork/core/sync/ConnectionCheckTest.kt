package de.daywork.core.sync

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException

class ConnectionCheckTest {
    private val config = SyncConfig("https://cloud.example.org/remote.php/dav/files/daywork/", "daywork", "pw", folder = "")

    private suspend fun check(status: HttpStatusCode, body: String = "") =
        ConnectionCheck.check(WebDavRemoteFs(config, MockEngine { respond(body, status) }))

    @Test fun multistatusIsOk() = runTest { assertEquals(ConnectionResult.OK, check(HttpStatusCode.MultiStatus, NextcloudSamples.EVENTS_DIR)) }
    @Test fun notFound() = runTest { assertEquals(ConnectionResult.NOT_FOUND, check(HttpStatusCode.NotFound)) }
    @Test fun unauthorized() = runTest { assertEquals(ConnectionResult.AUTH_FAILED, check(HttpStatusCode.Unauthorized)) }
    @Test fun forbidden() = runTest { assertEquals(ConnectionResult.AUTH_FAILED, check(HttpStatusCode.Forbidden)) }
    @Test fun unavailable() = runTest { assertEquals(ConnectionResult.OFFLINE, check(HttpStatusCode.ServiceUnavailable)) }
    @Test fun serverErrorGarbage() = runTest { assertEquals(ConnectionResult.OFFLINE, check(HttpStatusCode.InternalServerError, "<<garbage")) }
    @Test fun badRequest() = runTest { assertEquals(ConnectionResult.ERROR, check(HttpStatusCode.BadRequest)) }

    @Test
    fun networkFailureIsOffline() = runTest {
        val fs = WebDavRemoteFs(config, MockEngine { throw IOException("no route") })
        assertEquals(ConnectionResult.OFFLINE, ConnectionCheck.check(fs))
    }

    @Test
    fun baseUrlIsListedWithoutFolder() = runTest {
        var url = ""
        ConnectionCheck.check(WebDavRemoteFs(config, MockEngine { url = it.url.toString(); respond(NextcloudSamples.EVENTS_DIR, HttpStatusCode.MultiStatus) }))
        assertEquals("https://cloud.example.org/remote.php/dav/files/daywork/", url)
    }

    @Test
    fun authFailureCarriesStatus() = runTest {
        val e = runCatching { WebDavRemoteFs(config, MockEngine { respond("", HttpStatusCode.Unauthorized) }).list("") }.exceptionOrNull()
        assertEquals(401, (e as RemoteException).status)
    }
}
