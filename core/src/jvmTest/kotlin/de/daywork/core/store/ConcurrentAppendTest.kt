package de.daywork.core.store

import de.daywork.core.TempDir
import de.daywork.core.event.WorkStopped
import de.daywork.core.model.DeviceId
import de.daywork.core.model.EntityId
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlinx.datetime.TimeZone

class ConcurrentAppendTest {
    private val dir = TempDir()

    @AfterTest
    fun cleanUp() = dir.delete()

    @Test
    fun parallelAppendsLoseNothing() {
        val store = FileEventStore(dir.path, DeviceId("Pixel-8_a3f2"), TimeZone.of("Europe/Berlin"))
        val at = Instant.parse("2026-11-24T08:00:00Z")
        val threads = List(4) { thread { repeat(25) { store.append(WorkStopped(EntityId.random(), at), at) } } }
        threads.forEach { it.join() }
        val events = store.load().events
        assertEquals(100, events.size)
        assertEquals((1L..100L).toList(), events.map { it.seq }.sorted())
    }
}
