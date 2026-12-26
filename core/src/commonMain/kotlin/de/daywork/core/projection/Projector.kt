package de.daywork.core.projection

import de.daywork.core.event.AbsenceSet
import de.daywork.core.event.AbsenceVoided
import de.daywork.core.event.ConflictResolved
import de.daywork.core.event.Event
import de.daywork.core.event.Payload
import de.daywork.core.event.QuestCountsAsWork
import de.daywork.core.event.Resolution
import de.daywork.core.event.ScheduleSet
import de.daywork.core.event.TaskTimerStarted
import de.daywork.core.event.TaskTimerStopped
import de.daywork.core.event.TimerCorrected
import de.daywork.core.event.TimerRestored
import de.daywork.core.event.TimerVoided
import de.daywork.core.event.WorkCorrected
import de.daywork.core.event.WorkStarted
import de.daywork.core.event.WorkStopped
import de.daywork.core.event.WorkVoided
import de.daywork.core.model.EntityId
import kotlinx.datetime.LocalDate

/**
 * Builds the current state from the event log in one pass in event order. Pure function; nothing is
 * lost: every event stays in the history of its section.
 *
 * Events about a section or timer whose start is not known yet (device clocks differ) wait until the
 * start arrives. After a MERGE every member id points to the merged section, so later stops,
 * corrections and voids of any member apply to the merged section.
 */
object Projector {
    private val order = compareBy<Event> { it.at }.thenBy { it.device.value }.thenBy { it.seq }

    private class Work(var section: Section, var voided: Boolean = false)

    fun project(events: List<Event>): Projection {
        val absences = linkedMapOf<EntityId, Absence>()
        val voidedAbsences = linkedMapOf<EntityId, Absence>()
        val schedule = mutableMapOf<LocalDate, ScheduleRule>()
        val workQuests = linkedSetOf<EntityId>()
        val timers = linkedMapOf<EntityId, Timer>()
        val pendingTimerStops = mutableMapOf<EntityId, TaskTimerStopped>()
        val pendingTimer = mutableMapOf<EntityId, MutableList<Payload>>()
        val work = linkedMapOf<EntityId, Work>()          // by root id
        val alias = mutableMapOf<EntityId, EntityId>()     // member id → root id
        val pending = mutableMapOf<EntityId, MutableList<Event>>()
        val keptAsIs = mutableListOf<Set<EntityId>>()

        fun root(id: EntityId) = alias[id] ?: id

        fun apply(w: Work, e: Event) {
            var s = w.section.copy(history = w.section.history + e)
            when (val p = e.payload) {
                is WorkStopped -> if (s.end == null) s = s.copy(end = p.end)   // first stop wins
                is WorkCorrected -> s = s.copy(
                    start = p.start ?: s.start,
                    end = p.end ?: s.end,
                    place = if (p.clearPlace) null else p.place ?: s.place,
                    edited = true,
                )
                is WorkVoided -> w.voided = true
                else -> Unit
            }
            w.section = s
        }

        fun resolve(e: Event, p: ConflictResolved) {
            val involved = p.sections.map { root(it) }.distinct().mapNotNull { work[it] }.filter { !it.voided }
            when (p.resolution) {
                Resolution.KEEP_AS_IS -> keptAsIs += p.sections.map { root(it) }.toSet()
                Resolution.MERGE -> if (involved.size >= 2) {
                    val members = involved.sortedBy { it.section.start }
                    val first = members.first().section
                    val end = if (members.any { it.section.end == null }) null else members.maxOf { it.section.end!! }
                    members.drop(1).forEach { m ->
                        work.remove(m.section.id)
                        alias.entries.filter { it.value == m.section.id }.forEach { it.setValue(first.id) }
                        alias[m.section.id] = first.id
                    }
                    members.first().section = first.copy(
                        end = end,
                        edited = true,
                        history = (members.flatMap { it.section.history } + e).sortedWith(order),
                    )
                }
                // The user's choice is the first listed section.
                Resolution.KEEP_FIRST -> {
                    val keep = p.sections.firstOrNull()?.let { root(it) }
                    involved.filter { it.section.id != keep }.forEach {
                        it.voided = true
                        it.section = it.section.copy(history = it.section.history + e)
                    }
                }
            }
        }

        val sorted = events.sortedWith(order)
        for (e in sorted) {
            when (val p = e.payload) {
                is WorkStarted -> {
                    val known = work[root(p.section)]
                    if (known != null) {
                        apply(known, e)   // duplicate start: history only
                    } else {
                        val w = Work(Section(p.section, p.start, null, p.place, e.device, false, listOf(e)))
                        work[p.section] = w
                        pending.remove(p.section)?.forEach { apply(w, it) }
                    }
                }
                is WorkStopped -> work[root(p.section)]?.let { apply(it, e) } ?: pending.getOrPut(p.section) { mutableListOf() }.add(e)
                is WorkCorrected -> work[root(p.section)]?.let { apply(it, e) } ?: pending.getOrPut(p.section) { mutableListOf() }.add(e)
                is WorkVoided -> work[root(p.section)]?.let { apply(it, e) } ?: pending.getOrPut(p.section) { mutableListOf() }.add(e)
                is ConflictResolved -> resolve(e, p)
                is AbsenceSet -> {
                    absences[p.absence] = Absence(p.absence, p.kind, p.fromDate, p.toDate, p.scope, p.credited, p.note)
                    voidedAbsences.remove(p.absence)
                }
                is AbsenceVoided -> {
                    absences.remove(p.absence)?.let { voidedAbsences[p.absence] = it }
                }
                is ScheduleSet -> schedule[p.validFrom] = ScheduleRule(p.validFrom, p.minutesMonToSun, p.state)
                is QuestCountsAsWork -> if (p.countsAsWork) workQuests += p.quest else workQuests -= p.quest
                is TaskTimerStarted -> if (p.timer !in timers) {
                    var t = Timer(p.timer, p.task, p.quest, p.start, pendingTimerStops.remove(p.timer)?.end)
                    pendingTimer.remove(p.timer)?.forEach { t = applyTimer(t, it) }
                    timers[p.timer] = t
                }
                is TimerCorrected -> timers[p.timer]?.let { timers[p.timer] = applyTimer(it, p) } ?: pendingTimer.getOrPut(p.timer) { mutableListOf() }.add(p)
                is TimerVoided -> timers[p.timer]?.let { timers[p.timer] = applyTimer(it, p) } ?: pendingTimer.getOrPut(p.timer) { mutableListOf() }.add(p)
                is TimerRestored -> timers[p.timer]?.let { timers[p.timer] = applyTimer(it, p) } ?: pendingTimer.getOrPut(p.timer) { mutableListOf() }.add(p)
                is TaskTimerStopped -> {
                    val t = timers[p.timer]
                    if (t == null) pendingTimerStops.getOrPut(p.timer) { p } else if (t.end == null) timers[p.timer] = t.copy(end = p.end)
                }
                else -> Unit
            }
        }

        val sections = work.values.filter { !it.voided }.map { it.section }.sortedBy { it.start }
        val quests = QuestProjector.projectSorted(sorted, workQuests)
        // Timers of a task merged into another (concurrent materialization) belong to that task.
        fun followAlias(t: Timer) = quests.aliases[t.task]?.let { t.copy(task = it) } ?: t
        return Projection(
            sections = sections,
            voided = work.values.filter { it.voided }.map { it.section }.sortedBy { it.start },
            absences = absences.values.toList(),
            schedule = schedule.values.sortedBy { it.validFrom },
            workQuests = workQuests,
            timers = timers.values.filter { !it.voided }.map(::followAlias).sortedBy { it.start },
            voidedTimers = timers.values.filter { it.voided }.map(::followAlias).sortedBy { it.start },
            conflicts = overlaps(sections).filter { it !in keptAsIs }.map { Conflict(it) },
            correctionConflicts = sections.flatMap { correctionConflicts(it) },
            invalidSections = sections.filter { s -> s.end?.let { it <= s.start } == true }.map { it.id }.toSet(),
            quests = quests,
            voidedAbsences = voidedAbsences.values.toList(),
        )
    }

