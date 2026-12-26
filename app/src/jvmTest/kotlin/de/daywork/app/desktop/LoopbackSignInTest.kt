package de.daywork.app.desktop

import de.daywork.app.platform.SignInProblem
import de.daywork.app.platform.SignInResult
import de.daywork.app.settings.SyncCredentials
import de.daywork.core.sync.google.GoogleClient
import de.daywork.core.sync.google.GoogleOAuth
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLDecoder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.runBlocking

/** Desktop "Mit Google anmelden": browser + loopback redirect (plan 9.9, task 2). */
class LoopbackSignInTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val google = GoogleOAuth(GoogleClient("cid", "sec"), MockEngine { r ->
        if (r.url.host == "oauth2.googleapis.com") respond("""{"access_token":"at","expires_in":3600,"refresh_token":"rt-1"}""", headers = json)
        else respond("""{"user":{"emailAddress":"anna@example.org"}}""", headers = json)
    })

    private fun params(url: String) = URI(url).rawQuery.split("&").associate { it.substringBefore("=") to URLDecoder.decode(it.substringAfter("="), Charsets.UTF_8) }

    /** The "browser": calls the redirect with [query] built from the sign-in URL's parameters. */
    private fun browser(after: (String) -> Unit = {}, query: (Map<String, String>) -> String) = { url: String ->
        val p = params(url)
        Thread {
            val target = p.getValue("redirect_uri") + "/?" + query(p)
            (URI(target).toURL().openConnection() as HttpURLConnection).run { responseCode; disconnect() }
            after(p.getValue("redirect_uri"))
        }.start()
        Unit
    }

    @Test
    fun signInGivesAccountAndRefreshToken() = runBlocking {
        val r = LoopbackSignIn(google, browser { p -> "state=${p["state"]}&code=abc" }).signIn()
        assertEquals(SignInResult.Ok(SyncCredentials.GoogleDrive("anna@example.org", "rt-1")), r)
    }

    @Test
    fun wrongStateIsRefused() = runBlocking {
        assertEquals(SignInResult.Failed(SignInProblem.REFUSED), LoopbackSignIn(google, browser { "state=forged&code=abc" }).signIn())
    }

    @Test
    fun cancelledInBrowser() = runBlocking {
        assertEquals(SignInResult.Cancelled, LoopbackSignIn(google, browser { p -> "state=${p["state"]}&error=access_denied" }).signIn())
    }

    /**
     * Only the first answer counts, and nothing after it gets an answer page: Windows stops the server later than Linux
     * (testen.bat 27.11.2026), so the second request may still reach it – then it must be refused, not answered.
     */
    @Test
    fun secondRequestIsRefused() = runBlocking {
        var second: Int? = null
        val done = java.util.concurrent.CountDownLatch(1)
        val r = LoopbackSignIn(google, browser({ redirect ->
            // Right away: the server is most likely still running.
            second = runCatching { (URI("$redirect/?state=x&code=evil").toURL().openConnection() as HttpURLConnection).responseCode }.getOrNull()
            done.countDown()
        }) { p -> "state=${p["state"]}&code=abc" }).signIn()
        done.await()
        assertTrue(r is SignInResult.Ok)
        assertTrue(second == null || second == 400, "second answer must be refused (connection or 400), was HTTP $second")
    }

    @Test
    fun timeoutEndsWaiting() = runBlocking {
        assertEquals(SignInResult.Failed(SignInProblem.TIMEOUT), LoopbackSignIn(google, { }, timeout = 300.milliseconds).signIn())
    }

    @Test
    fun listensOnlyOnLoopback() = runBlocking {
        var redirect = ""
        LoopbackSignIn(google, { url -> redirect = params(url).getValue("redirect_uri") }, timeout = 200.milliseconds).signIn()
        assertTrue(redirect.startsWith("http://127.0.0.1:"), redirect)
    }

    @Test
    fun withoutRefreshTokenItFails() = runBlocking {
        val noRefresh = GoogleOAuth(GoogleClient("cid", "sec"), MockEngine { respond("""{"access_token":"at","expires_in":3600}""", headers = json) })
        assertEquals(SignInResult.Failed(SignInProblem.REFUSED), LoopbackSignIn(noRefresh, browser { p -> "state=${p["state"]}&code=abc" }).signIn())
    }

    @Test
    fun clientFileIsRead() {
        assertEquals("cid.apps.googleusercontent.com", desktopGoogleClient("""{"installed":{"client_id":"cid.apps.googleusercontent.com","client_secret":"s"}}""")?.id)
        assertEquals(null, desktopGoogleClient(null))
    }

    /** On a build machine with the client file the build carries it; elsewhere the app simply offers no Google Drive. */
    @Test
    fun clientIsBuiltInWhenTheBuildMachineHasIt() {
        // The same places as app/build.gradle.kts: Linux build machine, or next to "quelle" on the Windows drive.
        val onMachine = java.io.File(System.getProperty("user.home"), ".local/share/daywork-google/desktop-client.json").isFile ||
            java.io.File(System.getProperty("user.dir"), "../../google-desktop-client.json").isFile
        assertEquals(onMachine, bundledGoogleClient() != null)
        if (onMachine) assertTrue(bundledGoogleClient()!!.id.endsWith(".apps.googleusercontent.com"))
    }
}
