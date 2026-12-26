package de.daywork.core.sync.crypto

import de.daywork.core.store.Lines
import de.daywork.core.sync.PutResult
import de.daywork.core.sync.ReadableRemote
import de.daywork.core.sync.RemoteEntry
import de.daywork.core.sync.RemoteFs
import de.daywork.core.sync.RemoteRead
import java.util.concurrent.ConcurrentHashMap

/**
 * Encrypts at the border to the share. [readKeys]: key generation to key; [write]: generation and key for every write, null
 * writes plaintext (after switching off). The marker [Markers.PATH] is plaintext in both directions.
 *
 * Not `RemoteFs by inner`: [getCopies] must not hand out the raw bytes of [inner].
 */
class ProtectedRemoteFs(
    private val inner: RemoteFs,
    private val readKeys: Map<String, ByteArray>,
    private val write: Pair<String, ByteArray>?,
) : ReadableRemote {
    private val plain = ConcurrentHashMap.newKeySet<String>()
    private val unreadable = ConcurrentHashMap.newKeySet<String>()

    override val plainPaths: Set<String> get() = plain
    override val unreadablePaths: Set<String> get() = unreadable

    override suspend fun list(dir: String): List<RemoteEntry>? = inner.list(dir)

    override suspend fun mkdirs(dir: String) = inner.mkdirs(dir)

    override suspend fun get(path: String): Pair<ByteArray, String?>? =
        (read(path) as? RemoteRead.Content)?.let { it.bytes to it.etag }

    override suspend fun read(path: String): RemoteRead {
        if (path == Markers.PATH) {
            return inner.get(path)?.let { RemoteRead.Content(it.first, it.second, plain = true) } ?: RemoteRead.Missing
        }
        val (copies, etag) = inner.getCopies(path) ?: return RemoteRead.Missing
        var anyPlain = false
        val decoded = copies.map { data ->
            if (SyncCipher.isEncrypted(data)) {
                decrypt(path, data)
            } else {
                anyPlain = true
                data
            }
        }
        if (anyPlain) plain += path
        // Never a part of the content: the caller would write it back over the rest.
        if (decoded.any { it == null }) {
            unreadable += path
            return RemoteRead.Unreadable(etag)
        }
        val bytes = Lines.unionCopies(path, decoded.filterNotNull())
        return RemoteRead.Content(bytes, etag, anyPlain)
    }

    override suspend fun put(path: String, bytes: ByteArray, ifMatch: String?): PutResult {
        val sealed = write?.takeIf { path != Markers.PATH }
            ?.let { (generation, key) -> SyncCipher.encrypt(key, generation, path, bytes) }
        return inner.put(path, sealed ?: bytes, ifMatch)
    }

    private fun decrypt(path: String, data: ByteArray): ByteArray? {
        val generation = SyncCipher.generationOf(data) ?: return null
        val key = readKeys[generation] ?: return null
        return SyncCipher.decrypt(key, generation, path, data)
    }
}
