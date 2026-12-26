package de.daywork.core.store

import de.daywork.core.event.Event
import de.daywork.core.event.EventCodec
import de.daywork.core.event.Payload
import de.daywork.core.model.DeviceId
import de.daywork.core.model.EntityId
import kotlin.jvm.Synchronized
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.offsetAt
import kotlinx.datetime.toLocalDateTime
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readString
import kotlinx.serialization.SerializationException

/**
 * Stores events as `<root>/devices/<device>/events/<YYYY-MM-DD>.jsonl`, one JSON line per event,
 * the same layout the share uses. The date is the local date of the event in [zone]. Large batches (imports) get their
 * own `*.jsonl` file so that the day file, uploaded on every action, stays small.
 *
 * A day file is rewritten completely into `<file>.tmp`, synced to disk and then renamed over the
 * old file, so a crash leaves either the old or the new file, never a half-written one.
 */
class FileEventStore(
    private val root: Path,
    override val device: DeviceId,
    private val zone: TimeZone,
) : EventStore {
    private val fs = SystemFileSystem
    private val ownDir = eventsDir(device.value)
    private var lastSeq: Long = readFolder(ownDir).events.maxOfOrNull { it.seq } ?: 0

    /** Synchronized: two callers in one process (UI, notification action) must not overwrite each other. */
    @Synchronized
    override fun appendAll(payloads: List<Payload>, at: Instant, file: String?): List<Event> {
        if (payloads.isEmpty()) return emptyList()
        val name = file ?: "${at.toLocalDateTime(zone).date}.jsonl"
        require(FILE_NAME.matches(name)) { "Bad event file name: $name" }
        val offset = zone.offsetAt(at).totalSeconds / 60
        val events = payloads.mapIndexed { i, p -> Event(EntityId.random(), device, lastSeq + 1 + i, at, offset, p) }
        val path = Path(ownDir, name)
        val old = if (fs.exists(path)) readText(path) else ""
        val separator = if (old.isEmpty() || old.endsWith('\n')) "" else "\n"
        val text = buildString {
            append(old).append(separator)
            events.forEach { append(EventCodec.encodeLine(it)).append('\n') }
        }
        AtomicFile.write(path, text.encodeToByteArray())
        lastSeq = events.last().seq
        return events
    }

    /**
     * Adds [lines] that the own day file [fileName] lacks (from the share), under the same lock as
     * [append], so no concurrently appended event is overwritten. Returns the new file content.
     */
    @Synchronized
    fun mergeOwnFile(fileName: String, lines: List<String>): ByteArray {
        val file = Path(ownDir, fileName)
        val current = AtomicFile.readOrNull(file) ?: ByteArray(0)
        val merged = Lines.union(Lines.of(current), lines)
        if (!merged.contentEquals(current)) AtomicFile.write(file, merged)
        lastSeq = maxOf(lastSeq, readFolder(ownDir).events.filter { it.device == device }.maxOfOrNull { it.seq } ?: 0)
        return merged
    }

    @Synchronized
    override fun load(): LoadResult {
        val devicesDir = Path(root, "devices")
        val parts = if (fs.metadataOrNull(devicesDir)?.isDirectory == true) {
            fs.list(devicesDir).map { readFolder(Path(it, "events")) }
        } else {
            emptyList()
        }
        val events = parts.flatMap { it.events }
            .distinctBy { it.id }
            .sortedWith(compareBy<Event> { it.at }.thenBy { it.device.value }.thenBy { it.seq })
        return LoadResult(events, parts.flatMap { it.problems })
    }

    private companion object {
        val FILE_NAME = Regex("""[A-Za-z0-9-]+\.jsonl""")
    }

    private fun eventsDir(deviceName: String) = Path(root, "devices", deviceName, "events")

    private fun readFolder(dir: Path): LoadResult {
        if (fs.metadataOrNull(dir)?.isDirectory != true) return LoadResult(emptyList(), emptyList())
        val events = mutableListOf<Event>()
        val problems = mutableListOf<LoadProblem>()
        for (file in fs.list(dir).filter { it.name.endsWith(".jsonl") }.sortedBy { it.name }) {
            readText(file).lines().forEachIndexed { index, line ->
                if (line.isBlank()) return@forEachIndexed
                try {
                    events += EventCodec.decodeLine(line)
                } catch (e: SerializationException) {
                    problems += LoadProblem(file.toString(), index + 1, e.message ?: "unreadable line")
                } catch (e: IllegalArgumentException) {
                    problems += LoadProblem(file.toString(), index + 1, e.message ?: "unreadable line")
                }
            }
        }
        return LoadResult(events, problems)
    }

    private fun readText(file: Path): String = fs.source(file).buffered().use { it.readString() }
}

/** Forces the file's content to the storage device before it is renamed into place. */
internal expect fun syncToDisk(path: Path)

/** Renames [from] over [to] in one step. */
internal expect fun replaceFile(from: Path, to: Path)

/** Forces a folder's entries (a rename) to the storage device; best effort where the platform cannot. */
internal expect fun syncDirToDisk(dir: Path)
