package de.daywork.core.projection

import de.daywork.core.event.Event
import de.daywork.core.event.QuestChanged
import de.daywork.core.event.QuestCreated
import de.daywork.core.event.QuestDeleted
import de.daywork.core.event.QuestRestored
import de.daywork.core.event.RecurrenceDeleted
import de.daywork.core.event.RecurrenceScheduled
import de.daywork.core.event.RecurrenceSet
import de.daywork.core.event.TaskChanged
import de.daywork.core.event.TaskCreated
import de.daywork.core.event.TaskDeleted
import de.daywork.core.event.TaskRestored
import de.daywork.core.event.TaskScheduled
import de.daywork.core.model.EntityId
import kotlinx.datetime.LocalTime

/**
 * Builds quests and tasks from the event log (pure, one pass in event order). Field changes for an entity whose
 * creation is not known yet wait until it arrives. Concurrent changes of the same field become [FieldHint]s.
 */
object QuestProjector {
    private val order = compareBy<Event> { it.at }.thenBy { it.device.value }.thenBy { it.seq }

    fun project(events: List<Event>, workQuests: Set<EntityId>): QuestState = projectSorted(events.sortedWith(order), workQuests)

    /** [sorted] must already be in event order (the work projector passes its sorted list). */
    internal fun projectSorted(sorted: List<Event>, workQuests: Set<EntityId>): QuestState {
        val quests = linkedMapOf<EntityId, Quest>()
        val tasks = linkedMapOf<EntityId, Task>()
        val pending = mutableMapOf<EntityId, MutableList<Event>>()
        val recurrences = linkedMapOf<EntityId, Recurrence>()
        val alias = mutableMapOf<EntityId, EntityId>()
        val ruleTimes = mutableMapOf<EntityId, Pair<PlannedTime?, EntityId>>()
        val ruleHints = mutableListOf<FieldHint>()
        val occurrenceOwner = mutableMapOf<Pair<EntityId, kotlinx.datetime.LocalDate>, EntityId>()

        fun applyQuest(q: Quest, e: Event): Quest {
            val h = q.history + e
            return when (val p = e.payload) {
                is QuestChanged -> q.copy(
                    name = p.name ?: q.name, icon = p.icon ?: q.icon, color = p.color ?: q.color,
                    description = p.description ?: q.description, done = p.done ?: q.done, order = p.order ?: q.order,
                    history = h,
                )
                is QuestDeleted -> q.copy(deleted = true, history = h)
                is QuestRestored -> q.copy(deleted = false, history = h)
                else -> q.copy(history = h)
            }
        }

        fun applyTask(t: Task, e: Event): Task {
            val h = t.history + e
            return when (val p = e.payload) {
                is TaskChanged -> t.copy(
                    title = p.title ?: t.title, date = p.date ?: t.date,
                    quest = if (p.clearQuest) null else p.quest ?: t.quest,
                    done = p.done ?: t.done, description = p.description ?: t.description, order = p.order ?: t.order,
                    recurrence = p.recurrence ?: t.recurrence, occurrence = p.occurrence ?: t.occurrence,
                    history = h,
                )
                is TaskScheduled -> t.copy(time = planned(p.start, p.end, p.reminderMinutes), history = h)
                is TaskDeleted -> t.copy(deleted = true, history = h)
                is TaskRestored -> t.copy(deleted = false, history = h)
                else -> t.copy(history = h)
            }
        }

        fun onQuest(id: EntityId, e: Event) {
            val q = quests[id]
            if (q == null) pending.getOrPut(id) { mutableListOf() } += e else quests[id] = applyQuest(q, e)
        }

        fun onTask(raw: EntityId, e: Event) {
            val id = alias[raw] ?: raw
            val t = tasks[id]
            if (t == null) pending.getOrPut(id) { mutableListOf() } += e else tasks[id] = applyTask(t, e)
        }

        for (e in sorted) {
            when (val p = e.payload) {
                is QuestCreated -> if (p.quest !in quests) {
                    var q = Quest(p.quest, p.name, p.icon, p.color, p.description, false, p.order, p.quest in workQuests, false, listOf(e))
                    pending.remove(p.quest)?.forEach { q = applyQuest(q, it) }
                    quests[p.quest] = q
                }
                is QuestChanged -> onQuest(p.quest, e)
                is QuestDeleted -> onQuest(p.quest, e)
                is QuestRestored -> onQuest(p.quest, e)
                is TaskCreated -> if (p.task !in tasks && p.task !in alias) {
                    val key = if (p.recurrence != null && p.occurrence != null) p.recurrence to p.occurrence else null
                    val owner = key?.let { occurrenceOwner[it] }
                    if (owner != null) {
                        // Another device materialized the same occurrence first: this one is the same task.
                        alias[p.task] = owner
                        tasks[owner] = tasks.getValue(owner).let { it.copy(history = it.history + e) }
                        pending.remove(p.task)?.forEach { onTask(owner, it) }
                        continue
                    }
                    key?.let { occurrenceOwner[it] = p.task }
                    var t = Task(p.task, p.title, p.date, p.quest, false, p.description, p.order, p.recurrence, p.occurrence, false, listOf(e),
                        // An occurrence starts with the time its rule has now; later changes of the rule do not touch it.
                        time = p.recurrence?.let { ruleTimes[it]?.first },
                    )
                    pending.remove(p.task)?.forEach { t = applyTask(t, it) }
                    tasks[p.task] = t
                }
                is TaskChanged -> onTask(p.task, e)
                is TaskScheduled -> onTask(p.task, e)
                is TaskDeleted -> onTask(p.task, e)
                is TaskRestored -> onTask(p.task, e)
                is RecurrenceSet -> {
                    val old = recurrences[p.recurrence]
                    // A change that did not build on the latest state (other device edited or deleted meanwhile).
                    if (old != null && old.lastEvent != p.base) {
                        ruleHints += FieldHint(p.recurrence, "recurrence", p.title, if (old.deleted) "deleted" else old.title, old.lastEvent ?: e.id)
                    }
                    recurrences[p.recurrence] = Recurrence(
                        p.recurrence, p.title, p.quest, p.every, p.unit, p.start, p.end, p.pin, p.zone, p.description,
                        deleted = false, lastEvent = e.id, time = ruleTimes[p.recurrence]?.first, timeEvent = ruleTimes[p.recurrence]?.second,
                    )
                }
                is RecurrenceScheduled -> {
                    val old = ruleTimes[p.recurrence]
                    val time = planned(p.start, p.end, p.reminderMinutes)
                    if (old != null && old.second != p.base && old.first != time) {
                        ruleHints += FieldHint(p.recurrence, "time", label(time), label(old.first), old.second)
                    }
                    ruleTimes[p.recurrence] = time to e.id
                    // Not [Recurrence.lastEvent]: an app that does not know times would report a conflict at its next change.
                    recurrences[p.recurrence]?.let { recurrences[p.recurrence] = it.copy(time = time, timeEvent = e.id) }
                }
                is RecurrenceDeleted -> recurrences[p.recurrence]?.let { recurrences[p.recurrence] = it.copy(deleted = true, lastEvent = e.id) }
                else -> Unit
            }
        }
        val hints = quests.values.flatMap { q -> hints(q.id, q.history) } + tasks.values.flatMap { t -> hints(t.id, t.history) }
        return QuestState(quests, tasks, hints + ruleHints, recurrences, alias)
    }

