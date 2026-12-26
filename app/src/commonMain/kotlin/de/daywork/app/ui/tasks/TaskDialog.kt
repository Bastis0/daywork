package de.daywork.app.ui.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.ui.Terms
import de.daywork.app.ui.res
import de.daywork.app.state.AppState
import de.daywork.app.state.UiState
import de.daywork.app.ui.dialogs.InputField
import de.daywork.app.ui.dialogs.parseDateInput
import de.daywork.app.ui.quests.QuestColors
import de.daywork.app.ui.text.MarkdownEditor
import de.daywork.app.ui.theme.colors
import de.daywork.core.model.EntityId
import de.daywork.core.projection.Timer
import de.daywork.core.recurrence.DayTask
import de.daywork.core.recurrence.Occurrences
import kotlinx.coroutines.delay
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource

/** The current version of [ref] in [ui]; follows a virtual occurrence after it was materialized. */
fun resolveTask(ui: UiState, ref: DayTask): DayTask? {
    val s = ui.quests
    if (!ref.virtual) return s.task(ref.task.id)?.takeIf { !it.deleted }?.let { DayTask(it, false) }
    val r = ref.task.recurrence
    val o = ref.task.occurrence
    s.visibleTasks.firstOrNull { it.recurrence == r && it.occurrence == o }?.let { return DayTask(it, false) }
    return Occurrences.tasksOn(s, ref.task.date).firstOrNull { it.virtual && it.task.recurrence == r && it.task.occurrence == o }
}

/**
 * Task in detail (Quest §3.7): done + title, description, date, repetition, quest, recorded time, delete.
 * Changes save automatically (600 ms after typing stops, and when the dialog closes).
 */
