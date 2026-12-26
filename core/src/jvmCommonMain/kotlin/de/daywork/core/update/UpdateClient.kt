package de.daywork.core.update

import de.daywork.core.sync.defaultEngine
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.utils.io.readAvailable
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path

sealed interface UpdateCheck {
    data object UpToDate : UpdateCheck
    data class Available(val manifest: UpdateManifest) : UpdateCheck
    /** Missing, unreadable or wrongly signed update information. */
    data object Invalid : UpdateCheck
    data object Offline : UpdateCheck
}

interface UpdateSource {
    suspend fun check(): UpdateCheck

    /** Loads [file] to [target]; true only if size and SHA-256 match. Never leaves a partial file behind. */
    suspend fun download(file: UpdateFile, target: Path, progress: (Long) -> Unit = {}): Boolean
}

/** Asks [base] for `latest.json` (signed) and downloads packages from there. Sends nothing but the version. */
class UpdateClient(
    private val currentVersion: String,
    engine: HttpClientEngine = defaultEngine(),
    private val base: String = UPDATE_BASE,
    private val publicKey: String = UPDATE_PUBLIC_KEY,
) : UpdateSource {
    private val http = HttpClient(engine) {
        expectSuccess = false
        install(HttpTimeout) { connectTimeoutMillis = 15_000; socketTimeoutMillis = 30_000 }
    }

    private suspend fun fetch(name: String): ByteArray? {
        val r = http.get(base + name) { header(HttpHeaders.UserAgent, "DayWork/$currentVersion") }
        return if (r.status == HttpStatusCode.OK) r.bodyAsBytes() else null
    }

    override suspend fun check(): UpdateCheck = try {
        val json = fetch("latest.json")
        val sig = fetch("latest.json.sig")
        val manifest = if (json != null && sig != null && UpdateSignature.verify(json, sig.decodeToString(), publicKey)) parseManifest(json) else null
        when {
            manifest == null -> UpdateCheck.Invalid
            isNewer(manifest.version, currentVersion) -> UpdateCheck.Available(manifest)
            else -> UpdateCheck.UpToDate
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        UpdateCheck.Offline
    } catch (e: java.nio.channels.UnresolvedAddressException) {
        // CIO reports a failed name lookup (no network) this way, not as an IOException.
        UpdateCheck.Offline
    } catch (e: Exception) {
        UpdateCheck.Invalid
    }

    override suspend fun download(file: UpdateFile, target: Path, progress: (Long) -> Unit): Boolean {
        val dest = java.nio.file.Path.of(target.toString())
        val part = dest.resolveSibling(dest.fileName.toString() + ".part")
        try {
            withContext(Dispatchers.IO) { Files.createDirectories(dest.parent) }
            val digest = MessageDigest.getInstance("SHA-256")
            var done = 0L
            val ok = http.prepareGet(base + file.name) { header(HttpHeaders.UserAgent, "DayWork/$currentVersion") }.execute { r ->
                if (r.status != HttpStatusCode.OK) return@execute false
                val ch = r.bodyAsChannel()
                val buf = ByteArray(64 * 1024)
                withContext(Dispatchers.IO) {
                    Files.newOutputStream(part).use { out ->
                        while (true) {
                            val n = ch.readAvailable(buf, 0, buf.size)
                            if (n < 0) break
                            if (n == 0) continue
                            done += n
                            if (done > file.size) return@withContext false
                            digest.update(buf, 0, n)
                            out.write(buf, 0, n)
                            progress(done)
                        }
                    }
                    true
                }
            }
            val hex = digest.digest().joinToString("") { "%02x".format(it) }
            if (!ok || done != file.size || !hex.equals(file.sha256, ignoreCase = true)) return false
            withContext(Dispatchers.IO) { Files.move(part, dest, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE) }
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return false
        } finally {
            runCatching { Files.deleteIfExists(part) }
        }
    }
}
