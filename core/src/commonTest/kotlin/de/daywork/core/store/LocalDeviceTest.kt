package de.daywork.core.store

import de.daywork.core.AppInfo
import de.daywork.core.TempDir
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

class LocalDeviceTest {
    private val dir = TempDir()

    @AfterTest
    fun cleanUp() = dir.delete()

    @Test
    fun createsDeviceOnce() {
        val first = LocalDevice.loadOrCreate(dir.path, "Pixel 8", "android")
        val second = LocalDevice.loadOrCreate(dir.path, "Other name", "android")
        assertEquals(first.id, second.id)
        assertTrue(SystemFileSystem.exists(Path(dir.path, "device.json")))
    }

    @Test
    fun deviceIdUsesName() {
        val d = LocalDevice.loadOrCreate(dir.path, "Pixel 8", "android")
        assertTrue(d.id.value.startsWith("Pixel-8_"), d.id.value)
        assertEquals("Pixel 8", d.name)
        assertEquals("android", d.platform)
    }

    @Test
    fun updatesAppVersion() {
        val file = Path(dir.path, "device.json")
        LocalDevice.loadOrCreate(dir.path, "Laptop", "linux")
        val old = AtomicFile.readOrNull(file)!!.decodeToString().replace(AppInfo.version, "0.0.1")
        AtomicFile.write(file, old.encodeToByteArray())
        assertEquals(AppInfo.version, LocalDevice.loadOrCreate(dir.path, "Laptop", "linux").appVersion)
        assertTrue(AtomicFile.readOrNull(file)!!.decodeToString().contains(AppInfo.version))
    }
}
