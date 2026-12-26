package de.daywork.core.update

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.io.files.Path
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer

class UpdateClientTest {
    private val b64 = Base64.getEncoder()
    private val pair = Ed25519KeyPairGenerator().apply { init(Ed25519KeyGenerationParameters(SecureRandom())) }.generateKeyPair()
    private val pub = b64.encodeToString((pair.public as Ed25519PublicKeyParameters).encoded)
    private fun sign(d: ByteArray) = Ed25519Signer().run { init(true, pair.private as Ed25519PrivateKeyParameters); update(d, 0, d.size); b64.encodeToString(generateSignature()) }
    private fun sha(d: ByteArray) = MessageDigest.getInstance("SHA-256").digest(d).joinToString("") { "%02x".format(it) }

    private val apk = ByteArray(5000) { (it % 251).toByte() }
    private val manifest = """{"version":"1.5.0","date":"2026-12-28","files":{"android":{"name":"DayWork-1.5.0.apk","size":${apk.size},"sha256":"${sha(apk)}"}}}""".encodeToByteArray()
    private val requests = mutableListOf<HttpRequestData>()

    private fun client(current: String = "1.4.2", sig: String = sign(manifest), handler: (suspend MockRequestHandleScope.(HttpRequestData) -> io.ktor.client.request.HttpResponseData)? = null) =
        UpdateClient(current, MockEngine { req ->
            requests += req
            handler?.invoke(this, req) ?: when (req.url.toString()) {
                "${UPDATE_BASE}latest.json" -> respond(manifest)
                "${UPDATE_BASE}latest.json.sig" -> respond("$sig\n")
                "${UPDATE_BASE}DayWork-1.5.0.apk" -> respond(apk)
                else -> respondError(HttpStatusCode.NotFound)
            }
        }, publicKey = pub)

    @Test
    fun checkReportsEachCase() = runTest {
        val available = assertIs<UpdateCheck.Available>(client().check())
        assertEquals("1.5.0", available.manifest.version)
        assertEquals("DayWork/1.4.2", requests.first().headers[HttpHeaders.UserAgent])
        assertEquals(UpdateCheck.UpToDate, client(current = "1.5.0").check())
        assertEquals(UpdateCheck.Invalid, client(sig = sign("other".encodeToByteArray())).check())
        assertEquals(UpdateCheck.Invalid, client { respondError(HttpStatusCode.NotFound) }.check())
        assertEquals(UpdateCheck.Offline, client { throw IOException("no network") }.check())
        assertEquals(UpdateCheck.Offline, client { throw java.nio.channels.UnresolvedAddressException() }.check(), "DNS failure (CIO)")
    }

    private fun tmp() = Files.createTempDirectory("dw-upd")

    @Test
    fun downloadKeepsOnlyVerifiedFiles() = runTest {
        val m = (client().check() as UpdateCheck.Available).manifest
        val file = m.file(UpdatePlatform.ANDROID)!!
        val dir = tmp()
        val target = dir.resolve("DayWork-1.5.0.apk")
        var seen = 0L
        assertTrue(client().download(file, Path(target.toString())) { seen = it })
        assertTrue(apk.contentEquals(Files.readAllBytes(target)))
        assertEquals(apk.size.toLong(), seen)
        assertEquals(listOf("DayWork-1.5.0.apk"), Files.list(dir).map { it.fileName.toString() }.toList())

        val bad = dir.resolve("bad.apk")
        assertFalse(client().download(file.copy(sha256 = "00"), Path(bad.toString())))
        assertFalse(client { respond(apk.copyOf(1000)) }.download(file, Path(bad.toString())))
        assertFalse(client { throw IOException("cut") }.download(file, Path(bad.toString())))
        assertEquals(listOf("DayWork-1.5.0.apk"), Files.list(dir).map { it.fileName.toString() }.toList(), "no .part, no bad file")
        assertEquals("${UPDATE_BASE}DayWork-1.5.0.apk", requests.last { it.url.toString().endsWith(".apk") }.url.toString())
    }
}
