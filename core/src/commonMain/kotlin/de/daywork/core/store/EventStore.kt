package de.daywork.core.store

import de.daywork.core.event.Event
import de.daywork.core.event.Payload
import de.daywork.core.model.DeviceId
import kotlin.time.Instant

/** Append-only log of events. Nothing is ever changed or removed. */
interface EventStore {
    val device: DeviceId

    /** Writes a new event of this device; assigns id and seq (highest own seq + 1). */
    fun append(payload: Payload, at: Instant): Event = appendAll(listOf(payload), at).single()

    /** Writes all [payloads] in one go or none of them. [file] is an own file for a large batch (default: the day's file). */
    fun appendAll(payloads: List<Payload>, at: Instant, file: String? = null): List<Event>

    /** All events of all device folders, sorted by at, device, seq; duplicates by id only once. */
    fun load(): LoadResult
}

data class LoadResult(val events: List<Event>, val problems: List<LoadProblem>)

/** A line that could not be read. It stays in the file and is skipped. */
data class LoadProblem(val file: String, val line: Int, val message: String)
