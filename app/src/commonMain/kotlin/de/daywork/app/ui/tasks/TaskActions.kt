package de.daywork.app.ui.tasks

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import de.daywork.app.state.AppState
import de.daywork.app.state.UiState
import de.daywork.core.model.EntityId
import de.daywork.core.recurrence.DayTask
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

/** What a task card can do; built once in the shell from [AppState]. */
class TaskActions(
    val open: (DayTask) -> Unit,
    val setDone: (DayTask, Boolean) -> Unit,
    /** Starts the task's timer, or stops it when it is the running one. */
    val toggleTimer: (DayTask) -> Unit,
    val moveTo: (DayTask, LocalDate) -> Unit,
    val reorder: (DayTask, EntityId?) -> Unit,
    val delete: (DayTask) -> Unit,
    val repeat: (DayTask) -> Unit,
    val changeQuest: (DayTask) -> Unit,
    val focus: (DayTask) -> Unit,
) {
    /** Task under the pointer or with keyboard focus (target of X/T/D/W/Space, Quest §3.8). */
    val current = mutableStateOf<DayTask?>(null)

    fun moveToday(t: DayTask, today: LocalDate) = moveTo(t, today)
    fun moveTomorrow(t: DayTask, today: LocalDate) = moveTo(t, today.plus(1, DateTimeUnit.DAY))
    fun moveNextWeek(t: DayTask) = moveTo(t, t.task.date.plus(7, DateTimeUnit.DAY))

    companion object {
        /** No-op actions, for previews and tests of single components. */
        val NONE = TaskActions({}, { _, _ -> }, {}, { _, _ -> }, { _, _ -> }, {}, {}, {}, {})
    }
}

@Composable
fun rememberTaskActions(state: AppState, ui: () -> UiState, open: (DayTask) -> Unit, repeat: (DayTask) -> Unit, changeQuest: (DayTask) -> Unit, focus: (DayTask) -> Unit) =
    remember(state) {
        TaskActions(
            open = open,
            setDone = { t, d -> state.setDone(t, d) },
            toggleTimer = { t -> if (ui().runningTimer?.task == t.task.id && !t.virtual) state.stopTimer() else state.startTimer(t) },
            moveTo = { t, d -> state.moveTask(t, d) },
            reorder = { t, b -> state.reorderTask(t, b) },
            delete = { t -> state.deleteTask(t) },
            repeat = repeat,
            changeQuest = changeQuest,
            focus = focus,
        )
    }
