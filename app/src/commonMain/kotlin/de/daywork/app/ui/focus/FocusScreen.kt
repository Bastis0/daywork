package de.daywork.app.ui.focus

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.daywork.app.generated.resources.*
import de.daywork.app.state.AppState
import de.daywork.app.state.UiState
import de.daywork.app.ui.Icons
import de.daywork.app.ui.quests.QuestColors
import de.daywork.app.ui.tasks.TaskActions
import de.daywork.app.ui.tasks.rememberTicking
import de.daywork.app.ui.tasks.resolveTask
import de.daywork.app.ui.tasks.taskTime
import de.daywork.app.ui.tasks.timerText
import de.daywork.app.ui.text.MarkdownEditor
import de.daywork.app.ui.theme.colors
import de.daywork.core.model.EntityId
import de.daywork.core.projection.QuestState
import de.daywork.core.projection.Timer
import de.daywork.core.recurrence.DayTask
import de.daywork.core.recurrence.Occurrences
import kotlin.time.Duration
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.stringResource

/** Open tasks of [date] in focus order: quest tasks first, then "Sonstiges", each by list order. */
internal fun focusOrder(s: QuestState, date: LocalDate): List<DayTask> {
    val open = Occurrences.tasksOn(s, date).filter { !it.task.done }
    return open.filter { it.task.quest != null } + open.filter { it.task.quest == null }
}

/** The running timer's task, else the first open task of [date]. */
fun focusTask(s: QuestState, running: Timer?, date: LocalDate): DayTask? =
    running?.let { r -> s.task(r.task)?.takeIf { !it.deleted }?.let { DayTask(it, false) } } ?: focusOrder(s, date).firstOrNull()

/** The open task after [after] in focus order (wrapping around), never [after] itself. */
fun nextOpenTask(s: QuestState, date: LocalDate, after: EntityId): DayTask? {
    val list = focusOrder(s, date)
    val i = list.indexOfFirst { it.task.id == after }
    val rotated = if (i < 0) list else list.drop(i + 1) + list.take(i)
    return rotated.firstOrNull { it.task.id != after }
}

/** "Fokus" (Quest §3.4, §5a): full screen, big timer, Starten/Pausieren/Fortsetzen, Abschließen → next open task. */
@Composable
fun FocusScreen(start: DayTask?, ui: UiState, state: AppState, actions: TaskActions, onClose: () -> Unit) {
    // Picked task after "Abschließen"; until then follow [start] (it may appear only after the first frame).
    var ref by remember { mutableStateOf<DayTask?>(null) }
    var finished by remember { mutableStateOf(false) }
    var started by remember { mutableStateOf(false) }
    val current = if (finished) null else (ref ?: start)?.let { resolveTask(ui, it) }
    val running = current != null && !current.virtual && ui.runningTimer?.task == current.task.id
    if (running) started = true
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    fun toggle() { current?.let { actions.toggleTimer(it) } }
    fun complete() {
        val c = current ?: return
        val next = nextOpenTask(ui.quests, ui.today.date, c.task.id)
        state.setDone(c, true)
        ref = next
        started = false
        if (next == null) finished = true
    }

    Box(
        Modifier.fillMaxSize().background(colors.canvas).focusRequester(focus).focusable().onPreviewKeyEvent {
            if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when {
                it.key == Key.Escape -> { onClose(); true }
                it.key == Key.Enter && it.isCtrlPressed -> { complete(); true }
                it.key == Key.Spacebar -> { toggle(); true }
                else -> false
            }
        },
    ) {
        IconButton(onClick = onClose, Modifier.align(Alignment.TopStart).padding(8.dp)) { Icon(Icons.Back, stringResource(Res.string.focus_back)) }
        val quest = current?.let { ui.quests.quest(it.task.quest) }
        val qColor = quest?.let { QuestColors.color(it.color, colors.dark, colors.ink3) }
        Text(
            "● " + stringResource(Res.string.focus_label) + (quest?.let { " · ${it.name.uppercase()}" } ?: ""),
            Modifier.align(Alignment.TopEnd).padding(20.dp), color = colors.ink2, style = MaterialTheme.typography.labelSmall,
        )
        Column(
            Modifier.align(Alignment.Center).widthIn(max = 640.dp).fillMaxWidth().padding(24.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when {
                finished -> Text(stringResource(Res.string.focus_all_done), style = MaterialTheme.typography.headlineMedium)
                current == null -> Text(stringResource(Res.string.focus_none), style = MaterialTheme.typography.titleMedium, color = colors.ink2)
                else -> {
                    if (quest != null) Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).background(qColor ?: colors.ink3, CircleShape))
                        Text(quest.name, Modifier.padding(start = 6.dp), color = colors.ink2)
                    }
                    Text(current.task.title, style = MaterialTheme.typography.headlineSmall)
                    val now = rememberTicking(ui.now, running)
                    val elapsed = taskTime(ui.projection.timers, current.task.id, now)
                    val text = timerText(elapsed)
                    val desc = stringResource(Res.string.focus_timer_desc, text)
                    Text(text, Modifier.semantics { contentDescription = desc }, fontSize = 88.sp, fontWeight = FontWeight.Medium)
                    Text(stringResource(if (running) Res.string.focus_running else Res.string.focus_paused), color = colors.ink2, style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { toggle() }, colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent)) {
                            Text(stringResource(when { running -> Res.string.focus_pause; started || elapsed > Duration.ZERO -> Res.string.focus_resume; else -> Res.string.focus_start }))
                        }
                        OutlinedButton(onClick = { complete() }) { Text(stringResource(Res.string.focus_complete)) }
                    }
                    var notes by remember(current.task.id) { mutableStateOf(current.task.description) }
                    LaunchedEffect(notes) {
                        kotlinx.coroutines.delay(600)
                        if (notes != current.task.description) state.changeTask(current, description = notes)
                    }
                    MarkdownEditor(notes, { notes = it }, stringResource(Res.string.task_description))
                }
            }
        }
    }
}
