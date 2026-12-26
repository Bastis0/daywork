package de.daywork.app.ui

import de.daywork.app.TEST_CREDS
import de.daywork.core.event.Event
import de.daywork.core.event.EventCodec
import de.daywork.core.event.TaskChanged
import de.daywork.core.model.DeviceId
import de.daywork.core.model.EntityId
import de.daywork.core.projection.Task
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.runBlocking

/** Puts two concurrent title changes of [t] from two other devices on the fake share and syncs. */
object HintSeeder {
    fun concurrentTitles(f: UiFixture, t: Task, first: String, second: String) {
        val base = t.history.last().id
        val at = f.clock.now
        listOf("Other-A_0002" to first, "Other-B_0003" to second).forEachIndexed { i, (device, title) ->
            val e = Event(EntityId.random(), DeviceId(device), 1, at + (i + 1).minutes, 60, TaskChanged(t.id, title = title, base = base))
            runBlocking {
                f.remote.mkdirs("devices/$device/events")
                f.remote.put("devices/$device/events/2026-11-24.jsonl", (EventCodec.encodeLine(e) + "\n").encodeToByteArray(), null)
            }
        }
        f.clock.now = at + 5.minutes
        f.state.saveCredentials(TEST_CREDS)
        f.state.syncNow()
    }
}
