package de.daywork.app.platform

import de.daywork.core.command.DueReminder
import de.daywork.core.command.TaskReminders
import de.daywork.core.projection.Projection
import kotlin.time.Clock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.datetime.TimeZone

/**
 * Reminders that are due on this device, each once. [load] and [save] keep what was shown, so a restart does not repeat
 * them; one missed while the device slept, or brought late by a sync, is shown as long as its start is still ahead.
 */
class TaskReminderCenter(private val clock: Clock, load: () -> Set<String>, private val save: (Set<String>) -> Unit) {
    private var shown = load()
    private val _active = MutableStateFlow<List<DueReminder>>(emptyList())

    /** Shown until closed, done, changed or over. */
    val active: StateFlow<List<DueReminder>> = _active.asStateFlow()

    /** Returns the reminders that became due since the last call. */
    fun tick(p: Projection, zone: TimeZone): List<DueReminder> {
        val now = clock.now()
        val due = TaskReminders.open(p, now, zone, shown)
        if (due.isNotEmpty()) {
            shown = TaskReminders.prune(shown, now) + due.map { it.key }
            save(shown)
        }
        _active.update { list ->
            val still = list.filter { r ->
                val t = TaskReminders.find(p, r.task.task.id, r.task.task.date)?.task
                now < r.end && t != null && !t.done && t.time == r.task.task.time && t.date == r.task.task.date
            }
            (still + due).distinctBy { it.key }
        }
        return due
    }

    fun close(r: DueReminder) = _active.update { list -> list.filter { it.key != r.key } }
}
