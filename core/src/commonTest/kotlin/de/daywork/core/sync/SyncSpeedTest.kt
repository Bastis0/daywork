package de.daywork.core.sync

import de.daywork.core.DayWorkCore
import de.daywork.core.command.WorkCommands
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone

class SyncSpeedTest {
    private val remote = FakeRemoteFs()
    private val a = Device(remote, "Desktop")
    private val b = Device(remote, "Phone")
    private val c = Device(remote, "Tablet")

    @AfterTest fun cleanup() = listOf(a, b, c).forEach { it.dir.delete() }

    private suspend fun prepare() {
        b.append("2026-11-24T08:00:00Z"); c.append("2026-11-24T08:01:00Z")
        b.syncer.sync(); c.syncer.sync(); a.syncer.sync()
    }

    @Test
    fun uploadDoesNotTouchOtherDevices() = runTest {
        prepare()
        a.append("2026-11-24T09:00:00Z")
        remote.calls.clear()
        val r = a.syncer.upload()
        assertEquals(1, r.uploaded)
        assertTrue(remote.calls.none { it == "LIST devices" || it.contains("Phone") || it.contains("Tablet") }, "${remote.calls}")
        assertTrue(remote.files.keys.any { it.startsWith("devices/${a.info.id.value}/events/") })
    }

    @Test
    fun otherDevicesAreListedInParallel() = runTest {
        prepare()
        remote.delayMillis = 1000
        val start = currentTime
        a.syncer.sync()
        // own events + devices list + one round for all device folders and their events (not 2 per device)
        assertTrue(currentTime - start <= 3000, "took ${currentTime - start} ms virtual: ${remote.calls.takeLast(8)}")
    }

    @Test
    fun actUploadsOnlyAfterExecuting() = runTest {
        prepare()
        val core = DayWorkCore(a.store, TimeZone.UTC, a.clock)
        remote.calls.clear()
        val local = core.actLocal(a.syncer) { p -> WorkCommands.start(p, Instant.parse("2026-11-24T09:00:00Z"), null) }
        assertTrue(local, "something to upload")
        assertTrue(core.projection.runningSection != null)
        val afterPreSync = remote.calls.size
        core.upload(a.syncer)
        val post = remote.calls.drop(afterPreSync)
        assertTrue(post.none { it == "LIST devices" }, "$post")
        assertTrue(post.any { it.startsWith("PUT") }, "$post")
    }

    @Test
    fun unchangedDeviceIsNotListed() = runTest {
        prepare()
        a.syncer.sync()
        remote.calls.clear()
        a.syncer.sync()
        assertEquals(listOf("LIST devices/${a.info.id.value}/events", "LIST devices"), remote.calls)
    }

    @Test
    fun changedDeviceIsFetched() = runTest {
        prepare()
        a.syncer.sync()
        b.append("2026-11-24T10:00:00Z"); b.syncer.sync()
        remote.calls.clear()
        val r = a.syncer.sync()
        assertEquals(1, r.downloaded)
        assertTrue(remote.calls.none { "Tablet" in it }, "${remote.calls}")
    }

    @Test
    fun missingFolderEtagFallsBackToListing() = runTest {
        remote.dirEtags = false
        prepare()
        a.syncer.sync()
        remote.calls.clear()
        a.syncer.sync()
        assertTrue(remote.calls.count { it.startsWith("LIST devices/") && "Phone" in it } == 2, "${remote.calls}")
    }

    @Test
    fun oldSyncStateWithoutDirsLoads() {
        val json = """{"files":{},"lastSuccess":null}"""
        de.daywork.core.store.AtomicFile.write(kotlinx.io.files.Path(a.dir.path, "sync-state.json"), json.encodeToByteArray())
        assertEquals(emptyMap<String, String>(), SyncStateStore(a.dir.path).load().dirs)
    }

    @Test
    fun idleSyncIsOneRoundTrip() = runTest {
        prepare()
        a.syncer.sync()
        remote.delayMillis = 1000
        val start = currentTime
        a.syncer.sync()
        assertEquals(1000L, currentTime - start)
    }

    @Test
    fun actionIsSavedEvenIfShareIsVerySlow() = runTest {
        prepare()
        val core = DayWorkCore(a.store, TimeZone.UTC, a.clock)
        remote.delayMillis = 20_000
        val start = currentTime
        core.actLocal(a.syncer) { p -> WorkCommands.start(p, Instant.parse("2026-11-24T09:00:00Z"), null) }
        assertTrue(currentTime - start <= DayWorkCore.PRE_SYNC_LIMIT_MS, "took ${currentTime - start} ms")
        assertTrue(core.projection.runningSection != null)
    }
}
