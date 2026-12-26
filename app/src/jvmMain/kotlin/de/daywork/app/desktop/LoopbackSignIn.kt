package de.daywork.app.desktop

import com.sun.net.httpserver.HttpServer
import de.daywork.app.format.Texts
import de.daywork.app.platform.GoogleSignIn
import de.daywork.app.platform.SignInProblem
import de.daywork.app.platform.SignInResult
import de.daywork.app.settings.SyncCredentials
import de.daywork.core.sync.RemoteException
import de.daywork.core.sync.google.GoogleClient
import de.daywork.core.sync.google.GoogleOAuth
import de.daywork.core.sync.google.SignInRequired
import de.daywork.core.sync.google.TokenSource
import de.daywork.core.sync.google.pkceChallenge
import de.daywork.core.sync.google.pkceVerifier
import de.daywork.core.sync.google.randomState
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URLDecoder
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Sign-in in the browser with a loopback redirect and PKCE (Google's way for desktop apps): a server on 127.0.0.1 with a free
 * port takes exactly one answer, then it is gone. [open] shows the URL in the browser.
 */
class LoopbackSignIn(private val oauth: GoogleOAuth, private val open: (String) -> Unit, private val timeout: Duration = 5.minutes) {
    private sealed interface Answer {
        data class Code(val code: String) : Answer
        data object Cancelled : Answer
        data object Refused : Answer
    }

    suspend fun signIn(): SignInResult {
        val state = randomState()
        val verifier = pkceVerifier()
        val answer = CompletableDeferred<Answer>()
        val server = withContext(Dispatchers.IO) { HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0) }
        val redirect = "http://127.0.0.1:${server.address.port}"
        server.createContext("/") { ex ->
            val q = (ex.requestURI.rawQuery ?: "").split("&").filter { "=" in it }
                .associate { it.substringBefore("=") to URLDecoder.decode(it.substringAfter("="), Charsets.UTF_8) }
            if (ex.requestURI.path != "/" || (q["code"] == null && q["error"] == null)) {
                ex.sendResponseHeaders(404, -1); ex.close(); return@createContext
            }
            // Exactly one answer counts; the server may live a moment longer (Windows), later requests get nothing.
            if (answer.isCompleted) {
                ex.sendResponseHeaders(400, -1); ex.close(); return@createContext
            }
            val a = when {
                q["state"] != state -> Answer.Refused
                q["error"] != null -> Answer.Cancelled
                else -> Answer.Code(q.getValue("code"))
            }
            val ok = a is Answer.Code
            val page = "<!doctype html><html><head><meta charset=\"utf-8\"><title>DayWork</title></head>" +
                "<body style=\"font-family:sans-serif;margin:3em\"><h2>DayWork</h2><p>${if (ok) Texts.googleSignedInPage else Texts.googleNotSignedInPage}</p></body></html>"
            val bytes = page.encodeToByteArray()
            ex.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
            answer.complete(a)
        }
        server.start()
        try {
            open(oauth.authorizationUrl(redirect, pkceChallenge(verifier), state))
            val a = withTimeoutOrNull(timeout) { answer.await() } ?: return SignInResult.Failed(SignInProblem.TIMEOUT)
            return when (a) {
                Answer.Cancelled -> SignInResult.Cancelled
                Answer.Refused -> SignInResult.Failed(SignInProblem.REFUSED)
                is Answer.Code -> {
                    val t = oauth.exchange(a.code, verifier, redirect)
                    val refresh = t.refresh ?: return SignInResult.Failed(SignInProblem.REFUSED)
                    SignInResult.Ok(SyncCredentials.GoogleDrive(oauth.accountEmail(t.access), refresh))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: RemoteException) {
            return SignInResult.Failed(if (e.offline) SignInProblem.OFFLINE else SignInProblem.REFUSED)
        } catch (e: SignInRequired) {
            return SignInResult.Failed(SignInProblem.REFUSED)
        } finally {
            // Exactly one answer: afterwards nobody can reach the port any more.
            withContext(Dispatchers.IO) { server.stop(0) }
        }
    }
}

/** The desktop client from the file Google offers (built into the app from the build machine, see app/build.gradle.kts). */
fun desktopGoogleClient(text: String?): GoogleClient? = text?.let { GoogleClient.parse(it) }

/** The client built into this app; null if it was built without the client file. */
fun bundledGoogleClient(): GoogleClient? = desktopGoogleClient(DesktopGoogleSignIn::class.java.getResource("/daywork/google-desktop-client.json")?.readText())

/** Desktop [GoogleSignIn]; [client] null = this build has no Google client. */
class DesktopGoogleSignIn(private val client: GoogleClient?, private val open: (String) -> Unit) : GoogleSignIn {
    private val oauth = client?.let { GoogleOAuth(it) }
    private val sources = mutableMapOf<String, TokenSource>()

    override val unavailable: SignInProblem? get() = if (client == null) SignInProblem.NOT_CONFIGURED else null

    override suspend fun signIn(): SignInResult = oauth?.let { LoopbackSignIn(it, open).signIn() } ?: SignInResult.Failed(SignInProblem.NOT_CONFIGURED)

    override suspend fun accessToken(c: SyncCredentials.GoogleDrive, forceNew: Boolean): String {
        val o = oauth ?: throw SignInRequired()
        val refresh = c.refreshToken ?: throw SignInRequired()
        val source = synchronized(sources) { sources.getOrPut(refresh) { TokenSource(o, refresh) } }
        return source.token(forceNew)
    }

    override suspend fun signOut(c: SyncCredentials.GoogleDrive) {
        val refresh = c.refreshToken ?: return
        synchronized(sources) { sources.remove(refresh) }
        oauth?.revoke(refresh)
    }
}