    private fun planned(start: LocalTime?, end: LocalTime?, reminder: Int?) = if (start == null || end == null) null else PlannedTime(start, end, reminder)

    /** `15:30–17:00`, "none" */
    private fun label(t: PlannedTime?) = if (t == null) "none" else "${t.start}–${t.end}"

    private val taskFields: List<Pair<String, (TaskChanged) -> Any?>> = listOf(
        "title" to { it.title }, "date" to { it.date }, "quest" to { if (it.clearQuest) "none" else it.quest?.value },
        "done" to { it.done }, "description" to { it.description },
    )
    private val questFields: List<Pair<String, (QuestChanged) -> Any?>> = listOf(
        "name" to { it.name }, "icon" to { it.icon }, "color" to { it.color }, "description" to { it.description },
        "done" to { it.done },
    )

    /**
     * Changes with the same non-null base from different devices that set a field to different values: every value
     * but the newest is a hint, unless a later change built on that losing change (the user has seen it).
     */
    private fun hints(entity: EntityId, history: List<Event>): List<FieldHint> {
        val changes = history.filter { it.payload is TaskChanged || it.payload is TaskScheduled || it.payload is QuestChanged }
        val result = mutableListOf<FieldHint>()
        for ((base, group) in changes.groupBy { base(it) }) {
            if (base == null || group.map { it.device }.distinct().size < 2) continue
            for ((name, value) in fieldsOf(group.first())) {
                val setting = group.filter { value(it) != null }
                if (setting.map { value(it) }.distinct().size < 2) continue
                val newest = setting.last()
                for (lost in setting.dropLast(1)) {
                    if (value(lost) == value(newest)) continue
                    if (changes.any { base(it) == lost.id }) continue
                    result += FieldHint(entity, name, value(newest).toString(), value(lost).toString(), lost.id)
                }
            }
        }
        return result
    }

    private fun base(e: Event): EntityId? = when (val p = e.payload) {
        is TaskChanged -> p.base
        is TaskScheduled -> p.base
        is QuestChanged -> p.base
        else -> null
    }

    private fun fieldsOf(e: Event): List<Pair<String, (Event) -> Any?>> =
        if (e.payload !is QuestChanged) taskFields.map { (n, f) -> n to { x: Event -> (x.payload as? TaskChanged)?.let(f) } } +
            ("time" to { x: Event -> (x.payload as? TaskScheduled)?.let { label(planned(it.start, it.end, null)) } })
        else questFields.map { (n, f) -> n to { x: Event -> (x.payload as? QuestChanged)?.let(f) } }
}
