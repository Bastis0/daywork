package de.daywork.core.store

import de.daywork.core.event.WorkStarted
import de.daywork.core.event.WorkStopped
import de.daywork.core.model.DeviceId
import de.daywork.core.model.EntityId
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlinx.io.readString
import kotlinx.io.writeString

class FileEventStoreTest {
    private val fs = SystemFileSystem
    private val root = Path(SystemTemporaryDirectory, "daywork-test-" + Random.nextLong().toULong().toString(16))
    private val zone = TimeZone.of("Europe/Berlin")
    private val pixel = DeviceId("Pixel-8_a3f2")
    private val laptop = DeviceId("Laptop_0b1c")
    private val section = EntityId("00000000-0000-4000-8000-000000000001")

    init {
        fs.createDirectories(root)
    }

    @AfterTest
    fun cleanUp() = deleteRecursively(root)

    private fun deleteRecursively(p: Path) {
        if (fs.metadataOrNull(p)?.isDirectory == true) fs.list(p).forEach { deleteRecursively(it) }
        fs.delete(p, mustExist = false)
    }

    private fun store(device: DeviceId = pixel) = FileEventStore(root, device, zone)
    private fun at(s: String) = Instant.parse(s)
    private fun read(p: Path) = fs.source(p).buffered().use { it.readString() }
    private fun write(p: Path, text: String) {
        fs.createDirectories(p.parent!!)
        fs.sink(p).buffered().use { it.writeString(text) }
    }
    private fun dayFile(device: DeviceId, date: String) = Path(root, "devices", device.value, "events", "$date.jsonl")

    private fun allFiles(p: Path): List<Path> =
        if (fs.metadataOrNull(p)?.isDirectory == true) fs.list(p).flatMap { allFiles(it) } else listOf(p)

    @Test
    fun appendAssignsIncreasingSeq() {
        val s = store()
        val seqs = (1..3).map { s.append(WorkStopped(section, at("2026-11-24T07:02:00Z")), at("2026-11-24T07:02:00Z")).seq }
        assertEquals(listOf(1L, 2L, 3L), seqs)
    }

    @Test
    fun appendWritesDailyFileInDeviceFolder() {
        store().append(WorkStarted(section, at("2026-11-24T07:02:00Z"), null), at("2026-11-24T07:02:00Z"))
        val file = dayFile(pixel, "2026-11-24")
        assertTrue(fs.exists(file), "missing $file")
        assertEquals(1, read(file).lines().count { it.isNotBlank() })
    }

    @Test
    fun appendUsesLocalDateOfZone() {
        // 23:30 UTC on 24.11. is 00:30 on 25.11. in Berlin
        store().append(WorkStopped(section, at("2026-11-24T23:30:00Z")), at("2026-11-24T23:30:00Z"))
        assertTrue(fs.exists(dayFile(pixel, "2026-11-25")))
    }

    @Test
    fun reopenedStoreContinuesSeq() {
        val s = store()
        repeat(3) { s.append(WorkStopped(section, at("2026-11-24T07:02:00Z")), at("2026-11-2${it + 4}T07:02:00Z")) }
        val next = store().append(WorkStopped(section, at("2026-11-24T07:02:00Z")), at("2026-11-23T07:02:00Z"))
        assertEquals(4L, next.seq)
    }

    @Test
    fun loadMergesAllDevicesSorted() {
        val a = store(pixel)
        val b = store(laptop)
        val e1 = a.append(WorkStopped(section, at("2026-11-24T08:00:00Z")), at("2026-11-24T08:00:00Z"))
        val e3 = a.append(WorkStopped(section, at("2026-11-24T09:00:00Z")), at("2026-11-24T09:00:00Z"))
        val e2 = b.append(WorkStopped(section, at("2026-11-24T08:30:00Z")), at("2026-11-24T08:30:00Z"))
        val e0 = b.append(WorkStopped(section, at("2026-11-23T08:30:00Z")), at("2026-11-23T08:30:00Z"))
        val result = store().load()
        assertEquals(listOf(e0, e1, e2, e3), result.events)
        assertTrue(result.problems.isEmpty())
    }

    @Test
    fun loadDeduplicatesById() {
        val e = store().append(WorkStopped(section, at("2026-11-24T08:00:00Z")), at("2026-11-24T08:00:00Z"))
        write(dayFile(laptop, "2026-11-24"), read(dayFile(pixel, "2026-11-24")))
        assertEquals(listOf(e), store().load().events)
    }

    @Test
    fun skipsCorruptLineAndReportsIt() {
        val s = store()
        s.append(WorkStopped(section, at("2026-11-24T08:00:00Z")), at("2026-11-24T08:00:00Z"))
        s.append(WorkStopped(section, at("2026-11-24T09:00:00Z")), at("2026-11-24T09:00:00Z"))
        val file = dayFile(pixel, "2026-11-24")
        val (first, second) = read(file).lines().filter { it.isNotBlank() }
        write(file, "$first\n{\"type\":\"work.sto\n$second\n")
        val result = store().load()
        assertEquals(2, result.events.size)
        assertEquals(1, result.problems.size)
        assertEquals(2, result.problems.single().line)
        assertTrue(result.problems.single().file.endsWith("2026-11-24.jsonl"))
    }

