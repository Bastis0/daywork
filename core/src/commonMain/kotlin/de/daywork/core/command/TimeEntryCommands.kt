package de.daywork.core.command

import de.daywork.core.event.Payload
import de.daywork.core.event.TaskTimerStarted
import de.daywork.core.event.TaskTimerStopped
import de.daywork.core.event.TimerCorrected
import de.daywork.core.event.TimerRestored
import de.daywork.core.event.TimerVoided
import de.daywork.core.model.EntityId
import de.daywork.core.projection.Projection
import kotlin.time.Instant

/** Pure: time entries (timer sessions) of tasks. Never couples to work time (that is only the live timer, spec 5.3). */
object TimeEntryCommands {
    /** A finished entry in the past ("Zeit erfassen"). @throws IllegalArgumentException if end ≤ start or end > now. */
    fun add(p: Projection, task: EntityId, quest: EntityId?, start: Instant, end: Instant, now: Instant): List<Payload> {
        require(end > start) { "End $end must be after start $start" }
        require(end <= now) { "End $end must not be in the future (now $now)" }
        val id = EntityId.random()
        return listOf(TaskTimerStarted(id, task, quest, start), TaskTimerStopped(id, end))
    }

    /** @throws IllegalArgumentException for an unknown entry or if the end would not be after the start. */
    fun correct(
        p: Projection, timer: EntityId, task: EntityId? = null, quest: EntityId? = null, clearQuest: Boolean = false,
        start: Instant? = null, end: Instant? = null,
    ): List<Payload> {
        val t = requireNotNull(p.timers.firstOrNull { it.id == timer }) { "Unknown time entry $timer" }
        val newEnd = end ?: t.end
        require(newEnd == null || newEnd > (start ?: t.start)) { "End $newEnd must be after start ${start ?: t.start}" }
        return listOf(TimerCorrected(timer, task, quest, clearQuest, start, end))
    }

    fun void(p: Projection, timer: EntityId): List<Payload> {
        require(p.timers.any { it.id == timer }) { "Unknown time entry $timer" }
        return listOf(TimerVoided(timer))
    }

    fun restore(p: Projection, timer: EntityId): List<Payload> {
        require(p.voidedTimers.any { it.id == timer }) { "Time entry $timer is not deleted" }
        return listOf(TimerRestored(timer))
    }
}
