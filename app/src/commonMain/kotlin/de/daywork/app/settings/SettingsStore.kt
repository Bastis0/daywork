package de.daywork.app.settings

import de.daywork.core.store.AtomicFile
import kotlinx.io.files.Path
import kotlinx.serialization.json.Json

/** `<root>/settings.json`. A broken file is kept as `settings.json.bad` and the defaults are used. */
class SettingsStore(root: Path) {
    private val file = Path(root, "settings.json")
    private val bad = Path(root, "settings.json.bad")
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; encodeDefaults = true; prettyPrint = true }

    fun load(): DeviceSettings {
        val bytes = AtomicFile.readOrNull(file) ?: return DeviceSettings()
        return try {
            json.decodeFromString(DeviceSettings.serializer(), bytes.decodeToString()).sanitized()
        } catch (e: Exception) {
            AtomicFile.write(bad, bytes)
            DeviceSettings()
        }
    }

    fun save(s: DeviceSettings) = AtomicFile.write(file, json.encodeToString(DeviceSettings.serializer(), s.sanitized()).encodeToByteArray())
}
