package de.daywork.core.command

import de.daywork.core.event.Payload
import de.daywork.core.event.RecurrenceDeleted
import de.daywork.core.event.RecurrenceScheduled
import de.daywork.core.event.RecurrenceSet
import de.daywork.core.event.TaskChanged
import de.daywork.core.event.TaskCreated
import de.daywork.core.event.TaskDeleted
import de.daywork.core.event.TaskRestored
import de.daywork.core.event.TaskScheduled
import de.daywork.core.model.EntityId
import de.daywork.core.model.Pin
import de.daywork.core.model.RepeatUnit
import de.daywork.core.projection.PlannedTime
import de.daywork.core.projection.QuestState
import de.daywork.core.projection.Task
import kotlinx.datetime.LocalDate

/** Pure: proposes payloads for day tasks; the caller appends them. */
object TaskCommands {
    /** New task on [date]: above ([top]) or below the tasks of that day. */
    fun create(s: QuestState, title: String, date: LocalDate, quest: EntityId?, top: Boolean, description: String = ""): List<Payload> {
        val t = QuestCommands.cleanName(title)
        return listOf(TaskCreated(EntityId.random(), t, date, quest, orderAt(s, date, top), description))
    }

    fun change(
        s: QuestState, task: EntityId, title: String? = null, date: LocalDate? = null, quest: EntityId? = null,
        clearQuest: Boolean = false, description: String? = null,
    ): List<Payload> {
        val t = known(s, task)
        return listOf(TaskChanged(t.id, title?.let { QuestCommands.cleanName(it) }, date, quest, clearQuest, description = description, base = t.history.last().id))
    }

    /** Choices of the reminder, minutes before the start. */
    val REMINDERS = listOf(10, 15, 30, 60)
    const val DEFAULT_REMINDER = 10

    /** Plans [task] for a time of its day; null clears it. Nothing if that is how it is already. */
    fun schedule(s: QuestState, task: EntityId, time: PlannedTime?): List<Payload> {
        val t = known(s, task)
        requireReminder(time, t.time)
        if (t.time == time) return emptyList()
        return listOf(TaskScheduled(t.id, time?.start, time?.end, time?.reminderMinutes, base = t.history.last().id))
    }

    /** The same for a rule and its coming occurrences. */
    fun scheduleRecurrence(s: QuestState, id: EntityId, time: PlannedTime?): List<Payload> {
        val r = requireNotNull(s.recurrences[id]?.takeIf { !it.deleted }) { "Unknown recurrence $id" }
        requireReminder(time, r.time)
        if (r.time == time) return emptyList()
        return listOf(RecurrenceScheduled(id, time?.start, time?.end, time?.reminderMinutes, base = r.timeEvent))
    }

    /** Another app version may have written other minutes: they may stay, but not be chosen. */
    private fun requireReminder(new: PlannedTime?, old: PlannedTime?) {
        val m = new?.reminderMinutes ?: return
        require(m in REMINDERS || m == old?.reminderMinutes) { "Reminder $m" }
    }

    fun setDone(s: QuestState, task: EntityId, done: Boolean): List<Payload> =
        known(s, task).let { listOf(TaskChanged(it.id, done = done, base = it.history.last().id)) }

    /** Moves to another day, at the end (or top) of that day's list. */
    fun move(s: QuestState, task: EntityId, date: LocalDate, top: Boolean = false): List<Payload> {
        val t = known(s, task)
        return listOf(TaskChanged(task, date = date, order = orderAt(s, date, top, except = task), base = t.history.last().id))
    }

    fun delete(s: QuestState, task: EntityId): List<Payload> {
        known(s, task)
        return listOf(TaskDeleted(task))
    }

    fun restore(s: QuestState, task: EntityId): List<Payload> {
        require(s.task(task) != null) { "Unknown task $task" }
        return listOf(TaskRestored(task))
    }

    /** Places [task] right before [before] in its day's list; null = at the end. */
    fun reorder(s: QuestState, task: EntityId, before: EntityId?): List<Payload> {
        val t = known(s, task)
        val list = s.tasksOn(t.date).filter { it.id != task }
        val i = if (before == null) list.size else list.indexOfFirst { it.id == before }.also { require(it >= 0) { "Unknown task $before" } }
        val prev = list.getOrNull(i - 1)?.order
        val next = list.getOrNull(i)?.order
        val order = when {
            prev == null && next == null -> t.order
            prev == null -> next!! - 1
            next == null -> prev + 1
            else -> (prev + next) / 2
        }
        return listOf(TaskChanged(task, order = order, base = t.history.last().id))
    }

    fun orderAt(s: QuestState, date: LocalDate, top: Boolean, except: EntityId? = null): Double {
        val orders = s.tasksOn(date).filter { it.id != except }.map { it.order }
        return if (top) (orders.minOrNull() ?: 1.0) - 1 else (orders.maxOrNull() ?: 0.0) + 1
    }

    /**
     * Turns the occurrence of [recurrence] on [occurrence] into a real task (before any change to it). Returns the new
     * task's id and the payloads; the task takes the rule's current title, quest and description.
     */
    fun materialize(s: QuestState, recurrence: EntityId, occurrence: LocalDate): Pair<EntityId, List<Payload>> {
        val r = requireNotNull(s.recurrences[recurrence]?.takeIf { !it.deleted }) { "Unknown recurrence $recurrence" }
        val id = EntityId.random()
        return id to listOf(TaskCreated(id, r.title, occurrence, r.quest, orderAt(s, occurrence, top = false), r.description, r.id, occurrence))
    }

    /** Creates ([id] null) or replaces a rule. */
    fun setRecurrence(
        id: EntityId?, title: String, quest: EntityId?, every: Int, unit: RepeatUnit, start: LocalDate, end: LocalDate?,
        pin: Pin, zone: String, description: String, s: QuestState? = null,
    ): List<Payload> = listOf(
        RecurrenceSet(
            id ?: EntityId.random(), QuestCommands.cleanName(title), quest, every, unit, start, end, pin, zone, description,
            base = id?.let { s?.recurrences?.get(it)?.lastEvent },
        ),
    )

    /** A rule from [task] (title, quest, description, start = its date); the task becomes its first occurrence. */
    fun makeRecurring(s: QuestState, task: EntityId, every: Int, unit: RepeatUnit, end: LocalDate?, pin: Pin, zone: String): List<Payload> {
        val t = known(s, task)
        val set = setRecurrence(null, t.title, t.quest, every, unit, t.date, end, pin, zone, t.description).single() as RecurrenceSet
        return listOfNotNull(
            set,
            t.time?.let { RecurrenceScheduled(set.recurrence, it.start, it.end, it.reminderMinutes) },
            TaskChanged(t.id, base = t.history.last().id, recurrence = set.recurrence, occurrence = t.date),
        )
    }

    fun deleteRecurrence(s: QuestState, id: EntityId): List<Payload> {
        require(s.recurrences[id]?.deleted == false) { "Unknown recurrence $id" }
        return listOf(RecurrenceDeleted(id))
    }

    internal fun known(s: QuestState, task: EntityId): Task =
        requireNotNull(s.task(task)?.takeIf { !it.deleted }) { "Unknown task $task" }
}
