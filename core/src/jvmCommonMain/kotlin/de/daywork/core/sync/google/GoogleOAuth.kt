package de.daywork.core.sync.google

import de.daywork.core.sync.RemoteException
import de.daywork.core.sync.defaultEngine
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.Parameters
import io.ktor.http.encodeURLParameter
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/** The only scope DayWork asks for: files the app created itself (non-sensitive). */
const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"

/** OAuth client of the Google project. [secret]: desktop only; Google does not treat it as confidential for installed apps. */
class GoogleClient(val id: String, val secret: String?) {
    override fun toString() = "GoogleClient(id=$id)"

    companion object {
        /** The JSON Google offers for download ("installed" for a desktop client); null if unusable. */
        fun parse(text: String): GoogleClient? = runCatching {
            val o = Json.parseToJsonElement(text).jsonObject
            val c = (o["installed"] ?: o["web"])!!.jsonObject
            GoogleClient(c.string("client_id")!!, c.string("client_secret"))
        }.getOrNull()
    }
}

class GoogleTokens(val access: String, val refresh: String?, val expiresAt: Instant) {
    override fun toString() = "GoogleTokens(expiresAt=$expiresAt)"
}


private fun JsonObject.string(name: String) = this[name]?.jsonPrimitive?.content

private fun b64(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

/** RFC 7636: 43 characters from 32 random bytes. */
fun pkceVerifier(): String = b64(ByteArray(32).also { SecureRandom().nextBytes(it) })

fun pkceChallenge(verifier: String): String = b64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

fun randomState(): String = b64(ByteArray(16).also { SecureRandom().nextBytes(it) })

/** Authorization code with PKCE, token refresh and the account's address. Messages never carry tokens or the secret. */
class GoogleOAuth(private val client: GoogleClient, engine: HttpClientEngine = defaultEngine(), private val now: () -> Instant = { Clock.System.now() }) {
    private val http = HttpClient(engine) {
        expectSuccess = false
        install(HttpTimeout) {
            connectTimeoutMillis = 5_000
            requestTimeoutMillis = 30_000
        }
    }

    fun authorizationUrl(redirect: String, challenge: String, state: String): String =
        "https://accounts.google.com/o/oauth2/v2/auth?" + listOf(
            "client_id" to client.id, "redirect_uri" to redirect, "response_type" to "code", "scope" to DRIVE_FILE_SCOPE,
            "code_challenge" to challenge, "code_challenge_method" to "S256", "state" to state,
            // A refresh token, and always the consent screen, so that a second sign-in gets one again.
            "access_type" to "offline", "prompt" to "consent",
        ).joinToString("&") { (k, v) -> "$k=${v.encodeURLParameter()}" }

    suspend fun exchange(code: String, verifier: String, redirect: String): GoogleTokens = tokens(
        "code" to code, "code_verifier" to verifier, "redirect_uri" to redirect, "grant_type" to "authorization_code",
    )

    /** @throws SignInRequired if Google no longer accepts [refresh]. */
    suspend fun refresh(refresh: String): GoogleTokens = tokens("refresh_token" to refresh, "grant_type" to "refresh_token")

    /** Best effort: ends the grant at Google (the user can also do it in the Google account). */
    suspend fun revoke(token: String) {
        runCatching { send("revoke") { http.submitForm("https://oauth2.googleapis.com/revoke", Parameters.build { append("token", token) }) } }
    }

    /** The signed-in account, to tell places apart and to show it in the settings. */
    suspend fun accountEmail(access: String): String = driveAccountEmail(access, http)

    private suspend fun tokens(vararg form: Pair<String, String>): GoogleTokens {
        val r = send("token") {
            http.submitForm("https://oauth2.googleapis.com/token", Parameters.build {
                form.forEach { (k, v) -> append(k, v) }
                append("client_id", client.id)
                client.secret?.let { append("client_secret", it) }
            })
        }
        val text = r.bodyAsText()
        val o = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
        // Only Google's error code is kept: the description may quote what was sent.
        val error = o?.string("error")
        if (error == "invalid_grant") throw SignInRequired()
        failOnServer(r, "token")
        if (r.status.value != 200 || o == null) throw RemoteException("token: refused (${error ?: r.status.value})", offline = false, status = r.status.value)
        val access = o.string("access_token") ?: throw RemoteException("token: no access token", offline = false, status = r.status.value)
        val seconds = o["expires_in"]?.jsonPrimitive?.long ?: 3600
        return GoogleTokens(access, o.string("refresh_token"), now() + seconds.seconds)
    }

    private fun failOnServer(r: HttpResponse, what: String) {
        if (r.status.value == 429 || r.status.value >= 500) throw RemoteException("$what: Google busy (${r.status.value})", offline = true, status = r.status.value)
    }

    private suspend fun send(what: String, call: suspend () -> HttpResponse): HttpResponse = try {
        call()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw RemoteException("$what: no connection (${e::class.simpleName})", offline = true, cause = e)
    }
}

/** Access tokens for one refresh token, renewed a minute before they expire; concurrent callers share one renewal. */
class TokenSource(private val oauth: GoogleOAuth, private val refresh: String, private val now: () -> Instant = { Clock.System.now() }) {
    private val lock = Mutex()
    private var current: GoogleTokens? = null

    suspend fun token(forceNew: Boolean = false): String = lock.withLock {
        val c = current
        if (!forceNew && c != null && now() < c.expiresAt - 60.seconds) return@withLock c.access
        oauth.refresh(refresh).also { current = it }.access
    }
}

/** The Google account behind [access] (Drive "about"; works with drive.file). Also used on Android, where there is no [GoogleOAuth]. */
suspend fun driveAccountEmail(access: String, http: HttpClient? = null): String {
    if (http == null) return HttpClient(defaultEngine()) { expectSuccess = false }.use { driveAccountEmail(access, it) }
    val r = try {
        http.get("https://www.googleapis.com/drive/v3/about?fields=user(emailAddress)") { header(HttpHeaders.Authorization, "Bearer $access") }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw RemoteException("about: no connection (${e::class.simpleName})", offline = true, cause = e)
    }
    if (r.status.value == 401) throw SignInRequired()
    if (r.status.value == 429 || r.status.value >= 500) throw RemoteException("about: Google busy (${r.status.value})", offline = true, status = r.status.value)
    val o = runCatching { Json.parseToJsonElement(r.bodyAsText()).jsonObject }.getOrNull()
    return o?.get("user")?.jsonObject?.string("emailAddress") ?: throw RemoteException("about: no account in the answer (${r.status.value})", offline = false, status = r.status.value)
}
