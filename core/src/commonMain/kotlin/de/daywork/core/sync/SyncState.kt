package de.daywork.core.sync

import de.daywork.core.store.AtomicFile
import kotlin.time.Instant
import kotlinx.io.files.Path
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** [hash]: SHA-256 hex of the content at the last exchange; [etag]: the share's etag then. */
@Serializable
data class FileState(val etag: String?, val hash: String)

@Serializable
data class SyncState(
    /** Key: path relative to the sync root, e.g. `devices/Pixel-8_a3f2/events/2026-11-24.jsonl`. */
    val files: Map<String, FileState> = emptyMap(),
    val lastSuccess: Instant? = null,
    /** Folder ETag of each other device (`devices/<id>`) when it was last fetched completely; unchanged → skipped. */
    val dirs: Map<String, String> = emptyMap(),
    /** Moved to another target: the other devices' local copies still have to be taken there. */
    val carryOver: Boolean = false,
    /** Which target the etags belong to (a hash, no names); null in files of 1.0.x. */
    val target: String? = null,
    /** The key generation of the last guarded run (null: plaintext). */
    val seenGeneration: String? = null,
    /** Generation (or `"plain"`) every local file still has to be written in; null when nothing is left. */
    val rewriteFor: String? = null,
    /** Files already written in the form of [rewriteFor]. */
    val rewritten: Set<String> = emptySet(),
    /** Files last seen unencrypted on the share although protection is on (until read encrypted or written by this device). */
    val plainPaths: Set<String> = emptySet(),
    /**
     * Other devices' files (path to etag) of which the local copy holds every complete line of that version: kept when
     * [files] forgets them for a new generation, so that a version no key opens any more may still be replaced.
     */
    val baseline: Map<String, String> = emptyMap(),
)

/** `<root>/sync-state.json`. Losing it is safe: the next sync compares contents again and loses nothing. */
class SyncStateStore(root: Path) {
    private val file = Path(root, "sync-state.json")
    private val json = Json { ignoreUnknownKeys = true }

    fun load(): SyncState {
        val bytes = AtomicFile.readOrNull(file) ?: return SyncState()
        return try {
            json.decodeFromString(SyncState.serializer(), bytes.decodeToString())
        } catch (e: SerializationException) {
            AtomicFile.write(Path(file.parent!!, "sync-state.json.bad"), bytes)
            SyncState()
        } catch (e: IllegalArgumentException) {
            AtomicFile.write(Path(file.parent!!, "sync-state.json.bad"), bytes)
            SyncState()
        }
    }

    /** Forgets everything about the old target; the next sync uploads all devices' data to [target]. */
    fun startMove(target: String) = save(SyncState(carryOver = true, target = target))

    fun save(s: SyncState) = AtomicFile.write(file, json.encodeToString(SyncState.serializer(), s).encodeToByteArray())
}

expect fun sha256Hex(bytes: ByteArray): String
