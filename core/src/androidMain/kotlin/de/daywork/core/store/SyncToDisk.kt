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

internal actual fun replaceFile(from: Path, to: Path) = SystemFileSystem.atomicMove(from, to)
