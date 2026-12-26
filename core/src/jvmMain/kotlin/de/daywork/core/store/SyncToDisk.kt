package de.daywork.core.store

import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.Paths
import java.nio.file.StandardOpenOption
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

internal actual fun syncToDisk(path: Path) {
    FileOutputStream(path.toString(), true).use { it.fd.sync() }
}

internal actual fun syncDirToDisk(dir: Path) {
    try {
        FileChannel.open(Paths.get(dir.toString()), StandardOpenOption.READ).use { it.force(true) }
    } catch (_: IOException) {
        // Windows cannot open folders as channels; the rename is still atomic there.
    }
}

/** Windows: a virus scanner or indexer may hold the file for a moment; try again before giving up. */
internal actual fun replaceFile(from: Path, to: Path) = retrying(attempts = 8, pauseMs = 60) { SystemFileSystem.atomicMove(from, to) }

internal fun <T> retrying(attempts: Int, pauseMs: Long, block: () -> T): T {
    repeat(attempts - 1) {
        try {
            return block()
        } catch (_: IOException) {
            Thread.sleep(pauseMs)
        }
    }
    return block()
}
