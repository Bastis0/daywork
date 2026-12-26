package de.daywork.core.sync.google

import de.daywork.core.store.Lines
import de.daywork.core.sync.PutResult
import de.daywork.core.sync.RemoteEntry
import de.daywork.core.sync.RemoteException
import de.daywork.core.sync.RemoteFs
import de.daywork.core.sync.defaultEngine
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.encodeURLParameter
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * [RemoteFs] on Google Drive with scope drive.file: the sync folder [folder] (a path) lies in "My Drive". Drive allows several
 * files and folders of one name and has no conditional writes, so: folders of one name are read as one, new files go into the
 * oldest; files of one name count as one (event files merged line by line, others: the oldest); a write checks the etag right
 * before, goes into every file of that name, and checks the listing right after. Nothing is ever deleted. [token]`(true)` must fetch a new access token.
 */
class DriveRemoteFs(
    private val token: suspend (forceNew: Boolean) -> String,
    folder: String,
    engine: HttpClientEngine = defaultEngine(),
    private val pageSize: Int = 1000,
) : RemoteFs, AutoCloseable {
    private val base = folder.split('/').filter { it.isNotEmpty() }
    private val http = HttpClient(engine) {
        expectSuccess = false
        install(HttpTimeout) {
            connectTimeoutMillis = 5_000
            requestTimeoutMillis = 60_000
        }
    }

    private class Item(val id: String, val name: String, val folder: Boolean, val created: String, val checksum: String?)

    /**
     * Folders this instance created in the last minutes, by parent id and name: Drive may list a new folder only seconds
     * later, and the next call must not create a second one. Short-lived on purpose, so that a folder put in the trash is
     * not used for long (there is no cache of found folders: see the 9.9 ruling).
     */
    private val created = mutableMapOf<Pair<String, String>, Pair<String, TimeSource.Monotonic.ValueTimeMark>>()

    private fun segments(path: String) = base + path.split('/').filter { it.isNotEmpty() }

    /** Oldest first: what counts when there are several of one name. */
    private fun List<Item>.oldestFirst() = sortedWith(compareBy<Item>({ it.created }, { it.id }))

    private fun etag(files: List<Item>): String? = files.oldestFirst().map { it.checksum ?: it.id }.joinToString("+").ifEmpty { null }

    override suspend fun list(dir: String): List<RemoteEntry>? {
        val ids = folders(segments(dir), create = false) ?: return null
        return children(ids).groupBy { it.name }.map { (name, items) ->
            val folder = items.any { it.folder }
            RemoteEntry(name, folder, if (folder) null else etag(items.filter { !it.folder }))
        }.sortedBy { it.name }
    }

    override suspend fun get(path: String): Pair<ByteArray, String?>? {
        val (contents, etag) = getCopies(path) ?: return null
        return Lines.unionCopies(path, contents) to etag
    }

    override suspend fun getCopies(path: String): Pair<List<ByteArray>, String?>? {
        val (parent, name) = split(path)
        val ids = folders(parent, create = false) ?: return null
        val files = children(ids).filter { !it.folder && it.name == name }.oldestFirst()
        // Gone between listing and download: missing, never an empty file.
        val read = files.mapNotNull { f ->
            val r = call("get") { method = HttpMethod.Get; url("https://www.googleapis.com/drive/v3/files/${f.id}?alt=media") }
            if (r.status.value == 404) null else f to body("get") { r.bodyAsBytes() }
        }
        // The etag covers only what was read: if a skipped file is still there, the next write fails and reads again.
        return if (read.isEmpty()) null else read.map { it.second } to etag(read.map { it.first })
    }

    override suspend fun put(path: String, bytes: ByteArray, ifMatch: String?): PutResult {
        val (parent, name) = split(path)
        val ids = folders(parent, create = true)!!
        val before = children(ids).filter { !it.folder && it.name == name }.oldestFirst()
        if (etag(before) != ifMatch) return PutResult.PreconditionFailed
        // Every file of this name gets the new content (none is deleted): no copy may keep plain text or an old key.
        val written = if (before.isEmpty()) listOf(upload(ids.first(), name, bytes)) else before.map { update(it.id, bytes) }
        // No conditional writes on Drive: look again. Another device may have created the same name meanwhile.
        val after = children(ids).filter { !it.folder && it.name == name }.oldestFirst()
        if (before.isEmpty() && after.size > 1 && after.first().id != written.single()) return PutResult.PreconditionFailed
        // Only the files written here: a copy that appeared meanwhile was never read, so the next write must not pass.
        return PutResult.Ok(etag(after.filter { it.id in written }))
    }

    override suspend fun mkdirs(dir: String) {
        folders(segments(dir), create = true)
    }

    override fun close() = http.close()

    private fun split(path: String): Pair<List<String>, String> {
        val s = segments(path)
        require(s.size > base.size) { "no file name in '$path'" }
        return s.dropLast(1) to s.last()
    }

    /** Ids of the folder at [path] below "My Drive" (several if Drive has several of one name), oldest first; null if missing. */
    private suspend fun folders(path: List<String>, create: Boolean): List<String>? {
        var ids = listOf("root")
        for (name in path) {
            val found = children(ids).filter { it.folder && it.name == name }.oldestFirst().map { it.id }
            val key = ids.first() to name
            // Only when the listing does not show it yet; one extra call then, and never a folder in the trash.
            val recent = if (found.isNotEmpty()) null else created[key]?.takeIf { it.second.elapsedNow() < 2.minutes }?.first?.takeIf { usable(it) }
            if (recent == null) created.remove(key)
            ids = found.ifEmpty {
                when {
                    recent != null -> listOf(recent)
                    create -> listOf(createFolder(ids.first(), name).also { created[key] = it to TimeSource.Monotonic.markNow() })
                    else -> return null
                }
            }
        }
        return ids
    }

    /** The folder [id] still exists and is not in the trash. */
    private suspend fun usable(id: String): Boolean {
        val r = call("check") { method = HttpMethod.Get; url("https://www.googleapis.com/drive/v3/files/$id?fields=id,trashed") }
        if (r.status.value == 404) return false
        return parse(r, "check")["trashed"]?.jsonPrimitive?.content != "true"
    }

    private suspend fun children(parents: List<String>): List<Item> = parents.flatMap { parent ->
        val result = mutableListOf<Item>()
        var page: String? = null
        do {
            val q = "'$parent' in parents and trashed = false"
            val u = "https://www.googleapis.com/drive/v3/files?q=${q.encodeURLParameter()}&pageSize=$pageSize&spaces=drive" +
                "&fields=${"nextPageToken,files(id,name,mimeType,createdTime,md5Checksum,sha256Checksum)".encodeURLParameter()}" +
                (page?.let { "&pageToken=${it.encodeURLParameter()}" } ?: "")
            val r = call("list") { method = HttpMethod.Get; url(u) }
            if (r.status.value == 404) break   // the folder went away in between: nothing in it
            val o = parse(r, "list")
            o["files"]?.jsonArray?.forEach { e ->
                val f = e.jsonObject
                result += Item(
                    f.str("id")!!, f.str("name")!!, f.str("mimeType") == FOLDER, f.str("createdTime") ?: "",
                    f.str("sha256Checksum") ?: f.str("md5Checksum"),
                )
            }
            page = o.str("nextPageToken")
        } while (page != null)
        result
    }

    private suspend fun createFolder(parent: String, name: String): String {
        val meta = buildJsonObject { put("name", name); put("mimeType", FOLDER); put("parents", JsonArray(listOf(JsonPrimitive(parent)))) }
        val r = call("mkdir") {
            method = HttpMethod.Post
            url("https://www.googleapis.com/drive/v3/files?fields=id")
            setBody(ByteArrayContent(meta.toString().encodeToByteArray(), ContentType.Application.Json))
        }
        return parse(r, "mkdir").str("id") ?: throw RemoteException("mkdir: no id", offline = false, status = r.status.value)
    }

    private suspend fun upload(parent: String, name: String, bytes: ByteArray): String {
        val meta = buildJsonObject { put("name", name); put("parents", JsonArray(listOf(JsonPrimitive(parent)))) }
        val boundary = "daywork-" + kotlin.random.Random.nextLong().toULong().toString(16)
        val body = "--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n--$boundary\r\nContent-Type: application/octet-stream\r\n\r\n"
            .encodeToByteArray() + bytes + "\r\n--$boundary--\r\n".encodeToByteArray()
        val r = call("put") {
            method = HttpMethod.Post
            url("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id")
            setBody(ByteArrayContent(body, ContentType.parse("multipart/related; boundary=$boundary")))
        }
        return parse(r, "put").str("id") ?: throw RemoteException("put: no id", offline = false, status = r.status.value)
    }

    private suspend fun update(id: String, bytes: ByteArray): String {
        val r = call("put") {
            method = HttpMethod.Patch
            url("https://www.googleapis.com/upload/drive/v3/files/$id?uploadType=media&fields=id")
            setBody(ByteArrayContent(bytes, ContentType.Application.OctetStream))
        }
        if (r.status.value == 404) throw RemoteException("put: file vanished", offline = true, status = 404)
        return parse(r, "put").str("id") ?: id
    }

    private suspend fun parse(r: HttpResponse, what: String): JsonObject {
        if (r.status.value !in 200..299) throw RemoteException("$what: refused (${r.status.value})", offline = false, status = r.status.value)
        return body(what) { Json.parseToJsonElement(r.bodyAsText()).jsonObject }
    }

    private suspend fun <T> body(what: String, read: suspend () -> T): T = try {
        read()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw RemoteException("$what: reading the answer failed (${e::class.simpleName})", offline = true, cause = e)
    }

    /** One request with the current token; on 401 once more with a new one. Rate limits and server errors count as offline. */
    private suspend fun call(what: String, setup: HttpRequestBuilder.() -> Unit): HttpResponse {
        var r = send(what, accessToken(what, false), setup)
        if (r.status.value == 401) r = send(what, accessToken(what, true), setup)
        val status = r.status.value
        when {
            status == 401 -> throw RemoteException("$what: Google sign-in needed", offline = false, status = 401)
            status == 403 -> {
                val reason = runCatching { r.bodyAsText() }.getOrDefault("")
                when {
                    "storageQuotaExceeded" in reason -> throw RemoteException("$what: Google Drive is full", offline = false, status = STORAGE_FULL)
                    "ateLimitExceeded" in reason -> throw RemoteException("$what: Google rate limit", offline = true, status = 403)
                    else -> throw RemoteException("$what: access denied (403)", offline = false, status = 403)
                }
            }
            status == 429 || status >= 500 -> throw RemoteException("$what: Google busy ($status)", offline = true, status = status)
        }
        return r
    }

    private suspend fun accessToken(what: String, forceNew: Boolean): String = try {
        token(forceNew)
    } catch (e: SignInRequired) {
        throw RemoteException("$what: Google sign-in needed", offline = false, cause = e, status = 401)
    }

    private suspend fun send(what: String, token: String, setup: HttpRequestBuilder.() -> Unit): HttpResponse = try {
        // Not named "build": HttpRequestBuilder has a member of that name, which would win.
        http.request {
            setup()
            header(HttpHeaders.Authorization, "Bearer $token")
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: RemoteException) {
        throw e
    } catch (e: Exception) {
        throw RemoteException("$what: no connection (${e::class.simpleName})", offline = true, cause = e)
    }

    companion object {
        private const val FOLDER = "application/vnd.google-apps.folder"

        /** [RemoteException.status] when the user's Drive has no space left (like WebDAV's 507). */
        const val STORAGE_FULL = 507
    }
}

private fun JsonObject.str(k: String) = this[k]?.jsonPrimitive?.content

/** The grant was withdrawn or has expired: the user must sign in again. */
class SignInRequired : Exception("Google sign-in required")
