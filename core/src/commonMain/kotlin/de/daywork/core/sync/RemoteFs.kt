package de.daywork.core.sync

/** A file or folder in a remote folder listing. [etag] without quotes. */
data class RemoteEntry(val name: String, val isDir: Boolean, val etag: String?)

sealed interface PutResult {
    data class Ok(val etag: String?) : PutResult

    /** The file changed (or exists) on the share; nothing was written. */
    data object PreconditionFailed : PutResult
}

/** [offline]: network down or server unreachable, try again later. Never carries credentials. */
class RemoteException(
    message: String,
    val offline: Boolean,
    cause: Throwable? = null,
    /** HTTP status if the server answered. */
    val status: Int? = null,
) : Exception(message, cause)

/** The sync folder on the share. Paths are relative to it, separated by "/". */
interface RemoteFs {
    /** Entries of [dir] without [dir] itself; null if the folder does not exist. */
    suspend fun list(dir: String): List<RemoteEntry>?

    /** Content and etag; null if the file does not exist. */
    suspend fun get(path: String): Pair<ByteArray, String?>?

    /**
     * Like [get], but the content of every file of that name, unmerged: a target that allows several (Google Drive)
     * returns them all, oldest first, so that each can be decoded on its own.
     */
    suspend fun getCopies(path: String): Pair<List<ByteArray>, String?>? = get(path)?.let { listOf(it.first) to it.second }

    /** Writes only if the file still has [ifMatch] as etag, or (null) does not exist yet. */
    suspend fun put(path: String, bytes: ByteArray, ifMatch: String?): PutResult

    /** Creates [dir] and missing parents; existing folders are fine. */
    suspend fun mkdirs(dir: String)
}

sealed interface RemoteRead {
    data object Missing : RemoteRead

    /** [plain]: the file (or one of several of its name) lies unencrypted on the share. */
    data class Content(val bytes: ByteArray, val etag: String?, val plain: Boolean) : RemoteRead

    /** The file exists but cannot be decoded; it must be neither taken over nor overwritten blindly. */
    data class Unreadable(val etag: String?) : RemoteRead
}

/** A [RemoteFs] that tells an unreadable file from a missing one and remembers what it saw. */
interface ReadableRemote : RemoteFs {
    suspend fun read(path: String): RemoteRead

    /** Paths that were found unencrypted. */
    val plainPaths: Set<String>

    /** Paths that could not be decoded. */
    val unreadablePaths: Set<String>
}
