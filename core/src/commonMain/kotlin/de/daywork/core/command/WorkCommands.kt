package de.daywork.core.command

import de.daywork.core.event.ConflictResolved
import de.daywork.core.event.Payload
import de.daywork.core.event.Resolution
import de.daywork.core.event.TaskTimerStarted
import de.daywork.core.event.TaskTimerStopped
import de.daywork.core.event.WorkCorrected
import de.daywork.core.event.WorkStarted
import de.daywork.core.event.WorkStopped
import de.daywork.core.event.WorkVoided
import de.daywork.core.model.EntityId
import de.daywork.core.model.Place
import de.daywork.core.projection.Conflict
import de.daywork.core.projection.Projection
import kotlin.time.Instant

/**
 * Pure functions that only propose payloads; the caller appends them to the store.
 * Start and stop are separate, idempotent actions (safe against double taps and two devices).
 */
object WorkCommands {
    /** Empty if work is already running. */
    fun start(p: Projection, now: Instant, place: Place?): List<Payload> =
        if (p.runningSection != null) emptyList() else listOf(WorkStarted(EntityId.random(), now, place))

    /** Empty if nothing runs. Stops every running section and a running timer of a work quest. */
    fun stop(p: Projection, now: Instant): List<Payload> {
        val running = p.sections.filter { it.end == null }
        if (running.isEmpty()) return emptyList()
        return running.map { WorkStopped(it.id, now) } + stopWorkTimer(p, now)
    }

    /**
     * Starts a task timer. Stops another running timer first (only one at a time). Starts work too
     * if the quest counts as work and no work is running.
     */
    fun startTimer(p: Projection, task: EntityId, quest: EntityId?, now: Instant, place: Place?): List<Payload> {
        val result = mutableListOf<Payload>()
        p.runningTimer?.let { result += TaskTimerStopped(it.id, now) }
        if (quest != null && quest in p.workQuests && p.runningSection == null) {
            result += WorkStarted(EntityId.random(), now, place)
        }
        result += TaskTimerStarted(EntityId.random(), task, quest, now)
        return result
    }

    /** Empty if no timer runs. Work keeps running. */
    fun stopTimer(p: Projection, now: Instant): List<Payload> =
        p.runningTimer?.let { listOf(TaskTimerStopped(it.id, now)) } ?: emptyList()

    /**
     * Sets the end of forgotten running work as a correction (kept in history, marked as edited).
     * A running work-quest timer ends at the same time. Empty if nothing runs.
     * @throws IllegalArgumentException if [end] is not after the start or lies after [now].
     */
    fun finishForgotten(p: Projection, end: Instant, now: Instant): List<Payload> {
        val running = p.sections.filter { it.end == null }
        if (running.isEmpty()) return emptyList()
        require(end <= now) { "End $end must not be in the future (now $now)" }
        running.forEach { require(end > it.start) { "End $end must be after start ${it.start}" } }
        return running.map { WorkCorrected(it.id, end = end, base = it.history.last().id, known = knownCorrections(it)) } +
            stopWorkTimer(p, end)
    }

    /**
     * Corrects fields of a section; records which state it builds on ([WorkCorrected.base]).
     * @throws IllegalArgumentException for an unknown section or if the end would not be after the start.
     */
    fun correct(
        p: Projection,
        section: EntityId,
        start: Instant? = null,
        end: Instant? = null,
        place: Place? = null,
        clearPlace: Boolean = false,
    ): List<Payload> {
        val s = requireNotNull(p.sections.firstOrNull { it.id == section }) { "Unknown section $section" }
        val newStart = start ?: s.start
        val newEnd = end ?: s.end
        require(newEnd == null || newEnd > newStart) { "End $newEnd must be after start $newStart" }
        return listOf(WorkCorrected(section, start, end, place, clearPlace, base = s.history.last().id, known = knownCorrections(s)))
    }

    /**
     * A finished section in the past ("Arbeit nachtragen"). Overlaps are allowed; the projector flags them as conflict.
     * @throws IllegalArgumentException if [end] is not after [start] or lies after [now].
     */
    fun addPast(p: Projection, start: Instant, end: Instant, place: Place?, now: Instant): List<Payload> {
        require(end > start) { "End $end must be after start $start" }
        require(end <= now) { "End $end must not be in the future (now $now)" }
        val id = EntityId.random()
        return listOf(WorkStarted(id, start, place), WorkStopped(id, end))
    }

    /** Voids ("storniert") a section; it stays in the history. @throws IllegalArgumentException for an unknown section. */
    fun void(p: Projection, section: EntityId, reason: String): List<Payload> {
        require(p.sections.any { it.id == section }) { "Unknown section $section" }
        return listOf(WorkVoided(section, reason))
    }

    /**
     * The user's choice for an overlap conflict. For [Resolution.KEEP_FIRST] the section [keep] is listed first
     * (default: the earliest); the others follow by start.
     * @throws IllegalArgumentException if [conflict] is not open or [keep] is not part of it.
     */
    fun resolve(p: Projection, conflict: Conflict, resolution: Resolution, keep: EntityId? = null): List<Payload> {
        require(conflict in p.conflicts) { "Conflict is not open" }
        require(keep == null || keep in conflict.sections) { "Section $keep is not part of the conflict" }
        val sorted = p.sections.filter { it.id in conflict.sections }.sortedBy { it.start }.map { it.id }
        val ordered = if (keep != null) listOf(keep) + (sorted - keep) else sorted
        return listOf(ConflictResolved(ordered, resolution))
    }

    private fun knownCorrections(s: de.daywork.core.projection.Section) =
        s.history.filter { it.payload is WorkCorrected }.map { it.id }

    private fun stopWorkTimer(p: Projection, at: Instant): List<Payload> {
        val timer = p.runningTimer ?: return emptyList()
        return if (timer.quest != null && timer.quest in p.workQuests) listOf(TaskTimerStopped(timer.id, at)) else emptyList()
    }
}
