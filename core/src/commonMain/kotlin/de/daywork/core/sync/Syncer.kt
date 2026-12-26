package de.daywork.core.sync

import de.daywork.core.store.AtomicFile
import de.daywork.core.store.DeviceInfo
import de.daywork.core.store.FileEventStore
import de.daywork.core.store.Lines
import de.daywork.core.store.LocalDevice
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

/**
 * One sync run between the local folder [root] and the share: upload this device's changed files,
 * download other devices' changed files. Never deletes or shortens a file; this device writes on the
 * share only below `devices/<own id>/`. Progress is saved after every file, so an interrupted run
 * resumes where it stopped.
 */
class Syncer(
    private val root: Path,
    private val device: DeviceInfo,
    private val remote: RemoteFs,
    private val clock: Clock,
    /** Owns this device's local files; merges into them under its lock. */
    private val store: FileEventStore,
    /** Decides how each run reaches the share (encryption); null: plaintext through [remote] as before. */
    private val guard: SyncGuard? = null,
) {
    private val stateStore = SyncStateStore(root)
    private val mutex = Mutex()
    private val ownDir = "devices/${device.id.value}"
    private val ownEvents = "$ownDir/events"

    private class Run(var state: SyncState, var remote: RemoteFs) {
        /** Key generation of this run; null: plaintext. */
        var generation: String? = null
        var uploaded = 0
        var downloaded = 0
        val problems = mutableListOf<SyncProblem>()
        val notCarried = mutableSetOf<String>()
    }

    fun lastSuccess(): Instant? = stateStore.load().lastSuccess

    suspend fun sync(): SyncReport = run(download = true)

    /** Only this device's files (after an action: the others were fetched just before). */
    suspend fun upload(): SyncReport = run(download = false)

    private suspend fun run(download: Boolean): SyncReport = mutex.withLock {
        val run = Run(stateStore.load(), remote)
        try {
            if (guard != null) {
                when (val g = guard.prepare(remote)) {
                    is Guarded.Stop -> return@withLock SyncReport(0, 0, offline = false, listOf(SyncProblem.Protection(g.reason)), finishedAt = null)
                    is Guarded.Go -> {
                        run.remote = g.remote
                        run.generation = g.generation
                        followGeneration(run, g.generation)
                    }
                }
            }
            coroutineScope {
                // The device list does not depend on the upload: fetch both in the same round trip.
                val moving = download && run.state.carryOver
                val devices = if (download && !moving) async { run.remote.list("devices") } else null
                uploadOwn(run)
                if (moving) {
                    carryOthers(run)
                    downloadOthers(run, run.remote.list("devices"))
                } else devices?.let { downloadOthers(run, it.await()) }
                // The download recorded them: they still have to be carried.
                if (run.notCarried.isNotEmpty()) save(run, run.state.copy(files = run.state.files - run.notCarried, dirs = emptyMap()))
                if (moving && run.notCarried.isEmpty() && run.problems.none { it is SyncProblem.Failed }) save(run, run.state.copy(carryOver = false))
            }
            if (run.state.rewriteFor != null) rewrite(run, ownOnly = !download)
            if (run.generation != null) reportPlainDevices(run)
            val now = clock.now()
            save(run, run.state.copy(lastSuccess = now))
            SyncReport(run.uploaded, run.downloaded, offline = false, run.problems, finishedAt = now)
        } catch (e: RemoteException) {
            if (!e.offline) run.problems += SyncProblem.Failed("", e.message ?: "sync failed", e.status)
            SyncReport(run.uploaded, run.downloaded, offline = e.offline, run.problems, finishedAt = null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Unexpected answer or local I/O problem: report, never crash the caller.
            run.problems += SyncProblem.Failed("", "${e::class.simpleName}: ${e.message}")
            SyncReport(run.uploaded, run.downloaded, offline = false, run.problems, finishedAt = null)
        }
    }

    private fun save(run: Run, state: SyncState) {
        run.state = state
        stateStore.save(state)
    }

    private fun record(run: Run, rel: String, etag: String?, bytes: ByteArray) =
        save(run, run.state.copy(files = run.state.files + (rel to FileState(etag, sha256Hex(bytes)))))

    /** Through [ReadableRemote.read] where the remote can tell an undecodable file from a missing one. */
    private suspend fun read(run: Run, rel: String): RemoteRead = when (val fs = run.remote) {
        is ReadableRemote -> fs.read(rel).also { if (it is RemoteRead.Content) notePlain(run, rel, it.plain) }
        else -> fs.get(rel)?.let { RemoteRead.Content(it.first, it.second, plain = true) } ?: RemoteRead.Missing
    }

    /** Every put on the sync path: a file this device wrote under the active generation is no longer plain on the share. */
    private suspend fun put(run: Run, rel: String, bytes: ByteArray, ifMatch: String?): PutResult =
        run.remote.put(rel, bytes, ifMatch).also { if (it is PutResult.Ok) notePlain(run, rel, plain = false) }

    private fun notePlain(run: Run, rel: String, plain: Boolean) {
        if (run.generation == null || (rel in run.state.plainPaths) == plain) return
        val paths = if (plain) run.state.plainPaths + rel else run.state.plainPaths - rel
        save(run, run.state.copy(plainPaths = paths))
    }

    /** Protection is on but the share holds this plaintext copy: it must be written again, never taken as synced. */
    private fun plainUnderProtection(run: Run, got: RemoteRead.Content?) = run.generation != null && got?.plain == true

    /** A file the rewrite has still to write in the new form: the normal upload leaves it to the rewrite's merge. */
    private fun rewritePending(run: Run, rel: String) = run.state.rewriteFor != null && rel !in run.state.rewritten

    /**
     * A new key generation (or switching off): every local file has to be written again in the new form. Under a new
     * generation the recorded ETags of other devices may cover ciphertext an older version could not read: forget them, so
     * that everything is fetched again. Those recorded since protection was in use (never by 1.4.x) move to
     * [SyncState.baseline]: the old key may be gone before they are fetched again.
     */
    private fun followGeneration(run: Run, generation: String?) {
        val s = run.state
        if (generation == s.seenGeneration) return
        val trusted = if (s.seenGeneration == null && s.rewriteFor == null) emptyMap() else
            s.files.filterKeys { !it.startsWith("$ownDir/") }.mapNotNull { (rel, f) -> f.etag?.let { rel to it } }.toMap()
        val kept = if (generation != null) s.copy(files = s.files.filterKeys { it.startsWith("$ownDir/") }, dirs = emptyMap()) else s
        save(run, kept.copy(baseline = s.baseline + trusted, seenGeneration = generation, rewriteFor = generation ?: PLAIN, rewritten = emptySet(), plainPaths = emptySet()))
    }

    private fun reportPlainDevices(run: Run) {
        run.state.plainPaths.filter { it.startsWith("devices/") }.map { it.split('/')[1] }.filter { it != device.id.value }
            .distinct().sorted().forEach { run.problems += SyncProblem.PlainDevice(it) }
    }

    private suspend fun uploadOwn(run: Run) {
        val listing = run.remote.list(ownEvents)
        val remoteEtags = listing?.filter { !it.isDir }?.associate { it.name to it.etag } ?: emptyMap()
        val localDir = Path(root, ownEvents)
        val names = if (SystemFileSystem.metadataOrNull(localDir)?.isDirectory == true) {
            SystemFileSystem.list(localDir).map { it.name }.filter { it.endsWith(".jsonl") }.sorted()
        } else {
            emptyList()
        }
        var dirsReady = listing != null   // folder exists on the share: no MKCOL round trips
        suspend fun ensureDirs() {
            if (!dirsReady) run.remote.mkdirs(ownEvents)
            dirsReady = true
        }
        for (name in names) {
            val rel = "$ownEvents/$name"
            if (rewritePending(run, rel)) continue
            val local = AtomicFile.readOrNull(Path(localDir, name)) ?: continue
            val known = run.state.files[rel]
            val remoteEtag = remoteEtags[name]
            val changedOnShare = remoteEtag != null && remoteEtag != known?.etag
            when {
                changedOnShare -> mergeOwn(run, rel, local)
                remoteEtag == null || known?.hash != sha256Hex(local) -> {
                    ensureDirs()
                    when (val r = put(run, rel, local, remoteEtag)) {
                        is PutResult.Ok -> { record(run, rel, r.etag, local); run.uploaded++ }
                        PutResult.PreconditionFailed -> mergeOwn(run, rel, local)
                    }
                }
            }
        }
        val info = LocalDevice.encode(device)
        val infoPath = "$ownDir/device.json"
        if (run.state.files[infoPath]?.hash != sha256Hex(info) && !rewritePending(run, infoPath)) {
            ensureDirs()
            var r = put(run, infoPath, info, run.state.files[infoPath]?.etag)
            if (r == PutResult.PreconditionFailed) {
                // Only over a copy this device can read; an undecodable one is left to the rewrite's ETag rule.
                val current = read(run, infoPath)
                if (current !is RemoteRead.Unreadable) r = put(run, infoPath, info, (current as? RemoteRead.Content)?.etag)
            }
            if (r is PutResult.Ok) { record(run, infoPath, r.etag, info); run.uploaded++ }
            else run.problems += SyncProblem.Failed(infoPath, "device.json could not be written")
        }
    }

    /**
     * After a move: takes the local copies of all other devices to the new target (a device that is no longer used has its
     * events only there). Existing files are never overwritten; lines they lack are added.
     */
    private suspend fun carryOthers(run: Run) {
        val devices = Path(root, "devices")
        if (SystemFileSystem.metadataOrNull(devices)?.isDirectory != true) return
        val others = SystemFileSystem.list(devices)
            .filter { it.name != device.id.value && isSafeName(it.name) && SystemFileSystem.metadataOrNull(it)?.isDirectory == true }.sortedBy { it.name }
        for (dir in others) {
            val rel = "devices/${dir.name}"
            val events = Path(dir, "events")
            val names = if (SystemFileSystem.metadataOrNull(events)?.isDirectory == true) {
                SystemFileSystem.list(events).map { it.name }.filter { it.endsWith(".jsonl") && isSafeName(it) }.sorted()
            } else emptyList()
            val files = names.map { "$rel/events/$it" } + "$rel/device.json"
            val open = files.filter { it !in run.state.files }   // the rest was carried before an interruption
            if (open.isEmpty()) continue
            run.remote.mkdirs("$rel/events")
            for (f in open) carry(run, f)
        }
    }

    private suspend fun carry(run: Run, rel: String) {
        val local = AtomicFile.readOrNull(Path(root, rel)) ?: return
        val r = put(run, rel, local, ifMatch = null)
        if (r is PutResult.Ok) {
            record(run, rel, r.etag, local)
            run.uploaded++
            return
        }
        if (!rel.endsWith(".jsonl")) return   // device.json: the one on the target counts
        val (there, etag) = when (val got = read(run, rel)) {
            RemoteRead.Missing -> ByteArray(0) to null
            is RemoteRead.Content -> got.bytes to got.etag
            is RemoteRead.Unreadable -> {
                run.notCarried += rel
                run.problems += SyncProblem.Unreadable(rel)
                return
            }
        }
        val complete = Lines.of(there).filter { Lines.isComplete(it) }
        val missing = Lines.of(local).filter { it !in complete.toSet() }
        if (missing.isEmpty()) return   // the download that follows takes what is new there
        when (put(run, rel, Lines.union(complete, missing), etag)) {
            is PutResult.Ok -> run.uploaded++
            PutResult.PreconditionFailed -> {
                run.notCarried += rel
                run.problems += SyncProblem.Failed(rel, "changed on the share again; retry next run")
            }
        }
    }

    private suspend fun downloadOthers(run: Run, listing: List<RemoteEntry>?) {
        val devices = listing ?: return
        devices.filter { !isSafeName(it.name) }.forEach { run.problems += SyncProblem.Failed("devices/${it.name}", "unsafe name skipped") }
        // Nextcloud changes a folder's ETag when anything below it changes: unchanged devices need no listing.
        val others = devices.filter { it.isDir && isSafeName(it.name) && it.name != device.id.value }
            .filter { it.etag == null || run.state.dirs["devices/${it.name}"] != it.etag }
        val folderEtags = others.associate { "devices/${it.name}" to it.etag }
        val otherDirs = others.map { "devices/${it.name}" }
        // All folder listings at once (one round trip instead of two per device); downloads stay sequential
        // because they update the sync state.
        val listings = coroutineScope {
            otherDirs.map { dir -> Triple(dir, async { run.remote.list(dir) }, async { run.remote.list("$dir/events") }) }
                .map { (dir, entries, events) -> Triple(dir, entries.await(), events.await()) }
        }
        for ((dir, entries, events) in listings) {
            if (entries == null) continue
            var complete = true
            entries.firstOrNull { it.name == "device.json" && !it.isDir }?.let { complete = download(run, "$dir/device.json", it.etag, merge = false) }
            for (f in events.orEmpty().filter { !it.isDir && isSafeName(it.name) && it.name.endsWith(".jsonl") }) {
                if (!download(run, "$dir/events/${f.name}", f.etag, merge = true)) complete = false
            }
            // A folder with an undecodable file is listed again next run, so that the file is tried again.
            if (complete) folderEtags[dir]?.let { save(run, run.state.copy(dirs = run.state.dirs + (dir to it))) }
        }
    }

    /**
     * Mirrors another device's file. Event files are never shortened: lines the local copy has but the
     * share lacks stay and are reported. False if the share's copy could not be decoded (not recorded, tried again).
     */
    private suspend fun download(run: Run, rel: String, etag: String?, merge: Boolean): Boolean {
        // Names come from the server: never let them leave <root>/devices/.
        require(rel.split('/').all { isSafeName(it) } && rel.startsWith("devices/")) { "Unsafe remote path" }
        val known = run.state.files[rel]
        if (etag != null && known?.etag == etag) return true
        val (bytes, newEtag) = when (val got = read(run, rel)) {
            RemoteRead.Missing -> return true
            is RemoteRead.Content -> got.bytes to got.etag
            is RemoteRead.Unreadable -> {
                run.problems += SyncProblem.Unreadable(rel)
                return false
            }
        }
        val path = Path(root, rel)
        val local = AtomicFile.readOrNull(path)
        var result = bytes
        if (merge) {
            val (complete, damaged) = Lines.of(bytes).partition { Lines.isComplete(it) }
            if (damaged.isNotEmpty()) run.problems += SyncProblem.DamagedRemoteLines(rel, damaged.size)
            val localLines = local?.let { Lines.of(it) }.orEmpty()
            val missing = localLines.toSet() - complete.toSet()
            if (missing.isNotEmpty()) run.problems += SyncProblem.RemoteLostLines(rel, missing.size)
            if (damaged.isNotEmpty() || missing.isNotEmpty()) result = Lines.union(complete, localLines)
        }
        if (local == null || !result.contentEquals(local)) {
            AtomicFile.write(path, result)
            if (merge) run.downloaded++   // event files only: they change the projection
        }
        record(run, rel, newEtag ?: etag, result)
        return true
    }

    /**
     * The share's copy of an own file differs from what this device last uploaded. Lines on the share
     * that this device lacks (another installation with the same id) are merged in under the store's
     * lock and reported; a share copy that merely lags behind (lost PUT answer, missing ETag, lost
     * state) or is cut off is silently completed. Never shortens anything.
     */
    private suspend fun mergeOwn(run: Run, rel: String, local: ByteArray) {
        val got = when (val r = read(run, rel)) {
            RemoteRead.Missing -> null
            is RemoteRead.Content -> r
            is RemoteRead.Unreadable -> {
                run.problems += SyncProblem.Unreadable(rel)
                return
            }
        }
        val remoteBytes = got?.bytes ?: ByteArray(0)
        val remoteEtag = got?.etag
        val (complete, damaged) = Lines.of(remoteBytes).partition { Lines.isComplete(it) }
        val foreign = complete.filter { it !in Lines.of(local).toSet() }
        val merged = if (foreign.isNotEmpty()) {
            run.problems += SyncProblem.OwnFileChangedRemotely(rel)
            store.mergeOwnFile(rel.substringAfterLast('/'), foreign)
        } else {
            AtomicFile.readOrNull(Path(root, rel)) ?: local
        }
        if (damaged.isEmpty() && merged.contentEquals(remoteBytes) && !plainUnderProtection(run, got)) {
            record(run, rel, remoteEtag, merged)
            return
        }
        if (got == null) run.remote.mkdirs(ownEvents)
        when (val r = put(run, rel, merged, remoteEtag)) {
            is PutResult.Ok -> { record(run, rel, r.etag, merged); run.uploaded++ }
            PutResult.PreconditionFailed -> run.problems += SyncProblem.Failed(rel, "changed on the share again; retry next run")
        }
    }

    /**
     * Writes every local file below `devices/` again in the form of the current generation (spec "Ordner neu schreiben"),
     * own files first, then the copies of the other devices. Lines that only the share has are merged in first; nothing on
     * the share is shortened. Progress is saved per file. [ownOnly]: an upload-only run; the others follow with the next sync.
     */
    private suspend fun rewrite(run: Run, ownOnly: Boolean) {
        val own = localEventFiles(ownDir) + "$ownDir/device.json"
        val others = if (ownOnly) emptyList() else localOtherDevices().flatMap { dir ->
            listOfNotNull("$dir/device.json".takeIf { SystemFileSystem.exists(Path(root, it)) }) + localEventFiles(dir)
        }
        var complete = !ownOnly
        for (rel in own + others) {
            if (rel in run.state.rewritten) continue
            if (rewriteFile(run, rel)) {
                save(run, run.state.copy(rewritten = run.state.rewritten + rel))
                run.problems -= SyncProblem.Unreadable(rel)   // the download could not read it; now replaced
            } else {
                complete = false
                run.problems += SyncProblem.NotRewritten(rel)
            }
        }
        if (complete) {
            save(run, run.state.copy(rewriteFor = null, rewritten = emptySet()))
            guard?.rewriteFinished(run.state.seenGeneration)
        }
    }

    /** True when [rel] is on the share in the current form (or there is nothing that may be written). */
    private suspend fun rewriteFile(run: Run, rel: String): Boolean {
        repeat(2) {
            val (bytes, ifMatch) = when (val got = read(run, rel)) {
                RemoteRead.Missing -> {
                    val local = localToWrite(rel) ?: return true
                    run.remote.mkdirs(rel.substringBeforeLast('/'))
                    local to null
                }
                // Overwritten only if the local copy holds every complete line of exactly this version: it is what this
                // device last exchanged (or had exchanged before a new generation), or it is generated anyway.
                is RemoteRead.Unreadable -> {
                    val held = got.etag == run.state.files[rel]?.etag || got.etag == run.state.baseline[rel]
                    if (got.etag == null || !(held || rel == "$ownDir/device.json")) return false
                    (localToWrite(rel) ?: return true) to got.etag
                }
                is RemoteRead.Content -> merged(run, rel, got) to got.etag
            }
            val r = put(run, rel, bytes, ifMatch)
            if (r is PutResult.Ok) {
                record(run, rel, r.etag, bytes)
                run.uploaded++
                return true
            }
        }
        return false
    }

    /** The local content of [rel] for the share; null for a broken copy of another device's `device.json`. */
    private fun localToWrite(rel: String): ByteArray? {
        if (rel == "$ownDir/device.json") return LocalDevice.encode(device)
        val local = AtomicFile.readOrNull(Path(root, rel)) ?: return null
        val foreignInfo = rel.endsWith("/device.json")
        return local.takeUnless { foreignInfo && !Lines.isComplete(it.decodeToString()) }
    }

    /** What the rewrite puts over the share's readable [got]: never fewer lines than either side has. */
    private fun merged(run: Run, rel: String, got: RemoteRead.Content): ByteArray {
        val path = Path(root, rel)
        val local = AtomicFile.readOrNull(path)
        if (rel.endsWith("/device.json")) {
            if (rel == "$ownDir/device.json") return LocalDevice.encode(device)
            // The owner's version counts; a broken local mirror (1.4.x stored ciphertext there) is repaired.
            if (local == null || !local.contentEquals(got.bytes)) AtomicFile.write(path, got.bytes)
            return got.bytes
        }
        val (complete, damaged) = Lines.of(got.bytes).partition { Lines.isComplete(it) }
        if (damaged.isNotEmpty() && run.problems.none { it is SyncProblem.DamagedRemoteLines && it.path == rel }) {
            run.problems += SyncProblem.DamagedRemoteLines(rel, damaged.size)
        }
        val localLines = local?.let { Lines.of(it) }.orEmpty()
        if (rel.startsWith("$ownDir/")) {
            val foreign = complete.filter { it !in localLines.toSet() }
            if (foreign.isEmpty()) return local ?: ByteArray(0)
            run.problems += SyncProblem.OwnFileChangedRemotely(rel)
            return store.mergeOwnFile(rel.substringAfterLast('/'), foreign)
        }
        // Locally only complete lines (as the download); on the share every line stays, damaged ones included.
        val result = Lines.union(complete, localLines)
        if (local == null || !result.contentEquals(local)) {
            AtomicFile.write(path, result)
            run.downloaded++
        }
        return if (damaged.isEmpty()) result else Lines.union(Lines.of(got.bytes), localLines)
    }

    private fun localEventFiles(dir: String): List<String> {
        val events = Path(root, dir, "events")
        if (SystemFileSystem.metadataOrNull(events)?.isDirectory != true) return emptyList()
        return SystemFileSystem.list(events).map { it.name }.filter { it.endsWith(".jsonl") && isSafeName(it) }.sorted().map { "$dir/events/$it" }
    }

    private fun localOtherDevices(): List<String> {
        val devices = Path(root, "devices")
        if (SystemFileSystem.metadataOrNull(devices)?.isDirectory != true) return emptyList()
        return SystemFileSystem.list(devices)
            .filter { it.name != device.id.value && isSafeName(it.name) && SystemFileSystem.metadataOrNull(it)?.isDirectory == true }
            .map { "devices/${it.name}" }.sorted()
    }

    internal companion object {
        /** [SyncState.rewriteFor] when switching off. */
        private const val PLAIN = "plain"
        private val SAFE_NAME = Regex("""[A-Za-z0-9._-]+""")

        /** One path segment from the server: no "..", no separators, no control characters. */
        fun isSafeName(name: String) = name.length <= 128 && name != "." && ".." !in name && SAFE_NAME.matches(name)

    }
}
