package de.daywork.app.platform

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import de.daywork.app.ui.focus.focusOrder
import de.daywork.app.ui.quests.QuestColors
import de.daywork.core.model.EntityId
import de.daywork.core.projection.QuestState
import de.daywork.core.projection.Timer
import kotlin.time.Instant
import kotlinx.datetime.LocalDate

/**
 * Second Android widget (plan 10): today's open tasks by topic with ▶, the running focus time with Pausieren/Stopp, or a
 * paused one with Fortsetzen/Stopp. Colours are ARGB for the widget's dark background; topic null = "Sonstiges".
 */
data class FocusWidgetModel(val head: Head?, val groups: List<Group>) {
    sealed interface Head {
        data class Running(val task: EntityId, val title: String, val topic: String?, val color: Int, val since: Instant) : Head
        data class Paused(val task: EntityId, val date: LocalDate, val title: String, val topic: String?, val color: Int) : Head
    }

    data class Group(val topic: String?, val color: Int, val rows: List<Row>)

    /** [task] is the virtual id for an occurrence of a rule that is not a task yet. */
    data class Row(val task: EntityId, val date: LocalDate, val title: String)
}

private val NONE = Color(0xFF6B6B73)

/** [paused]: the task paused in the widget; it counts only while it is open and no timer runs. */
fun focusWidgetModel(s: QuestState, running: Timer?, date: LocalDate, paused: EntityId?): FocusWidgetModel {
    fun topic(id: EntityId?) = s.quest(id)?.takeIf { !it.deleted }
    fun color(id: EntityId?) = QuestColors.color(topic(id)?.color, true, NONE).toArgb()
    val runningTask = running?.let { s.task(it.task) }
    val head = when {
        running != null && runningTask != null ->
            FocusWidgetModel.Head.Running(runningTask.id, runningTask.title, topic(runningTask.quest)?.name, color(runningTask.quest), running.start)
        running == null && paused != null -> s.task(paused)?.takeIf { !it.done && !it.deleted }?.let {
            FocusWidgetModel.Head.Paused(it.id, it.date, it.title, topic(it.quest)?.name, color(it.quest))
        }
        else -> null
    }
    val headTask = when (head) {
        is FocusWidgetModel.Head.Running -> head.task
        is FocusWidgetModel.Head.Paused -> head.task
        null -> null
    }
    val groups = focusOrder(s, date).filter { it.task.id != headTask }
        .groupBy { topic(it.task.quest)?.id }
        .map { (quest, tasks) ->
            FocusWidgetModel.Group(topic(quest)?.name, color(quest), tasks.map { FocusWidgetModel.Row(it.task.id, it.task.date, it.task.title) })
        }
        .sortedBy { it.topic == null }
    return FocusWidgetModel(head, groups)
}

/** The widget's remembered pause; it ends as soon as any timer runs (started in the app, a notification or on another device). */
fun keepWidgetPause(stored: EntityId?, running: Timer?): EntityId? = if (running != null) null else stored
