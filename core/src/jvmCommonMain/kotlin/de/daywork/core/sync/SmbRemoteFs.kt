package de.daywork.core.sync

import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

actual fun smbRemoteFs(target: SmbTarget): RemoteFs = SmbRemoteFs(target.folder) { SmbjShare.open(target) }

/**
 * [RemoteFs] over SMB. The "ETag" of a file is its time and size; folders have none, so every run lists them. Files are
 * written beside the target first and renamed, so a lost connection never leaves half a file under its name.
 */
internal class SmbRemoteFs(folder: String, private val connect: () -> SmbShare) : RemoteFs, AutoCloseable {
    private val folder = folder.split('/', '\\').filter { it.isNotBlank() }.joinToString("/")
    private val lock = Mutex()
    @Volatile private var share: SmbShare? = null
    private val cleaned = mutableSetOf<String>()

    private fun path(rel: String) = listOf(folder, rel).filter { it.isNotEmpty() }.joinToString("/")

    private fun etag(f: SmbFile) = "${f.changed}-${f.size}"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * One call at a time; a session the server ended (timeout, restart) is opened again once. smbj blocks and cannot be
     * cancelled: a caller that gives up (limit before an action) goes on at once, the call itself ends in the background
     * and later calls wait for it, so that an old write never comes after a newer one.
     */
    private suspend fun <T> call(what: String, block: (SmbShare) -> T): T {
        val job = scope.async {
            lock.withLock {
                try {
                    try {
                        block(open())
                    } catch (e: SmbFailure) {
                        if (e.error != SmbError.SESSION_LOST && e.error != SmbError.OFFLINE || fresh || !isActive) throw e
                        drop()
                        block(open())
                    }
                } catch (e: SmbFailure) {
                    if (e.error == SmbError.SESSION_LOST || e.error == SmbError.OFFLINE) drop()
                    throw remote(what, e)
                }
            }
        }
        try {
            return job.await()
        } catch (e: CancellationException) {
            job.cancel()
            throw e
        }
    }

    /** The session was opened for this very call: trying again would only wait twice. */
    private var fresh = false

    @Volatile private var closed = false

    private fun open(): SmbShare {
        if (closed) throw SmbFailure(SmbError.OFFLINE, "closed")
        fresh = share == null
        share?.let { return it }
        val s = connect()
        share = s
        if (closed) {   // closed while connecting
            drop()
            throw SmbFailure(SmbError.OFFLINE, "closed")
        }
        return s
    }

    /** Closing a dead connection may wait for the server: never on the caller's time. */
    private fun drop() {
        val s = share ?: return
        share = null
        scope.launch { runCatching { s.close() } }
    }

    private fun remote(what: String, e: SmbFailure): RemoteException = when (e.error) {
        SmbError.AUTH -> RemoteException("$what: access denied", offline = false, cause = e, status = 401)
        SmbError.NO_SHARE -> RemoteException("$what: share not found", offline = false, cause = e, status = 404)
        SmbError.FULL -> RemoteException("$what: no space left on the share", offline = false, cause = e)
        SmbError.BUSY, SmbError.SESSION_LOST, SmbError.OFFLINE -> RemoteException("$what: ${e.message}", offline = true, cause = e)
        SmbError.NOT_FOUND, SmbError.EXISTS, SmbError.OTHER -> RemoteException("$what: ${e.message}", offline = false, cause = e)
    }

    private inline fun <T> orNull(block: () -> T): T? = try {
        block()
    } catch (e: SmbFailure) {
        if (e.error == SmbError.NOT_FOUND) null else throw e
    }

    override suspend fun list(dir: String): List<RemoteEntry>? = call("LIST $dir") { s ->
        orNull { s.list(path(dir)) }?.filter { !it.name.startsWith(".") }?.map { RemoteEntry(it.name, it.isDir, if (it.isDir) null else etag(it)) }
    }

    override suspend fun get(path: String): Pair<ByteArray, String?>? = call("GET $path") { s ->
        orNull { s.read(path(path)) }?.let { (bytes, f) -> bytes to etag(f) }
    }

    override suspend fun put(path: String, bytes: ByteArray, ifMatch: String?): PutResult = call("PUT $path") { s ->
        val target = path(path)
        val dir = target.substringBeforeLast('/', "")
        val tmp = listOf(dir, ".${target.substringAfterLast('/')}.${Random.nextInt().toUInt().toString(16).padStart(8, '0')}.tmp").filter { it.isNotEmpty() }.joinToString("/")
        s.create(tmp, bytes)
        try {
            clean(s, dir, tmp)
            val there = orNull { s.stat(target) }
            if (ifMatch != there?.let(::etag)) {
                runCatching { s.delete(tmp) }
                return@call PutResult.PreconditionFailed
            }
            s.rename(tmp, target, replace = ifMatch != null)
        } catch (e: SmbFailure) {
            val noDelete = runCatching { s.delete(tmp) }.exceptionOrNull().let { it is SmbFailure && it.error == SmbError.AUTH }
            if (e.error == SmbError.EXISTS) return@call PutResult.PreconditionFailed
            // Access was fine a moment ago: another device has the file open right now. If our own new file cannot be
            // deleted either, the rights are missing.
            throw if (e.error == SmbError.AUTH && !noDelete) SmbFailure(SmbError.BUSY, "file in use", e) else e
        }
        PutResult.Ok(etag(s.stat(target)))
    }

    /** Removes our own leftovers of interrupted writes, older than an hour by the server's clock; once per folder. */
    private fun clean(s: SmbShare, dir: String, justWritten: String) {
        if (!cleaned.add(dir)) return
        runCatching {
            val files = s.list(dir)
            val now = files.first { it.name == justWritten.substringAfterLast('/') }.changed
            for (f in files) if (!f.isDir && LEFTOVER.matches(f.name) && now - f.changed > HOUR) s.delete(if (dir.isEmpty()) f.name else "$dir/${f.name}")
        }
    }

    override suspend fun mkdirs(dir: String) = call("MKDIR $dir") { s ->
        val parts = path(dir).split('/').filter { it.isNotEmpty() }
        for (i in 1..parts.size) try {
            s.mkdir(parts.take(i).joinToString("/"))
        } catch (e: SmbFailure) {
            // Some servers refuse to create what exists (a read-only parent) instead of saying so.
            if (e.error != SmbError.EXISTS && !(e.error == SmbError.AUTH && orNull { s.stat(parts.take(i).joinToString("/")) }?.isDir == true)) throw e
        }
    }

    override fun close() {
        // Never waits for a running call: closing the connection ends it.
        closed = true
        drop()
    }

    private companion object {
        val LEFTOVER = Regex("""\..+\.[0-9a-f]{8}\.tmp""")
        const val HOUR = 36_000_000_000L
    }
}
