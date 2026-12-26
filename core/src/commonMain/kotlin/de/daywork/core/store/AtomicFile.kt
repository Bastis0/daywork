package de.daywork.core.store

import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray

/**
 * Replaces a file so that a crash leaves either the old or the new content, never a mix:
 * write `<name>.tmp`, force it to disk, rename it over the file, force the folder to disk.
 */
object AtomicFile {
    private val fs = SystemFileSystem

    fun write(path: Path, bytes: ByteArray) {
        val dir = path.parent ?: error("File needs a parent folder: $path")
        fs.createDirectories(dir)
        val tmp = Path(dir, "${path.name}.tmp")
        fs.sink(tmp).buffered().use { it.write(bytes) }
        syncToDisk(tmp)
        replaceFile(tmp, path)
        syncDirToDisk(dir)
    }

    fun readOrNull(path: Path): ByteArray? =
        if (fs.exists(path)) fs.source(path).buffered().use { it.readByteArray() } else null
}
