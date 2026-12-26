package de.daywork.core.sync

import de.daywork.core.TempDir
import de.daywork.core.event.WorkStopped
import de.daywork.core.model.EntityId
import de.daywork.core.store.AtomicFile
import de.daywork.core.store.FileEventStore
import de.daywork.core.store.LocalDevice
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.io.files.Path

class FakeClock(var now: Instant = Instant.parse("2026-11-24T08:00:00Z")) : Clock {
    override fun now() = now
}

/** One local device: own folder, store and syncer against a shared [remote]. */
class Device(val remote: FakeRemoteFs, name: String, val clock: FakeClock = FakeClock(), guard: SyncGuard? = null) {
    val dir = TempDir()
    val zone = TimeZone.of("Europe/Berlin")
    val info = LocalDevice.loadOrCreate(dir.path, name, "test")
    val store = FileEventStore(dir.path, info.id, zone)
    val syncer = Syncer(dir.path, info, remote, clock, store, guard)
    val eventsDir = "devices/${info.id.value}/events"

    fun append(at: String) = store.append(WorkStopped(EntityId.random(), Instant.parse(at)), Instant.parse(at))

    fun localText(rel: String) = AtomicFile.readOrNull(Path(dir.path, rel))?.decodeToString()
}
