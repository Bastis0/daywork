package de.daywork.app.ui.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.ui.Terms
import de.daywork.app.ui.res
import de.daywork.app.state.UiState
import androidx.compose.foundation.combinedClickable
import de.daywork.app.platform.LocalTouch
import de.daywork.app.ui.Icons
import de.daywork.app.ui.quests.QuestColors
import de.daywork.app.ui.theme.appearance
import de.daywork.app.ui.theme.colors
import de.daywork.app.ui.theme.rowRadiusDp
import de.daywork.app.ui.theme.styledCard
import de.daywork.core.model.EntityId
import de.daywork.core.projection.Timer
import de.daywork.core.recurrence.DayTask
import kotlin.time.Duration
import kotlin.time.Instant
import kotlin.time.TimeSource
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

/** Elapsed time on a card: `0:07`, `12:30`, `1:02:03`. */
fun timerText(d: Duration): String {
    val s = d.inWholeSeconds.coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = (s % 60).toString().padStart(2, '0')
    return if (h > 0) "$h:${m.toString().padStart(2, '0')}:$sec" else "$m:$sec"
}

/** Time recorded on [task] so far (like the task dialog), a running entry up to [now]; continues after a pause. */
fun taskTime(timers: List<Timer>, task: EntityId, now: Instant): Duration =
    timers.filter { it.task == task }.fold(Duration.ZERO) { sum, t -> sum + ((t.end ?: now) - t.start).coerceAtLeast(Duration.ZERO) }

/** [base] advanced every second by real elapsed time (the model's "now" only changes every 30 s). */
@Composable
fun rememberTicking(base: Instant, active: Boolean): Instant {
    val v by produceState(base, base, active) {
        val mark = TimeSource.Monotonic.markNow()
        value = base
        while (active) {
            delay(1000)
            value = base + mark.elapsedNow()
        }
    }
    return v
}

@Composable
fun questColor(ui: UiState, t: DayTask): Color? = ui.quests.quest(t.task.quest)?.let { QuestColors.color(it.color, colors.dark, colors.ink3) }

/**
 * A task as in Quest (§3.1): colored left edge, title, round check, quest chip, timer; "…" opens the menu.
 * [showDrag] shows the handle (desktop/tablet); on the phone long press opens the menu and swipes act.
 */
@Composable
fun TaskCard(t: DayTask, ui: UiState, actions: TaskActions, modifier: Modifier = Modifier, showDrag: Boolean = false, dragHandle: Modifier = Modifier, compact: Boolean = false) {
    val qColor = questColor(ui, t)
    val running = !t.virtual && ui.runningTimer?.task == t.task.id
    val cardBg = if (running) colors.elevated else colors.surface
    if (compact) androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth()) {
        // Narrow plan columns (fitted week): title on its own line, the controls below it.
        if (maxWidth < NARROW) { NarrowTaskCard(t, ui, actions, showDrag, dragHandle, running, qColor, cardBg); return@BoxWithConstraints }
        WideTaskCard(t, ui, actions, Modifier, showDrag, dragHandle, compact, running, qColor, cardBg)
    } else WideTaskCard(t, ui, actions, modifier, showDrag, dragHandle, compact, running, qColor, cardBg)
}

private val NARROW = 200.dp

/** Hover and focus make this card the target of the keyboard shortcuts. */
private fun Modifier.shortcutTarget(t: DayTask, actions: TaskActions): Modifier = this
    .pointerInput(t) {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent()
                if (e.type == PointerEventType.Enter) actions.current.value = t
                if (e.type == PointerEventType.Exit && actions.current.value?.task?.id == t.task.id) actions.current.value = null
            }
        }
    }
    .onFocusChanged { if (it.hasFocus) actions.current.value = t else if (actions.current.value?.task?.id == t.task.id) actions.current.value = null }

