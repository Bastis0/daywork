package de.daywork.core.sync.google

import de.daywork.core.sync.RemoteException
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import io.ktor.utils.io.errors.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest

/** Google sign-in core (plan 9.9, task 2). */
class GoogleOAuthTest {
    private val client = GoogleClient("cid.apps.googleusercontent.com", "s3cr3t-value")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private fun Any.formText() = ((this as OutgoingContent.ByteArrayContent).bytes()).decodeToString()

    @Test
    fun pkceChallengeMatchesRfcExample() =
        // RFC 7636, appendix B.
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", pkceChallenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))

    @Test
    fun verifiersAreRandomAndLongEnough() {
        val a = pkceVerifier(); val b = pkceVerifier()
        assertTrue(a.length in 43..128 && a != b)
        assertTrue(a.all { it.isLetterOrDigit() || it in "-._~" })
    }

    @Test
    fun authorizationUrlAsksOnlyForDriveFile() {
        val u = GoogleOAuth(client, MockEngine { error("no call") }).authorizationUrl("http://127.0.0.1:4711", "chal", "st")
        assertTrue(u.startsWith("https://accounts.google.com/o/oauth2/v2/auth?"))
        assertTrue("scope=https%3A%2F%2Fwww.googleapis.com%2Fauth%2Fdrive.file&" in u)
        listOf("code_challenge=chal", "code_challenge_method=S256", "state=st", "access_type=offline", "response_type=code",
            "redirect_uri=http%3A%2F%2F127.0.0.1%3A4711", "client_id=cid.apps.googleusercontent.com").forEach { assertTrue(it in u, it) }
        assertFalse("s3cr3t" in u)
    }

    @Test
    fun exchangeSendsVerifierAndSecret() = runTest {
        var form = ""
        val oauth = GoogleOAuth(client, MockEngine { r ->
            form = r.body.formText()
            respond("""{"access_token":"at-1","expires_in":3599,"refresh_token":"rt-1","scope":"https://www.googleapis.com/auth/drive.file"}""", headers = json)
        }, now = { Instant.parse("2026-11-26T10:00:00Z") })
        val t = oauth.exchange("code-1", "ver-1", "http://127.0.0.1:4711")
        assertEquals("at-1", t.access); assertEquals("rt-1", t.refresh)
        assertEquals(Instant.parse("2026-11-26T10:59:59Z"), t.expiresAt)
        listOf("code=code-1", "code_verifier=ver-1", "client_secret=s3cr3t-value", "grant_type=authorization_code").forEach { assertTrue(it in form, it) }
    }

    @Test
    fun expiredAccessTokenIsRefreshedOnce() = runTest {
        var now = Instant.parse("2026-11-26T10:00:00Z")
        var refreshes = 0
        val oauth = GoogleOAuth(client, MockEngine {
            refreshes++
            respond("""{"access_token":"at-$refreshes","expires_in":3600}""", headers = json)
        }, now = { now })
        val tokens = TokenSource(oauth, "rt-1", now = { now })
        assertEquals(listOf("at-1", "at-1", "at-1"), List(3) { async { tokens.token() } }.awaitAll())
        assertEquals(1, refreshes)
        now += 3600.seconds
        assertEquals("at-2", tokens.token())
        assertEquals("at-3", tokens.token(forceNew = true))
        assertEquals(3, refreshes)
    }

    @Test
    fun withdrawnGrantAsksToSignInAgain() = runTest {
        val oauth = GoogleOAuth(client, MockEngine { respond("""{"error":"invalid_grant","error_description":"Token has been expired or revoked."}""", HttpStatusCode.BadRequest, json) })
        assertFailsWith<SignInRequired> { TokenSource(oauth, "rt-1").token() }
    }

    @Test
    fun networkAndServerErrorsAreOffline() = runTest {
        val down = GoogleOAuth(client, MockEngine { throw IOException("no route") })
        assertTrue(assertFailsWith<RemoteException> { down.refresh("rt-1") }.offline)
        val busy = GoogleOAuth(client, MockEngine { respondError(HttpStatusCode.ServiceUnavailable) })
        assertTrue(assertFailsWith<RemoteException> { busy.refresh("rt-1") }.offline)
    }

    @Test
    fun accountEmailFromDrive() = runTest {
        var auth: String? = null
        val oauth = GoogleOAuth(client, MockEngine { r ->
            auth = r.headers[HttpHeaders.Authorization]
            assertTrue(r.url.toString().startsWith("https://www.googleapis.com/drive/v3/about"))
            respond("""{"user":{"emailAddress":"anna@example.org","displayName":"Anna"}}""", headers = json)
        })
        assertEquals("anna@example.org", oauth.accountEmail("at-1"))
        assertEquals("Bearer at-1", auth)
    }

    @Test
    fun tokensNeverInMessagesOrLogs() = runTest {
        val t = GoogleTokens("at-SECRET", "rt-SECRET", Instant.parse("2026-11-26T10:00:00Z"))
        assertFalse("SECRET" in t.toString())
        assertFalse("s3cr3t" in client.toString())
        val oauth = GoogleOAuth(client, MockEngine { respond("""{"error":"invalid_client","error_description":"bad rt-SECRET"}""", HttpStatusCode.Unauthorized, json) })
        val e = assertFailsWith<Exception> { oauth.refresh("rt-SECRET") }
        assertFalse("SECRET" in (e.message ?: "") || "s3cr3t" in (e.message ?: ""), e.message)
    }

    @Test
    fun clientFileOfGoogle() {
        val c = GoogleClient.parse("""{"installed":{"client_id":"x.apps.googleusercontent.com","project_id":"p","client_secret":"y","redirect_uris":["http://localhost"]}}""")
        assertEquals("x.apps.googleusercontent.com", c?.id); assertEquals("y", c?.secret)
        assertEquals(null, GoogleClient.parse("{}")); assertEquals(null, GoogleClient.parse("kaputt"))
    }
}
