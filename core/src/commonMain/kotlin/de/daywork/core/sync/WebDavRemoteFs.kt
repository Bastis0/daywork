package de.daywork.core.sync

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.basicAuth
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart
import kotlin.coroutines.cancellation.CancellationException

/** [RemoteFs] over WebDAV (tested against Nextcloud). */
class WebDavRemoteFs(private val config: SyncConfig, engine: HttpClientEngine = defaultEngine()) : RemoteFs, AutoCloseable {
    private val client = HttpClient(engine) {
        expectSuccess = false
        install(HttpTimeout) {
            connectTimeoutMillis = 5_000
            requestTimeoutMillis = 30_000
        }
    }

    private fun url(path: String): String {
        val parts = (listOf(config.folder) + path.split('/')).filter { it.isNotEmpty() }
        return config.baseUrl.trimEnd('/') + "/" + parts.joinToString("/") { it.encodeURLPathPart() }
    }

    private suspend fun call(method: String, path: String, block: io.ktor.client.request.HttpRequestBuilder.() -> Unit = {}): HttpResponse {
        val response = try {
            client.request(url(path)) {
                this.method = HttpMethod(method)
                basicAuth(config.user, config.appPassword)
                block()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw RemoteException("$method $path failed: ${e::class.simpleName}", offline = true, cause = e)
        }
        when (response.status.value) {
            401, 403 -> throw RemoteException("$method $path: authentication failed (${response.status.value})", offline = false, status = response.status.value)
            in 500..599 -> throw RemoteException("$method $path: server error ${response.status.value}", offline = true, status = response.status.value)
        }
        return response
    }

    /** Reading the body can fail mid-transfer: that is a network problem, too. */
    private suspend fun <T> body(method: String, path: String, read: suspend () -> T): T = try {
        read()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw RemoteException("$method $path: reading the answer failed (${e::class.simpleName})", offline = true, cause = e)
    }

    private fun unexpected(method: String, path: String, r: HttpResponse): Nothing =
        throw RemoteException("$method $path: unexpected status ${r.status.value}", offline = false, status = r.status.value)

    private fun HttpResponse.etag() = headers[HttpHeaders.ETag]?.removePrefix("W/")?.trim('"')

    override suspend fun list(dir: String): List<RemoteEntry>? {
        val r = call("PROPFIND", dir) {
            header("Depth", "1")
            contentType(ContentType.Application.Xml)
            setBody(PROPFIND_BODY)
        }
        return when (r.status.value) {
            207 -> Multistatus.parse(body("PROPFIND", dir) { r.bodyAsText() }, "${config.folder}/$dir".trim('/'))
            404 -> null
            else -> unexpected("PROPFIND", dir, r)
        }
    }

    override suspend fun get(path: String): Pair<ByteArray, String?>? {
        val r = call("GET", path)
        return when (r.status.value) {
            200 -> body("GET", path) { r.bodyAsBytes() } to r.etag()
            404 -> null
            else -> unexpected("GET", path, r)
        }
    }

    override suspend fun put(path: String, bytes: ByteArray, ifMatch: String?): PutResult {
        val r = call("PUT", path) {
            if (ifMatch == null) header(HttpHeaders.IfNoneMatch, "*") else header(HttpHeaders.IfMatch, "\"$ifMatch\"")
            contentType(ContentType.Text.Plain)
            setBody(bytes)
        }
        return when (r.status.value) {
            200, 201, 204 -> PutResult.Ok(r.etag())
            412 -> PutResult.PreconditionFailed
            else -> unexpected("PUT", path, r)
        }
    }

    override suspend fun mkdirs(dir: String) {
        val parts = dir.split('/').filter { it.isNotEmpty() }
        for (i in -1 until parts.size) {
            val path = parts.take(i + 1).joinToString("/")
            val r = call("MKCOL", path)
            if (r.status.value !in setOf(201, 405)) unexpected("MKCOL", path, r)
        }
    }

    override fun close() = client.close()

    private companion object {
        const val PROPFIND_BODY = """<?xml version="1.0"?><d:propfind xmlns:d="DAV:"><d:prop><d:getetag/><d:resourcetype/></d:prop></d:propfind>"""
    }
}

internal expect fun defaultEngine(): HttpClientEngine