@Composable
private fun NarrowTaskCard(t: DayTask, ui: UiState, actions: TaskActions, showDrag: Boolean, dragHandle: Modifier, running: Boolean, qColor: Color?, cardBg: Color) {
    val task = t.task
    val a = appearance
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min)
            .styledCard(a, rowRadiusDp(a), cardBg, if (running) colors.lineStrong else colors.line, forceLine = running)
            .alpha(if (task.done) 0.55f else 1f).shortcutTarget(t, actions),
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(qColor ?: Color.Transparent))
        Column(Modifier.weight(1f)) {
            val doubleTap: (() -> Unit)? = if (LocalTouch.current) ({ actions.focus(t) }) else null
            Text(
                task.title, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                textDecoration = if (task.done) TextDecoration.LineThrough else null,
                modifier = Modifier.fillMaxWidth().combinedClickable(onClickLabel = stringResource(Res.string.task_open, task.title), onDoubleClick = doubleTap) { actions.open(t) }
                    .padding(start = 8.dp, end = 6.dp, top = 6.dp),
            )
            val quest = ui.quests.quest(task.quest)
            val hint = ui.quests.hints.any { it.entity == task.id && it.event.value !in ui.settings.seenHints }
            if (task.time != null || quest != null || hint) Row(Modifier.padding(start = 8.dp, end = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                task.time?.let {
                    val range = Format.timeRange(it.start, it.end, ui.settings.clock24h)
                    val desc = stringResource(Res.string.planned_desc, range)
                    Text(range, Modifier.semantics { contentDescription = desc }, color = if (task.done) colors.ink3 else colors.accent, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
                if (quest != null) Text(quest.name, Modifier.weight(1f, fill = false), color = colors.ink2, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (hint) Icon(Icons.Warning, stringResource(Res.string.hint_marker), Modifier.size(12.dp), tint = colors.accent)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (showDrag) Icon(Icons.Drag, stringResource(Res.string.task_drag, task.title), dragHandle.padding(start = 4.dp).size(18.dp), tint = colors.ink3)
                val doneDesc = stringResource(if (task.done) Res.string.task_mark_open else Res.string.task_mark_done, task.title)
                IconButton(onClick = { actions.setDone(t, !task.done) }, Modifier.size(36.dp).semantics { contentDescription = doneDesc }) {
                    Box(
                        Modifier.size(18.dp).border(1.5.dp, if (task.done) colors.positive else colors.ink3, CircleShape)
                            .background(if (task.done) colors.positive else Color.Transparent, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { if (task.done) Icon(Icons.Check, null, Modifier.size(12.dp), tint = colors.onAccent) }
                }
                if (task.recurrence != null) Icon(Icons.Repeat, stringResource(Res.string.task_repeating), Modifier.size(12.dp), tint = colors.ink3)
                Box(Modifier.weight(1f))
                TimerControls(t, ui, actions, running, task.quest != null, small = true)
                Box {
                    IconButton(onClick = { menu = true }, Modifier.size(32.dp)) { Icon(Icons.More, stringResource(Res.string.task_more, task.title), tint = colors.ink2) }
                    TaskMenu(menu, t, ui, actions) { menu = false }
                }
            }
        }
    }
}

@Composable
private fun WideTaskCard(
    t: DayTask, ui: UiState, actions: TaskActions, modifier: Modifier, showDrag: Boolean, dragHandle: Modifier, compact: Boolean,
    running: Boolean, qColor: Color?, cardBg: Color,
) {
    val task = t.task
    val quest = ui.quests.quest(task.quest)
    val a = appearance
    var menu by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp)
            .styledCard(a, rowRadiusDp(a), cardBg, if (running) colors.lineStrong else colors.line, forceLine = running)
            .alpha(if (task.done) 0.55f else 1f).shortcutTarget(t, actions),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(3.dp).height(56.dp).background(qColor ?: Color.Transparent))
        if (showDrag) {
            val dragDesc = stringResource(Res.string.task_drag, task.title)
            Icon(Icons.Drag, dragDesc, dragHandle.padding(start = 4.dp).size(18.dp), tint = colors.ink3)
        }
        val doneDesc = stringResource(if (task.done) Res.string.task_mark_open else Res.string.task_mark_done, task.title)
        IconButton(onClick = { actions.setDone(t, !task.done) }, Modifier.semantics { contentDescription = doneDesc }) {
            Box(
                Modifier.size(20.dp).border(1.5.dp, if (task.done) colors.positive else colors.ink3, CircleShape)
                    .background(if (task.done) colors.positive else Color.Transparent, CircleShape),
                contentAlignment = Alignment.Center,
            ) { if (task.done) Icon(Icons.Check, null, Modifier.size(14.dp), tint = colors.onAccent) }
        }
        // Double tap (phone, tablet) opens the focus mode; on the desktop a click must not wait for a second one (key F).
        val doubleTap: (() -> Unit)? = if (LocalTouch.current) ({ actions.focus(t) }) else null
        Column(
            Modifier.weight(1f).combinedClickable(onClickLabel = stringResource(Res.string.task_open, task.title), onDoubleClick = doubleTap) { actions.open(t) }
                .padding(vertical = 6.dp),
        ) {
            Text(
                task.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                textDecoration = if (task.done) TextDecoration.LineThrough else null,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                task.time?.let {
                    val range = Format.timeRange(it.start, it.end, ui.settings.clock24h)
                    val desc = stringResource(Res.string.planned_desc, range)
                    Text(range, Modifier.semantics { contentDescription = desc }, color = if (task.done) colors.ink3 else colors.accent, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
                if (quest != null) {
                    Box(Modifier.size(7.dp).background(qColor ?: colors.ink3, CircleShape))
                    Text(quest.name, Modifier.weight(1f, fill = false), color = colors.ink2, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                } else if (!compact && task.quest == null && ui.quests.activeQuests.isNotEmpty()) {
                    Text(
                        stringResource(Terms.taskAddItemChip.res), color = colors.ink3, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                        modifier = Modifier.border(1.dp, colors.line, RoundedCornerShape(8.dp)).clickable { actions.changeQuest(t) }.padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
                if (ui.quests.hints.any { it.entity == task.id && it.event.value !in ui.settings.seenHints }) {
                    Icon(Icons.Warning, stringResource(Res.string.hint_marker), Modifier.size(12.dp), tint = colors.accent)
                }
                if (task.recurrence != null) Icon(Icons.Repeat, stringResource(Res.string.task_repeating), Modifier.size(12.dp), tint = colors.ink3)
                if (compact) TimerControls(t, ui, actions, running, quest != null, small = true)
            }
        }
        if (!compact) TimerControls(t, ui, actions, running, quest != null, small = false)
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.More, stringResource(Res.string.task_more, task.title), tint = colors.ink2) }
            TaskMenu(menu, t, ui, actions) { menu = false }
        }
    }
}

/** ▶ when stopped; dot + live time + pause while running. [small] fits narrow plan columns. */
@Composable
private fun TimerControls(t: DayTask, ui: UiState, actions: TaskActions, running: Boolean, hasQuest: Boolean, small: Boolean) {
    val task = t.task
    val button = if (small) Modifier.size(32.dp) else Modifier
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (running) {
            val now = rememberTicking(ui.now, active = true)
            val text = timerText(taskTime(ui.projection.timers, task.id, now))
            Box(Modifier.size(7.dp).background(if (hasQuest) colors.accent else colors.ink3, CircleShape))
            val runDesc = stringResource(Res.string.task_running_desc, text)
            Text(text, Modifier.padding(start = 6.dp).semantics { contentDescription = runDesc }, style = MaterialTheme.typography.labelLarge)
            IconButton(onClick = { actions.toggleTimer(t) }, button) { Icon(Icons.Pause, stringResource(Res.string.task_timer_stop, task.title), tint = colors.ink1) }
        } else if (!task.done) {
            IconButton(onClick = { actions.toggleTimer(t) }, button) { Icon(Icons.Play, stringResource(Res.string.task_timer_start, task.title), Modifier.size(16.dp), tint = colors.ink2) }
        }
    }
}
