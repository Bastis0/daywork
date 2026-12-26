package de.daywork.core.store

import de.daywork.core.TempDir
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

class AtomicFileTest {
    private val dir = TempDir()

    @AfterTest
    fun cleanUp() = dir.delete()

    @Test
    fun writeReplacesContent() {
        val file = Path(dir.path, "a", "b.txt")
        AtomicFile.write(file, "one".encodeToByteArray())
        AtomicFile.write(file, "two".encodeToByteArray())
        assertContentEquals("two".encodeToByteArray(), AtomicFile.readOrNull(file))
    }

    @Test
    fun noTmpLeftBehind() {
        AtomicFile.write(Path(dir.path, "x.txt"), byteArrayOf(1, 2))
        assertTrue(SystemFileSystem.list(dir.path).none { it.name.endsWith(".tmp") })
    }

    @Test
    fun readOrNullMissing() = assertNull(AtomicFile.readOrNull(Path(dir.path, "missing.txt")))
}
