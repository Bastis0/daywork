package de.daywork.core.store

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** Line helpers for JSONL event files. */
object Lines {
    fun of(bytes: ByteArray): List<String> = bytes.decodeToString().split('\n').map { it.trimEnd('\r') }.filter { it.isNotBlank() }

    /** All lines of [first] in order, then the lines of [second] that [first] lacks. */
    fun union(first: List<String>, second: List<String>): ByteArray {
        val seen = first.toHashSet()
        return (first + second.filter { seen.add(it) }).joinToString("") { "$it\n" }.encodeToByteArray()
    }

    /**
     * One content for several files of the name [name] (Google Drive allows that), oldest first: event files are united, so
     * that nothing of either gets lost; of other files the oldest counts.
     */
    fun unionCopies(name: String, copies: List<ByteArray>): ByteArray =
        if (copies.size == 1 || !name.endsWith(".jsonl")) copies.first()
        else copies.drop(1).fold(copies.first()) { acc, next -> union(of(acc), of(next)) }

    /** A complete JSON object (an event, possibly of a newer schema); false for a half-written line. */
    fun isComplete(line: String): Boolean = try {
        Json.parseToJsonElement(line) is JsonObject
    } catch (e: SerializationException) {
        false
    }
}