    private fun applyTimer(t: Timer, p: Payload): Timer = when (p) {
        is TimerCorrected -> t.copy(
            task = p.task ?: t.task,
            quest = if (p.clearQuest) null else p.quest ?: t.quest,
            start = p.start ?: t.start,
            end = p.end ?: t.end,
            edited = true,
        )
        is TimerVoided -> t.copy(voided = true)
        is TimerRestored -> t.copy(voided = false)
        else -> t
    }

    /** Concurrent corrections (same base, different devices, same field, different value) not yet superseded. */
    private fun correctionConflicts(s: Section): List<CorrectionConflict> {
        val index = s.history.withIndex().associate { (i, e) -> e.id to i }
        val corrections = s.history.filter { it.payload is WorkCorrected }
        val result = mutableListOf<CorrectionConflict>()
        for ((base, group) in corrections.groupBy { (it.payload as WorkCorrected).base }) {
            if (base == null || group.map { it.device }.distinct().size < 2) continue
            val clashing = fields.flatMap { field ->
                val set = group.filter { field(it.payload as WorkCorrected) != null }
                if (set.map { field(it.payload as WorkCorrected) }.distinct().size > 1) set else emptyList()
            }.distinct()
            if (clashing.isEmpty()) continue
            // Resolved only by a correction whose device knew every clashing correction.
            val clashingIds = clashing.map { it.id }.toSet()
            val resolved = corrections.any { c -> c !in clashing && (c.payload as WorkCorrected).known.containsAll(clashingIds) }
            if (!resolved) result += CorrectionConflict(s.id, clashing.sortedBy { index.getValue(it.id) }.map { it.id })
        }
        return result
    }

    /** The value a correction sets per field, or null if it leaves the field alone. */
    private val fields: List<(WorkCorrected) -> Any?> = listOf(
        { it.start },
        { it.end },
        { if (it.clearPlace) "none" else it.place },
    )

    /** Groups of two or more sections whose time ranges overlap (touching ends do not count). */
    private fun overlaps(sorted: List<Section>): List<Set<EntityId>> {
        val groups = mutableListOf<Set<EntityId>>()
        var group = mutableSetOf<EntityId>()
        var groupEnd: kotlin.time.Instant? = null
        var open = false   // group extends to "now" because a member is running
        for (s in sorted) {
            val overlapsGroup = group.isNotEmpty() && (open || s.start < groupEnd!!)
            if (!overlapsGroup) {
                if (group.size >= 2) groups += group
                group = mutableSetOf()
                groupEnd = null
                open = false
            }
            group += s.id
            if (s.end == null) open = true else if (groupEnd == null || s.end > groupEnd) groupEnd = s.end
        }
        if (group.size >= 2) groups += group
        return groups
    }
}
