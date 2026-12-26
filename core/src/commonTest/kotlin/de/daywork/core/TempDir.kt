package de.daywork.core

import kotlin.random.Random
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory

/** A fresh temporary directory for one test; [delete] removes it with all content. */
class TempDir {
    val path = Path(SystemTemporaryDirectory, "daywork-test-" + Random.nextLong().toULong().toString(16))

    init {
        SystemFileSystem.createDirectories(path)
    }

    fun delete() = deleteRecursively(path)

    private fun deleteRecursively(p: Path) {
        if (SystemFileSystem.metadataOrNull(p)?.isDirectory == true) SystemFileSystem.list(p).forEach { deleteRecursively(it) }
        SystemFileSystem.delete(p, mustExist = false)
    }
}
