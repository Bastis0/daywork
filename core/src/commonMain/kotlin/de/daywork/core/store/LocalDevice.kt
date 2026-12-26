package de.daywork.core.store

import de.daywork.core.AppInfo
import de.daywork.core.model.DeviceId
import kotlinx.io.files.Path
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** This installation. Also written to the share as `devices/<id>/device.json`. */
@Serializable
data class DeviceInfo(val id: DeviceId, val name: String, val platform: String, val appVersion: String)

object LocalDevice {
    private val json = Json { ignoreUnknownKeys = true }

    /** Reads `<root>/device.json`; creates it the first time with [DeviceId.create] from [name]. */
    fun loadOrCreate(root: Path, name: String, platform: String): DeviceInfo {
        val file = Path(root, "device.json")
        val existing = AtomicFile.readOrNull(file)?.let { json.decodeFromString(DeviceInfo.serializer(), it.decodeToString()) }
        val device = existing?.copy(appVersion = AppInfo.version)
            ?: DeviceInfo(DeviceId.create(name), name, platform, AppInfo.version)
        if (device != existing) AtomicFile.write(file, encode(device))
        return device
    }

    fun encode(device: DeviceInfo): ByteArray = json.encodeToString(DeviceInfo.serializer(), device).encodeToByteArray()
}
