package de.daywork.app

import de.daywork.core.sync.PutResult
import de.daywork.core.sync.RemoteEntry
import de.daywork.core.sync.RemoteException
import de.daywork.core.sync.RemoteFs
import kotlinx.coroutines.delay

/** In-memory WebDAV share for tests. ETags are counters; can simulate going offline after n calls. */
class FakeRemoteFs(var offlineAfter: Int? = null, var delayMillis: Long = 0, var failWith: RemoteException? = null) : RemoteFs, AutoCloseable {
    /** Set when [close] was called while a call was in flight (the real HTTP client would cancel it). */
    var closedWhileBusy = false
    private var busy = 0
    /** Next call throws a CancellationException as a closed Ktor client does. */
    var cancelNext = false

    override fun close() { if (busy > 0) closedWhileBusy = true }

    val files = linkedMapOf<String, Pair<ByteArray, String>>()
    val dirs = linkedSetOf("")
    val calls = mutableListOf<String>()
    private var etagCounter = 0

    private suspend fun call(name: String) {
        if (cancelNext) { cancelNext = false; throw kotlin.coroutines.cancellation.CancellationException("client closed (fake)") }
        busy++
        try { if (delayMillis > 0) delay(delayMillis) } finally { busy-- }
        failWith?.let { throw it }
        offlineAfter?.let { if (calls.size >= it) throw RemoteException("offline (fake)", offline = true) }
        calls += name
    }

    private fun parent(path: String) = path.substringBeforeLast('/', "")

    /** Changes a file as another party would (new etag). */
    fun tamper(path: String, bytes: ByteArray) {
        files[path] = bytes to "t${++etagCounter}"
    }

    fun text(path: String) = files[path]?.first?.decodeToString()

    override suspend fun list(dir: String): List<RemoteEntry>? {
        call("LIST $dir")
        if (dir !in dirs) return null
        val subDirs = dirs.filter { it.isNotEmpty() && parent(it) == dir }.map { RemoteEntry(it.substringAfterLast('/'), true, null) }
        val own = files.filter { parent(it.key) == dir }.map { RemoteEntry(it.key.substringAfterLast('/'), false, it.value.second) }
        return subDirs + own
    }

    override suspend fun get(path: String): Pair<ByteArray, String?>? {
        call("GET $path")
        return files[path]?.let { it.first to it.second }
    }

    override suspend fun put(path: String, bytes: ByteArray, ifMatch: String?): PutResult {
        call("PUT $path")
        require(parent(path) in dirs) { "parent missing for $path" }
        val existing = files[path]
        if (ifMatch == null && existing != null) return PutResult.PreconditionFailed
        if (ifMatch != null && existing?.second != ifMatch) return PutResult.PreconditionFailed
        val etag = "e${++etagCounter}"
        files[path] = bytes to etag
        return PutResult.Ok(etag)
    }

    override suspend fun mkdirs(dir: String) {
        call("MKDIRS $dir")
        var p = ""
        for (part in dir.split('/')) {
            p = if (p.isEmpty()) part else "$p/$part"
            dirs += p
        }
    }
}