@Composable
fun TaskDialog(
    ref: DayTask, ui: UiState, state: AppState, actions: TaskActions,
    onRepeat: (DayTask) -> Unit, onEntry: (Timer) -> Unit, onDismiss: () -> Unit,
) {
    val current = resolveTask(ui, ref)
    if (current == null) { LaunchedEffect(Unit) { onDismiss() }; return }
    val task = current.task
    var title by remember { mutableStateOf(task.title) }
    var description by remember { mutableStateOf(task.description) }
    var date by remember { mutableStateOf(Format.date(task.date)) }
    // What this dialog last saved (or showed at opening): only fields the user changed since are sent, so a change
    // from another device that arrived meanwhile is never overwritten by stale field contents.
    var savedTitle by remember { mutableStateOf(task.title) }
    var savedDescription by remember { mutableStateOf(task.description) }
    var savedDate by remember { mutableStateOf(Format.date(task.date)) }
    val time = remember { PlannedTimeForm(task.time) }
    var savedTime by remember { mutableStateOf(task.time) }
    val latest by rememberUpdatedState(current)

    fun flush(withTime: Boolean = true) {
        val t = latest
        val titleChanged = title.trim().isNotEmpty() && title != savedTitle
        val descChanged = description != savedDescription
        if (titleChanged || descChanged) state.changeTask(t, title = if (titleChanged) title else null, description = if (descChanged) description else null)
        if (titleChanged) savedTitle = title
        if (descChanged) savedDescription = description
        val newDate = parseDateInput(date, t.task.date.year)
        if (date != savedDate && newDate != null) {
            if (newDate != t.task.date) state.moveTask(t, newDate)
            savedDate = date
        }
        val newTime = time.value
        if (withTime && newTime is PlannedTimeForm.Value.Ok && newTime.time != savedTime) {
            state.scheduleTask(t, newTime.time)
            savedTime = newTime.time
        }
    }
    LaunchedEffect(title, description, date) { delay(600); flush(withTime = false) }
    // Half typed times ("1" is 01:00) must not be stored: they would set reminders.
    LaunchedEffect(time.value) { delay(2500); flush() }

    val entries = ui.projection.timers.filter { it.task == task.id }
    AlertDialog(
        onDismissRequest = { flush(); onDismiss() },
        confirmButton = { TextButton(onClick = { flush(); onDismiss() }) { Text(stringResource(Res.string.close)) } },
        dismissButton = { TextButton(onClick = { actions.delete(current); onDismiss() }) { Text(stringResource(Res.string.task_delete), color = colors.negative) } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val doneLabel = stringResource(Res.string.task_done_label)
                    Checkbox(checked = task.done, onCheckedChange = { actions.setDone(current, it) }, modifier = Modifier.semantics { contentDescription = doneLabel })
                    OutlinedTextField(title, { title = it }, Modifier.weight(1f), label = { Text(stringResource(Res.string.task_title_label)) }, singleLine = true)
                }
                ui.quests.hints.firstOrNull { it.entity == task.id && it.event.value !in ui.settings.seenHints }?.let { h ->
                    Row(Modifier.fillMaxWidth().background(colors.elevated, RoundedCornerShape(5.dp)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(Res.string.hint_concurrent, hintValue(h, ui)), Modifier.weight(1f), color = colors.ink2, style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { state.dismissHint(h.event) }) { Text(stringResource(Res.string.ok)) }
                    }
                }
                MarkdownEditor(description, { description = it }, stringResource(Res.string.task_description))
                InputField(stringResource(Res.string.date), date, { date = it }, if (parseDateInput(date, task.date.year) == null) stringResource(Res.string.date_invalid) else null)
                time.Content()
                TextButton(onClick = { flush(); onRepeat(current) }) {
                    Text(stringResource(Res.string.menu_repeat))
                }
                Text(stringResource(Terms.taskItem.res), style = MaterialTheme.typography.labelMedium, color = colors.ink2)
                QuestList(ui, task.quest) { q -> state.changeTask(current, quest = q, clearQuest = q == null) }
                Text(stringResource(Res.string.task_time), style = MaterialTheme.typography.labelMedium, color = colors.ink2)
                if (entries.isEmpty()) Text(stringResource(Res.string.task_time_none), color = colors.ink3)
                val f = ui.settings.hourFormat
                val total = entries.sumOf { ((it.end ?: ui.now) - it.start).inWholeMinutes.toInt() }
                if (entries.isNotEmpty()) Text(Format.duration(total, f), style = MaterialTheme.typography.titleMedium)
                for (e in entries) {
                    val s = e.start.toLocalDateTime(ui.zone)
                    val end = e.end?.toLocalDateTime(ui.zone)
                    Text(
                        stringResource(
                            Res.string.task_entry_line, Format.date(s.date), Format.time(s.time, ui.settings.clock24h),
                            end?.let { Format.time(it.time, ui.settings.clock24h) } ?: "…",
                            Format.duration(((e.end ?: ui.now) - e.start).inWholeMinutes.toInt(), f),
                        ),
                        Modifier.fillMaxWidth().heightIn(min = 40.dp).clickable { onEntry(e) }.padding(vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
    )
}

/** The overwritten value of a hint in words (quest name, date, erledigt/offen, gelöscht). */
@Composable
fun hintValue(h: de.daywork.core.projection.FieldHint, ui: UiState): String = when (h.field) {
    "quest" -> if (h.lost == "none" || h.lost == "null") stringResource(Terms.noItem.res)
        else ui.quests.quests[EntityId(h.lost)]?.name ?: h.lost
    "done" -> stringResource(if (h.lost == "true") Res.string.hint_done else Res.string.hint_open)
    "date" -> runCatching { Format.date(kotlinx.datetime.LocalDate.parse(h.lost)) }.getOrDefault(h.lost)
    "recurrence" -> if (h.lost == "deleted") stringResource(Res.string.hint_rule_deleted) else h.lost
    "color" -> stringResource(Res.string.quest_color)
    "time" -> if (h.lost == "none") stringResource(Res.string.planned_none)
        else runCatching { h.lost.split('–').joinToString("–") { Format.time(kotlinx.datetime.LocalTime.parse(it), ui.settings.clock24h) } }.getOrDefault(h.lost)
    else -> h.lost
}

/** A dismissable hint row (spec 6.2 "dezenter Hinweis"). */
@Composable
fun HintRow(h: de.daywork.core.projection.FieldHint, ui: UiState, state: AppState) {
    Row(Modifier.fillMaxWidth().background(colors.elevated, RoundedCornerShape(5.dp)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(Res.string.hint_concurrent, hintValue(h, ui)), Modifier.weight(1f), color = colors.ink2, style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = { state.dismissHint(h.event) }) { Text(stringResource(Res.string.ok)) }
    }
}

/** "Keine Quest" + active quests as a single-choice list with color dot. */
@Composable
fun QuestList(ui: UiState, selected: EntityId?, onSelect: (EntityId?) -> Unit) {
    Column(Modifier.selectableGroup().fillMaxWidth().border(1.dp, colors.line, RoundedCornerShape(5.dp))) {
        val options = listOf<Pair<EntityId?, String>>(null to stringResource(Terms.noItem.res)) + ui.quests.activeQuests.map { it.id to it.name }
        for ((id, name) in options) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 44.dp).selectable(id == selected, role = Role.RadioButton) { onSelect(id) }.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val q = ui.quests.quest(id)
                Box(Modifier.size(8.dp).background(q?.let { QuestColors.color(it.color, colors.dark, colors.ink3) } ?: colors.ink4, CircleShape))
                Text(name, Modifier.padding(start = 8.dp).weight(1f))
                if (id == selected) Text("✓", color = colors.accent)
            }
        }
    }
}

/** "Quest ändern…" from the menu or the chip. */
@Composable
fun QuestPickDialog(ref: DayTask, ui: UiState, state: AppState, onDismiss: () -> Unit) {
    val current = resolveTask(ui, ref) ?: run { LaunchedEffect(Unit) { onDismiss() }; return }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Terms.itemPickTitle.res)) },
        text = { QuestList(ui, current.task.quest) { q -> state.changeTask(current, quest = q, clearQuest = q == null); onDismiss() } },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
    )
}
