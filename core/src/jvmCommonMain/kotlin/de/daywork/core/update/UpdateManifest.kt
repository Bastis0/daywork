package de.daywork.core.update

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Folder on Bastian's website with `latest.json`, its signature and the packages. */
const val UPDATE_BASE = "https://www.mertinkat.de/downloads/daywork/"

enum class UpdatePlatform(val key: String) { LINUX("linux"), WINDOWS("windows"), ANDROID("android") }

/** One package; [name] is a bare file name below [UPDATE_BASE]. */
@Serializable
data class UpdateFile(val name: String, val size: Long, val sha256: String)

/** `latest.json`: the newest version, its notes per language and one package per platform. */
@Serializable
data class UpdateManifest(
    val version: String,
    val date: String,
    val notes: Map<String, String> = emptyMap(),
    val files: Map<String, UpdateFile>,
) {
    /** Notes in [lang], else German, else empty. */
    fun notesFor(lang: String): String = notes[lang] ?: notes["de"].orEmpty()

    fun file(platform: UpdatePlatform): UpdateFile? = files[platform.key]
}

private val json = Json { ignoreUnknownKeys = true }

/** null if the file is unreadable, has no version or names a file with a path. */
fun parseManifest(bytes: ByteArray): UpdateManifest? {
    val m = runCatching { json.decodeFromString(UpdateManifest.serializer(), bytes.decodeToString()) }.getOrNull() ?: return null
    if (m.version.isBlank()) return null
    if (m.files.values.any { f -> f.name.isBlank() || '/' in f.name || '\\' in f.name || ".." in f.name || f.size < 0 }) return null
    return m
}

/** True if [candidate] is a higher version than [current] ("1.10.0" > "1.9.9"); non-numeric parts: false. */
fun isNewer(candidate: String, current: String): Boolean {
    fun parts(v: String): List<Int>? = v.trim().removePrefix("v").split('.').map { it.toIntOrNull() ?: return null }
    val a = parts(candidate) ?: return false
    val b = parts(current) ?: return false
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }
        val y = b.getOrElse(i) { 0 }
        if (x != y) return x > y
    }
    return false
}
