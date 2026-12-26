package de.daywork.core.sync

import de.daywork.core.TempDir
import de.daywork.core.store.AtomicFile
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

class SyncStateTest {
    private val dir = TempDir()

    @AfterTest
    fun cleanUp() = dir.delete()

    @Test
    fun roundTrip() {
        val state = SyncState(mapOf("devices/A/events/x.jsonl" to FileState("e1", "h1")), Instant.parse("2026-11-24T08:00:00Z"))
        SyncStateStore(dir.path).save(state)
        assertEquals(state, SyncStateStore(dir.path).load())
    }

    @Test
    fun missingFileIsEmptyState() = assertEquals(SyncState(), SyncStateStore(dir.path).load())

    @Test
    fun corruptFileIsEmptyStateAndKeptAsBackup() {
        AtomicFile.write(Path(dir.path, "sync-state.json"), "{broken".encodeToByteArray())
        assertEquals(SyncState(), SyncStateStore(dir.path).load())
        assertTrue(SystemFileSystem.exists(Path(dir.path, "sync-state.json.bad")))
    }

    @Test
    fun sha256Known() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", sha256Hex("abc".encodeToByteArray()))
    }
}
