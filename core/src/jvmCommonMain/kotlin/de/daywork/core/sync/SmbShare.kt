package de.daywork.core.sync

/** [changed]: last write in 100 ns steps, as the server reports it. */
internal data class SmbFile(val name: String, val isDir: Boolean, val changed: Long, val size: Long)

internal enum class SmbError { AUTH, NO_SHARE, NOT_FOUND, EXISTS, BUSY, FULL, SESSION_LOST, OFFLINE, OTHER }

/** [message] never contains credentials. */
internal class SmbFailure(val error: SmbError, message: String, cause: Throwable? = null) : Exception(message, cause)

/** The few operations [SmbRemoteFs] needs; paths relative to the share, separated by "/". All of them block and throw [SmbFailure]. */
internal interface SmbShare : AutoCloseable {
    /** Without "." and "..". */
    fun list(dir: String): List<SmbFile>
    fun stat(path: String): SmbFile

    /** Content together with the file's state. */
    fun read(path: String): Pair<ByteArray, SmbFile>

    /** Writes a new file and has it stored ([SmbError.EXISTS] if there is one). */
    fun create(path: String, bytes: ByteArray)

    /** [SmbError.EXISTS] if [to] exists and [replace] is false. */
    fun rename(from: String, to: String, replace: Boolean)
    fun mkdir(dir: String)
    fun delete(path: String)
}
