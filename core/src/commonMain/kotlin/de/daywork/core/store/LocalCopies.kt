package de.daywork.core.store

import de.daywork.core.model.DeviceId
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

/**
 * Local copies of other devices' events are only a cache of the share. When the share folder changes, they belong to
 * the old folder: they are removed together with the sync state, and the next sync loads the new folder. This device's
 * own folder is never touched (its events are uploaded to the new folder).
 */
object LocalCopies {
    /** Returns the number of device folders removed. */
    fun dropOtherDevices(root: Path, own: DeviceId): Int {
        val fs = SystemFileSystem
        val devices = Path(root, "devices")
        var removed = 0
        if (fs.exists(devices)) {
            for (dir in fs.list(devices)) {
                if (dir.name == own.value || fs.metadataOrNull(dir)?.isDirectory != true) continue
                deleteRecursively(dir)
                removed++
            }
        }
        val state = Path(root, "sync-state.json")
        if (fs.exists(state)) fs.delete(state)
        return removed
    }

    private fun deleteRecursively(p: Path) {
        val fs = SystemFileSystem
        if (fs.metadataOrNull(p)?.isDirectory == true) fs.list(p).forEach { deleteRecursively(it) }
        fs.delete(p, mustExist = false)
    }
}
