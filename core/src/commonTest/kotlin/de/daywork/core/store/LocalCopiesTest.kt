package de.daywork.core.store

import de.daywork.core.TempDir
import de.daywork.core.model.DeviceId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.writeString

class LocalCopiesTest {
    private fun write(p: Path, text: String) {
        SystemFileSystem.createDirectories(p.parent!!)
        SystemFileSystem.sink(p).buffered().use { it.writeString(text) }
    }

    @Test
    fun dropsOtherDevicesAndSyncStateKeepsOwn() {
        val root = TempDir().path
        val own = Path(root, "devices", "Pixel_0001", "events", "2026-11-22.jsonl")
        write(own, "own\n")
        write(Path(root, "devices", "Laptop_0002", "events", "2026-11-22.jsonl"), "other\n")
        write(Path(root, "devices", "Laptop_0002", "device.json"), "{}")
        write(Path(root, "devices", "Tablet_0003", "events", "2026-11-21.jsonl"), "other\n")
        write(Path(root, "sync-state.json"), "{}")
        assertEquals(2, LocalCopies.dropOtherDevices(root, DeviceId("Pixel_0001")))
        assertTrue(SystemFileSystem.exists(own))
        assertFalse(SystemFileSystem.exists(Path(root, "devices", "Laptop_0002")))
        assertFalse(SystemFileSystem.exists(Path(root, "devices", "Tablet_0003")))
        assertFalse(SystemFileSystem.exists(Path(root, "sync-state.json")))
    }

    @Test
    fun nothingToDrop() {
        val root = TempDir().path
        assertEquals(0, LocalCopies.dropOtherDevices(root, DeviceId("Pixel_0001")))
    }
}
