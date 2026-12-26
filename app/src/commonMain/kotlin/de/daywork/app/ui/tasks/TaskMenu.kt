package de.daywork.app.ui.tasks

import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import de.daywork.app.generated.resources.*
import de.daywork.app.ui.Terms
import de.daywork.app.ui.res
import de.daywork.app.state.UiState
import de.daywork.app.ui.theme.colors
import de.daywork.core.recurrence.DayTask
import org.jetbrains.compose.resources.stringResource

/** Menu of a task ("…" or long press): the keyboard/screen-reader alternative to every gesture. */
@Composable
fun TaskMenu(expanded: Boolean, t: DayTask, ui: UiState, actions: TaskActions, onDismiss: () -> Unit) {
    val today = ui.today.date
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        fun item(label: @Composable () -> String, run: () -> Unit): @Composable () -> Unit = {
            DropdownMenuItem(text = { Text(label()) }, onClick = { onDismiss(); run() })
        }
        if (t.task.date != today) item({ stringResource(Res.string.menu_today) }) { actions.moveToday(t, today) }()
        item({ stringResource(Res.string.menu_tomorrow) }) { actions.moveTomorrow(t, today) }()
        item({ stringResource(Res.string.menu_next_week) }) { actions.moveNextWeek(t) }()
        item({ stringResource(Terms.menuChangeItem.res) }) { actions.changeQuest(t) }()
        item({ stringResource(Res.string.menu_time) }) { actions.open(t) }()
        item({ stringResource(Res.string.menu_repeat) }) { actions.repeat(t) }()
        item({ stringResource(Res.string.menu_focus) }) { actions.focus(t) }()
        DropdownMenuItem(text = { Text(stringResource(Res.string.menu_delete), color = colors.negative) }, onClick = { onDismiss(); actions.delete(t) })
    }
}
