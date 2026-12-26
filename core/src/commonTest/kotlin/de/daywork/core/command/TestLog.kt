package de.daywork.core.command

import de.daywork.core.event.Event
import de.daywork.core.event.Payload
import de.daywork.core.model.DeviceId
import de.daywork.core.model.EntityId
import de.daywork.core.projection.Projection
import de.daywork.core.projection.Projector
import kotlin.time.Instant

/** In-memory event log for command tests. */
class TestLog {
    private val events = mutableListOf<Event>()
    private val device = DeviceId("Pixel-8_a3f2")

    fun add(payloads: List<Payload>, at: Instant): TestLog {
        payloads.forEach { events += Event(EntityId.random(), device, events.size + 1L, at, 60, it) }
        return this
    }

    fun add(payload: Payload, at: Instant) = add(listOf(payload), at)

    val projection: Projection get() = Projector.project(events)
}
