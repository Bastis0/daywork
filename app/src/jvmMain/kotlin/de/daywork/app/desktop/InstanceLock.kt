package de.daywork.app.desktop

import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/** OS file lock; held for the life of the process and released by the OS on a crash. */
class InstanceLock private constructor(private val channel: FileChannel, private val lock: FileLock) : AutoCloseable {
    override fun close() {
        runCatching { lock.release() }
        runCatching { channel.close() }
    }

    companion object {
        /** null if another DayWork (process or lock in this JVM) holds [file]. */
        fun tryAcquire(file: Path): InstanceLock? {
            Files.createDirectories(file.parent)
            val ch = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE)
            val lock = try {
                ch.tryLock()
            } catch (e: OverlappingFileLockException) {
                null
            }
            if (lock == null) {
                ch.close()
                return null
            }
            return InstanceLock(ch, lock)
        }
    }
}