    @Test
    fun appendKeepsCorruptLineUntouched() {
        val s = store()
        s.append(WorkStopped(section, at("2026-11-24T08:00:00Z")), at("2026-11-24T08:00:00Z"))
        val file = dayFile(pixel, "2026-11-24")
        write(file, read(file) + "{\"type\":\"work.sto\n")
        store().append(WorkStopped(section, at("2026-11-24T09:00:00Z")), at("2026-11-24T09:00:00Z"))
        assertTrue(read(file).contains("{\"type\":\"work.sto\n"))
        assertEquals(2, store().load().events.size)
    }

    @Test
    fun noTmpFileLeftAfterAppend() {
        store().append(WorkStopped(section, at("2026-11-24T08:00:00Z")), at("2026-11-24T08:00:00Z"))
        assertFalse(allFiles(root).any { it.name.endsWith(".tmp") })
    }

    @Test
    fun emptyRootLoadsNothing() {
        val result = store().load()
        assertTrue(result.events.isEmpty())
        assertTrue(result.problems.isEmpty())
    }
    @Test
    fun invalidButParsableLineIsReported() {
        val file = dayFile(laptop, "2026-11-24")
        val good = de.daywork.core.event.EventCodec.encodeLine(
            de.daywork.core.event.Event(EntityId.random(), laptop, 1, at("2026-11-24T08:00:00Z"), 60,
                de.daywork.core.event.ScheduleSet(kotlinx.datetime.LocalDate(2027, 1, 1), listOf(360, 360, 360, 360, 360, 0, 0), de.daywork.core.model.State.NW)),
        )
        write(file, good.replace("[360,360,360,360,360,0,0]", "[360]") + "\n")
        val result = store().load()
        assertTrue(result.events.isEmpty())
        assertEquals(1, result.problems.size)
    }

    @Test
    fun offsetIsStoredFromZone() {
        val s = store()
        assertEquals(120, s.append(WorkStopped(section, at("2026-07-01T10:00:00Z")), at("2026-07-01T10:00:00Z")).offsetMinutes)
        assertEquals(60, s.append(WorkStopped(section, at("2026-12-01T10:00:00Z")), at("2026-12-01T10:00:00Z")).offsetMinutes)
    }

    @Test
    fun newerSchemaVersionIsReported() {
        store().append(WorkStopped(section, at("2026-11-24T08:00:00Z")), at("2026-11-24T08:00:00Z"))
        val file = dayFile(pixel, "2026-11-24")
        write(file, read(file) + read(file).replace("\"v\":1", "\"v\":${de.daywork.core.event.Event.SCHEMA + 1}"))
        val result = store().load()
        assertEquals(1, result.events.size)
        assertTrue(result.problems.single().message.contains("newer app version"), result.problems.single().message)
    }

    @Test
    fun appendAllIsOneWrite() {
        val s = store()
        val t = at("2026-11-24T07:02:00Z")
        s.append(WorkStopped(section, t), t)
        val events = s.appendAll(List(3) { WorkStopped(EntityId("e$it"), t) }, t, "import-2026-11-24-080200.jsonl")
        assertEquals(listOf(2L, 3L, 4L), events.map { it.seq })
        assertEquals(5L, s.append(WorkStopped(section, t), t).seq)
        assertEquals(3, read(dayFile(pixel, "import-2026-11-24-080200")).trim().lines().size)
        assertEquals(2, read(dayFile(pixel, "2026-11-24")).trim().lines().size)
        val loaded = store().load()
        assertEquals((1L..5L).toList(), loaded.events.map { it.seq })
        assertTrue(loaded.problems.isEmpty())
        assertEquals(6L, store().append(WorkStopped(section, t), t).seq)
        // same name again: appended, nothing replaced
        s.appendAll(listOf(WorkStopped(section, t)), t, "import-2026-11-24-080200.jsonl")
        assertEquals(4, read(dayFile(pixel, "import-2026-11-24-080200")).trim().lines().size)
        assertEquals(emptyList(), s.appendAll(emptyList(), t, "import-x.jsonl"))
        assertFalse(fs.exists(dayFile(pixel, "import-x")))
    }

    @Test
    fun appendAllFailureWritesNothing() {
        val s = store()
        val t = at("2026-11-24T07:02:00Z")
        s.append(WorkStopped(section, t), t)
        fs.createDirectories(Path(root, "devices", pixel.value, "events", "2026-11-24.jsonl.tmp", "blocker"))
        kotlin.test.assertFails { s.appendAll(List(3) { WorkStopped(EntityId("e$it"), t) }, t) }
        deleteRecursively(Path(root, "devices", pixel.value, "events", "2026-11-24.jsonl.tmp"))
        assertEquals(1, s.load().events.size)
        assertEquals(2L, s.append(WorkStopped(section, t), t).seq)
    }

    @Test
    fun unsafeFileNameIsRejected() {
        val t = at("2026-11-24T07:02:00Z")
        for (n in listOf("../x.jsonl", "a/b.jsonl", "import.txt")) {
            kotlin.test.assertFailsWith<IllegalArgumentException> { store().appendAll(listOf(WorkStopped(section, t)), t, n) }
        }
    }
}
