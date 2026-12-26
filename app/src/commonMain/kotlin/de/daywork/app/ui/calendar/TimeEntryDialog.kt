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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.state.AppState
import de.daywork.app.state.UiState
import de.daywork.app.ui.dialogs.InputField
import de.daywork.app.ui.dialogs.combine
import de.daywork.app.ui.dialogs.parseDateInput
import de.daywork.app.ui.dialogs.parseTimeInput
import de.daywork.app.ui.tasks.QuestList
import de.daywork.app.ui.theme.colors
import de.daywork.core.model.EntityId
import de.daywork.core.projection.Task
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource

/** Start and end from the dialog's text fields; null when a field is invalid. */
internal fun entryRange(date: String, start: String, end: String, otherDay: Boolean, year: Int, zone: TimeZone): Pair<Instant, Instant?>? {
    val d = parseDateInput(date, year) ?: return null
    val s = parseTimeInput(start) ?: return null
    if (end.isBlank()) return combine(d, s, zone) to null
    val e = parseTimeInput(end) ?: return null
    return combine(d, s, zone) to combine(if (otherDay) d.plus(1, DateTimeUnit.DAY) else d, e, zone)
}

/** Tasks to pick from: visible tasks matching [query], most recent first. */
internal fun taskMatches(tasks: List<Task>, query: String, limit: Int = 6): List<Task> =
    tasks.filter { query.isBlank() || it.title.contains(query.trim(), ignoreCase = true) }.sortedByDescending { it.date }.take(limit)

/** "Zeiteintrag bearbeiten" (Quest §3.3): task, quest, date, from–to, other day, duration; delete with undo. */
@Composable
fun TimeEntryDialog(timer: EntityId, ui: UiState, state: AppState, onDismiss: () -> Unit) {
    val t = ui.projection.timers.firstOrNull { it.id == timer }
    if (t == null) { LaunchedEffect(Unit) { onDismiss() }; return }
    val s0 = t.start.toLocalDateTime(ui.zone)
    val e0 = t.end?.toLocalDateTime(ui.zone)
    var task by remember { mutableStateOf(t.task) }
    var quest by remember { mutableStateOf(t.quest) }
    var date by remember { mutableStateOf(Format.date(s0.date)) }
    var start by remember { mutableStateOf(Format.time(s0.time, true)) }
    var end by remember { mutableStateOf(e0?.let { Format.time(it.time, true) } ?: "") }
    var otherDay by remember { mutableStateOf(e0 != null && e0.date != s0.date) }
    var query by remember { mutableStateOf("") }
    val range = entryRange(date, start, end, otherDay, s0.date.year, ui.zone)
    val running = t.end == null
    val problem = when {
        range == null -> stringResource(Res.string.time_invalid)
        range.second != null && range.second!! <= range.first -> stringResource(Res.string.entry_end_after_start)
        range.second != null && range.second!! > ui.now -> stringResource(Res.string.entry_end_future)
        else -> null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.entry_title)) },
        confirmButton = {
            Button(enabled = problem == null, onClick = {
                val r = range ?: return@Button
                state.correctTimeEntry(
                    timer, task = task.takeIf { it != t.task }, quest = quest.takeIf { it != t.quest && it != null }, clearQuest = quest == null && t.quest != null,
                    // Fields are minute-precise: only a changed minute counts as a change (keeps seconds, no "bearbeitet").
                    start = r.first.takeIf { it.epochSeconds / 60 != t.start.epochSeconds / 60 },
                    end = r.second?.takeIf { e -> t.end?.let { e.epochSeconds / 60 != it.epochSeconds / 60 } ?: true },
                )
                onDismiss()
            }) { Text(stringResource(Res.string.save)) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { state.deleteTimeEntry(timer); onDismiss() }) { Text(stringResource(Res.string.entry_delete), color = colors.negative) }
                TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.entry_task), style = MaterialTheme.typography.labelMedium, color = colors.ink2)
                Text(ui.quests.task(task)?.title ?: "–", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(Res.string.log_task_search)) })
                if (query.isNotBlank()) for (m in taskMatches(ui.quests.visibleTasks, query)) {
                    Text(m.title, Modifier.fillMaxWidth().heightIn(min = 40.dp).clickable { task = m.id; if (m.quest != null) quest = m.quest; query = "" }.padding(vertical = 10.dp))
                }
                QuestList(ui, quest) { quest = it }
                InputField(stringResource(Res.string.date), date, { date = it }, null)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    InputField(stringResource(Res.string.start), start, { start = it }, null, modifier = Modifier.weight(1f))
                    if (!running) InputField(stringResource(Res.string.end), end, { end = it }, null, modifier = Modifier.weight(1f))
                    else Text(stringResource(Res.string.entry_running), Modifier.weight(1f).padding(top = 16.dp), color = colors.ink2)
                }
                if (!running) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(otherDay, role = Role.Checkbox) { otherDay = it }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(otherDay, null); Text(stringResource(Res.string.entry_other_day), Modifier.padding(start = 8.dp))
                }
                range?.let { r ->
                    val mins = ((r.second ?: ui.now) - r.first).inWholeMinutes.toInt()
                    if (mins > 0) Text(stringResource(Res.string.entry_duration, Format.duration(mins, ui.settings.hourFormat)), color = colors.ink2)
                }
                problem?.let { Text(it, color = colors.negative, style = MaterialTheme.typography.bodySmall) }
            }
        },
    )
}
