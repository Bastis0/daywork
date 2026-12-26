package de.daywork.app.ui.calendar

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.unit.dp
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.state.AppState
import de.daywork.app.state.UiState
import de.daywork.app.ui.dialogs.InputField
import de.daywork.app.ui.dialogs.parseDateInput
import de.daywork.app.ui.Terms
import de.daywork.app.ui.res
import de.daywork.core.recurrence.DayTask
import de.daywork.core.recurrence.Occurrences
import de.daywork.app.ui.tasks.QuestList
import de.daywork.app.ui.theme.colors
import de.daywork.core.model.EntityId
import kotlin.time.Duration.Companion.minutes
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource

/**
 * "Zeit erfassen": pick or create a task (new = done), date, from–to (default: the
 * last 15 minutes), quest; for a work quest optionally also as work time when that does not overlap work.
 */
@Composable
fun LogTimeDialog(ui: UiState, state: AppState, date: LocalDate, onDismiss: () -> Unit) {
    val nowLocal = ui.now.toLocalDateTime(ui.zone)
    val startLocal = (ui.now - 15.minutes).toLocalDateTime(ui.zone)
    var query by remember { mutableStateOf("") }
    var task by remember { mutableStateOf<EntityId?>(null) }
    var newTitle by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf<DayTask?>(null) }
    var quest by remember { mutableStateOf<EntityId?>(null) }
    var day by remember { mutableStateOf(Format.date(date)) }
    // A task picked from the day list only counts while that day is entered.
    val occurrence = picked?.takeIf { it.task.date == parseDateInput(day, date.year) }
    var start by remember { mutableStateOf(Format.time(if (date == nowLocal.date) startLocal.time else kotlinx.datetime.LocalTime(9, 0), true)) }
    var end by remember { mutableStateOf(Format.time(if (date == nowLocal.date) nowLocal.time else kotlinx.datetime.LocalTime(9, 15), true)) }
    var alsoWork by remember { mutableStateOf(false) }
    var tried by remember { mutableStateOf(false) }
    val range = entryRange(day, start, end, otherDay = false, date.year, ui.zone)?.let { r -> r.second?.let { r.first to it } }
    val isWorkQuest = quest != null && quest in ui.projection.workQuests
    val overlaps = range != null && ui.projection.sections.any { range.first < (it.end ?: ui.now) && range.second > it.start }
    val problem = when {
        range == null -> stringResource(Res.string.time_invalid)
        range.second <= range.first -> stringResource(Res.string.entry_end_after_start)
        range.second > ui.now -> stringResource(Res.string.entry_end_future)
        tried && task == null && newTitle == null && occurrence == null -> stringResource(Res.string.log_task_required)
        else -> null
    }
    val saveDesc = stringResource(Res.string.log_save_desc)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.log_focus_title)) },
        confirmButton = {
            Button(enabled = range != null && range.second > range.first && range.second <= ui.now, modifier = Modifier.semantics { contentDescription = saveDesc }, onClick = {
                tried = true
                val r = range ?: return@Button
                if (task == null && newTitle == null && occurrence == null) return@Button
                state.addTimeEntry(task, newTitle, quest, r.first, r.second, alsoWork = alsoWork && isWorkQuest && !overlaps, occurrence = occurrence)
                onDismiss()
            }) { Text(stringResource(Res.string.cal_log_time)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val chosen = occurrence?.task?.title ?: task?.let { ui.quests.task(it)?.title } ?: newTitle
                if (chosen != null) Text(chosen, style = MaterialTheme.typography.titleSmall)
                parseDateInput(day, date.year)?.let { d ->
                    DayTasks(ui, d, occurrence) { picked = it; task = null; newTitle = null; quest = it.task.quest; query = "" }
                }
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(Res.string.log_task_search)) })
                if (query.isNotBlank()) {
                    for (m in taskMatches(ui.quests.visibleTasks, query)) {
                        Text(m.title, Modifier.fillMaxWidth().heightIn(min = 40.dp).clickable { task = m.id; newTitle = null; picked = null; quest = m.quest; query = "" }.padding(vertical = 10.dp))
                    }
                    if (ui.quests.visibleTasks.none { it.title.equals(query.trim(), ignoreCase = true) }) {
                        Text(
                            stringResource(Res.string.log_new_task, query.trim()),
                            Modifier.fillMaxWidth().heightIn(min = 40.dp).clickable { newTitle = query.trim(); task = null; picked = null; query = "" }.padding(vertical = 10.dp),
                            color = colors.accent,
                        )
                    }
                }
                InputField(stringResource(Res.string.date), day, { day = it }, null)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    InputField(stringResource(Res.string.start), start, { start = it }, null, modifier = Modifier.weight(1f))
                    InputField(stringResource(Res.string.end), end, { end = it }, null, modifier = Modifier.weight(1f))
                }
                QuestList(ui, quest) { quest = it }
                if (isWorkQuest) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(alsoWork && !overlaps, enabled = !overlaps, role = Role.Checkbox) { alsoWork = it },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(alsoWork && !overlaps, null, enabled = !overlaps)
                        Text(stringResource(Res.string.log_also_work), Modifier.padding(start = 8.dp))
                    }
                    if (overlaps) Text(stringResource(Res.string.log_also_work_overlap), color = colors.ink2, style = MaterialTheme.typography.bodySmall)
                }
                problem?.let { Text(it, color = colors.negative, style = MaterialTheme.typography.bodySmall) }
            }
        },
    )
}

/** The tasks of [date] (open and done), grouped by topic in the topics' order; „Kein Thema“ last. */
@Composable
private fun DayTasks(ui: UiState, date: LocalDate, selected: DayTask?, onPick: (DayTask) -> Unit) {
    val tasks = remember(ui.quests, date) { Occurrences.tasksOn(ui.quests, date) }
    Text(stringResource(Res.string.log_day_tasks, Format.dayShortMonth(date)), color = colors.ink2, style = MaterialTheme.typography.labelMedium, modifier = Modifier.semantics { heading() })
    if (tasks.isEmpty()) { Text(stringResource(Res.string.log_no_tasks_day), color = colors.ink3, style = MaterialTheme.typography.bodySmall); return }
    val order = ui.quests.activeQuests.map { it.id }
    val groups = tasks.groupBy { it.task.quest }.entries.sortedBy { (q, _) -> if (q == null) Int.MAX_VALUE else order.indexOf(q).let { if (it < 0) Int.MAX_VALUE - 1 else it } }
    for ((q, list) in groups) {
        Text(ui.quests.quest(q)?.name ?: stringResource(Terms.noItem.res), style = MaterialTheme.typography.labelSmall, color = colors.ink3, modifier = Modifier.padding(top = 4.dp))
        for (t in list) {
            val on = selected?.task?.id == t.task.id && selected.task.occurrence == t.task.occurrence
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).selectable(on, role = Role.RadioButton) { onPick(t) }.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (on) "●" else "○", color = if (on) colors.accent else colors.ink3)
                Text(t.task.title, Modifier.padding(start = 8.dp), color = if (t.task.done) colors.ink2 else colors.ink1)
            }
        }
    }
}
