package de.daywork.core.sync

import kotlin.test.Test
import kotlin.test.assertEquals

class MultistatusTest {
    @Test
    fun parsesNextcloudResponse() {
        val entries = Multistatus.parse(NextcloudSamples.EVENTS_DIR, "devices/Pixel-8_a3f2/events")
        assertEquals(
            listOf(RemoteEntry("2026-11-23.jsonl", false, "abc123"), RemoteEntry("2026-11-24.jsonl", false, "def456")),
            entries,
        )
    }

    @Test
    fun parsesDefaultNamespaceAndCollections() {
        val entries = Multistatus.parse(NextcloudSamples.DEVICES_DIR, "devices")
        assertEquals(listOf(RemoteEntry("Pixel-8_a3f2", true, "e1"), RemoteEntry("Laptop Anna_0b1c", true, "e2")), entries)
    }

    @Test
    fun decodesPercentEncodedNames() {
        assertEquals("Laptop Anna_0b1c", Multistatus.parse(NextcloudSamples.DEVICES_DIR, "devices")[1].name)
    }
}
