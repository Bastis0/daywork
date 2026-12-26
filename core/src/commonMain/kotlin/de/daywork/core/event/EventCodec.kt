package de.daywork.core.event

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/** One event per line (JSON Lines), the same format locally and on the share. */
object EventCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        classDiscriminator = "type"
        explicitNulls = false
    }

    /** A single JSON line without line break. */
    fun encodeLine(e: Event): String = json.encodeToString(Event.serializer(), e)

    /**
     * Throws [kotlinx.serialization.SerializationException] for a damaged or unknown line and
     * [UnsupportedSchemaException] for a line of a newer schema version.
     */
    fun decodeLine(line: String): Event {
        val element = json.parseToJsonElement(line)
        val version = (element as? JsonObject)?.get("v")?.jsonPrimitive?.intOrNull ?: Event.SCHEMA
        if (version > Event.SCHEMA) throw UnsupportedSchemaException(version)
        return json.decodeFromJsonElement(Event.serializer(), element)
    }
}
