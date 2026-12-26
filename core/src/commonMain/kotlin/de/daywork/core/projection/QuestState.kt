package de.daywork.core.projection

import de.daywork.core.event.Event
import de.daywork.core.model.EntityId
import de.daywork.core.model.Pin
import de.daywork.core.model.QuestColor
import de.daywork.core.model.RepeatUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

data class Quest(
    val id: EntityId,
    val name: String,
    val icon: String,
    val color: QuestColor,
    val description: String,
    val done: Boolean,
    val order: Double,
    val countsAsWork: Boolean,
    val deleted: Boolean,
    val history: List<Event>,
)

/** Planned part of a day; a plan only. */
data class PlannedTime(val start: LocalTime, val end: LocalTime, val reminderMinutes: Int? = null)

data class Task(
    val id: EntityId,
    val title: String,
    val date: LocalDate,
    val quest: EntityId?,
    val done: Boolean,
    val description: String,
    val order: Double,
    val recurrence: EntityId?,
    val occurrence: LocalDate?,
    val deleted: Boolean,
    val history: List<Event>,
    val time: PlannedTime? = null,
)

data class Recurrence(
    val id: EntityId,
    val title: String,
    val quest: EntityId?,
    val every: Int,
    val unit: RepeatUnit,
    val start: LocalDate,
    val end: LocalDate?,
    val pin: Pin,
    val zone: String,
    val description: String,
    val deleted: Boolean,
    /** Id of the last event about this rule (base for the next change). */
    val lastEvent: EntityId? = null,
    val time: PlannedTime? = null,
    /** Last event that set [time]. */
    val timeEvent: EntityId? = null,
)

/**
 * Two devices changed the same field of a task or quest concurrently: [kept] applies (newest event), [lost] was
 * overwritten (still in the history). The app shows it as a subtle hint (spec 6.2). [event] is the losing change.
 */
data class FieldHint(val entity: EntityId, val field: String, val kept: String, val lost: String, val event: EntityId)

data class QuestState(
    val quests: Map<EntityId, Quest> = emptyMap(),
    val tasks: Map<EntityId, Task> = emptyMap(),
    val hints: List<FieldHint> = emptyList(),
    val recurrences: Map<EntityId, Recurrence> = emptyMap(),
    /** Ids of tasks that were merged into another task (concurrent materialization) → the task they belong to. */
    val aliases: Map<EntityId, EntityId> = emptyMap(),
) {
    /** Not deleted rules, by title. */
    val activeRecurrences: List<Recurrence> get() = recurrences.values.filter { !it.deleted }.sortedBy { it.title.lowercase() }

    /** The task [id] stands for (follows a merge). */
    fun task(id: EntityId): Task? = tasks[aliases[id] ?: id]

    /** Not deleted, not done, by order. */
    val activeQuests: List<Quest> get() = quests.values.filter { !it.deleted && !it.done }.sortedBy { it.order }
    val doneQuests: List<Quest> get() = quests.values.filter { !it.deleted && it.done }.sortedBy { it.order }
    val visibleTasks: List<Task> get() = tasks.values.filter { !it.deleted }

    fun quest(id: EntityId?): Quest? = id?.let { quests[it] }?.takeIf { !it.deleted }

    /** Visible tasks of [date] by order. */
    fun tasksOn(date: LocalDate): List<Task> = visibleTasks.filter { it.date == date }.sortedBy { it.order }

    companion object {
        val EMPTY = QuestState()
    }
}
