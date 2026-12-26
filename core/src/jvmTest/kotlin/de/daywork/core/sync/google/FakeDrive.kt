package de.daywork.core.sync.google

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import java.security.MessageDigest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * In-memory Google Drive v3 for the calls DayWork makes (list by parent with paging, create folder, multipart upload, media update,
 * download). drive.file: only what this app created is visible – here simply everything in the fake.
 */
class FakeDrive {
    data class File(
        val id: String, var name: String, val parents: List<String>, val folder: Boolean, val created: String,
        var content: ByteArray = ByteArray(0), var trashed: Boolean = false,
        /** Real Drive: a new item can be missing from listings for a moment (eventual consistency). */
        var hiddenForLists: Int = 0,
    )

    val files = linkedMapOf<String, File>()
    private var next = 0
    private var tick = 0
    var token = "good"
    /** Ids whose download answers 404 (a file that vanished between listing and download). */
    val goneOnDownload = mutableSetOf<String>()
    /** New folders stay out of the next n listings (listing lag of the real Drive). */
    var folderLag = 0
    var calls = 0

    /** Before a request is answered; may return a response instead (errors, rate limits). */
    var before: (MockRequestHandleScope.(HttpRequestData) -> HttpResponseData?)? = null

    fun id() = "id${next++}"
    fun created() = "2026-11-26T10:00:%02d.000Z".format(tick++)

    fun add(name: String, parent: String = "root", folder: Boolean = false, content: String = "", created: String = created()): File =
        File(id(), name, listOf(parent), folder, created, content.encodeToByteArray()).also { files[it.id] = it }

    fun child(parent: String, name: String) = files.values.filter { !it.trashed && parent in it.parents && it.name == name }
    fun text(parent: String, name: String) = child(parent, name).single().content.decodeToString()

    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    private fun meta(f: File) = buildJsonObject {
        put("id", f.id); put("name", f.name); put("createdTime", f.created)
        put("mimeType", if (f.folder) "application/vnd.google-apps.folder" else "text/plain")
        if (!f.folder) {
            put("md5Checksum", MessageDigest.getInstance("MD5").digest(f.content).joinToString("") { "%02x".format(it) })
            put("sha256Checksum", MessageDigest.getInstance("SHA-256").digest(f.content).joinToString("") { "%02x".format(it) })
        }
        putJsonArray("parents") { f.parents.forEach { add(JsonPrimitive(it)) } }
    }

    private fun body(r: HttpRequestData): ByteArray = when (val b = r.body) {
        is OutgoingContent.ByteArrayContent -> b.bytes()
        is OutgoingContent.NoContent -> ByteArray(0)
        else -> error("unexpected body ${b::class}")
    }

    val engine = MockEngine { r ->
        calls++
        before?.invoke(this, r)?.let { return@MockEngine it }
        if (r.headers[HttpHeaders.Authorization] != "Bearer $token") return@MockEngine respond("""{"error":{"code":401}}""", HttpStatusCode.Unauthorized, json)
        val path = r.url.encodedPath
        when {
            r.method == HttpMethod.Get && path == "/drive/v3/files" -> {
                val q = r.url.parameters["q"]!!
                val parent = Regex("'((?:[^'\\\\]|\\\\.)*)' in parents").find(q)!!.groupValues[1]
                require("trashed = false" in q) { "listings must leave out the trash" }
                val all = files.values.filter { !it.trashed && parent in it.parents }.filter { f -> (f.hiddenForLists <= 0).also { if (!it) f.hiddenForLists-- } }
                val size = r.url.parameters["pageSize"]?.toInt() ?: 100
                val start = r.url.parameters["pageToken"]?.toInt() ?: 0
                val page = all.drop(start).take(size)
                respond(buildJsonObject {
                    put("files", JsonArray(page.map(::meta)))
                    if (start + size < all.size) put("nextPageToken", "${start + size}")
                }.toString(), headers = json)
            }
            r.method == HttpMethod.Get && path.startsWith("/drive/v3/files/") && r.url.parameters["alt"] == "media" -> {
                val f = files[path.removePrefix("/drive/v3/files/")]?.takeIf { !it.trashed && it.id !in goneOnDownload } ?: return@MockEngine respond("", HttpStatusCode.NotFound)
                respond(f.content, headers = headersOf(HttpHeaders.ContentType, "application/octet-stream"))
            }
            r.method == HttpMethod.Get && path.startsWith("/drive/v3/files/") -> {
                val f = files[path.removePrefix("/drive/v3/files/")] ?: return@MockEngine respond("", HttpStatusCode.NotFound)
                respond(buildJsonObject { put("id", f.id); put("trashed", f.trashed) }.toString(), headers = json)
            }
            r.method == HttpMethod.Post && path == "/drive/v3/files" -> {
                val m = Json.parseToJsonElement(body(r).decodeToString()).jsonObject
                val f = File(id(), m["name"]!!.jsonPrimitive.content, m["parents"]!!.jsonArray.map { it.jsonPrimitive.content },
                    m["mimeType"]?.jsonPrimitive?.content == "application/vnd.google-apps.folder", created(), hiddenForLists = folderLag)
                files[f.id] = f
                respond(meta(f).toString(), headers = json)
            }
            r.method == HttpMethod.Post && path == "/upload/drive/v3/files" -> {
                require(r.url.parameters["uploadType"] == "multipart")
                val boundary = r.body.contentType!!.parameter("boundary")!!
                // Exactly one CRLF around each part: the content's own line breaks must stay.
                val parts = String(body(r), Charsets.ISO_8859_1).split("--$boundary").drop(1).dropLast(1).map { it.removePrefix("\r\n").removeSuffix("\r\n") }
                val m = Json.parseToJsonElement(parts[0].substringAfter("\r\n\r\n").toByteArray(Charsets.ISO_8859_1).decodeToString()).jsonObject
                val content = parts[1].substringAfter("\r\n\r\n").toByteArray(Charsets.ISO_8859_1)
                val f = File(id(), m["name"]!!.jsonPrimitive.content, m["parents"]!!.jsonArray.map { it.jsonPrimitive.content }, false, created(), content)
                files[f.id] = f
                respond(meta(f).toString(), headers = json)
            }
            r.method == HttpMethod.Patch && path.startsWith("/upload/drive/v3/files/") -> {
                val f = files[path.removePrefix("/upload/drive/v3/files/")]?.takeIf { !it.trashed } ?: return@MockEngine respond("", HttpStatusCode.NotFound)
                f.content = body(r)
                respond(meta(f).toString(), headers = json)
            }
            else -> error("unexpected ${r.method.value} ${r.url}")
        }
    }
}

