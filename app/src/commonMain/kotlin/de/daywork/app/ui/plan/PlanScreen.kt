package de.daywork.app.ui.plan

import org.jetbrains.compose.resources.pluralStringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.state.AppState
import de.daywork.app.state.UiState
import de.daywork.app.ui.Icons
import de.daywork.app.ui.tasks.DragState
import de.daywork.app.ui.tasks.TaskActions
import de.daywork.app.ui.tasks.TaskCard
import de.daywork.app.ui.tasks.TaskInput
import de.daywork.app.ui.tasks.dragSource
import de.daywork.app.ui.theme.colors
import de.daywork.app.ui.today.QuestFilter
import de.daywork.core.model.EntityId
import de.daywork.core.recurrence.DayTask
import de.daywork.core.recurrence.Occurrences
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus
import org.jetbrains.compose.resources.stringResource

private const val BEFORE = 14
private const val AFTER = 56

/** "Plan" (Quest §3.2): horizontally scrolling day columns, drag & drop between days, recurring tasks. */
@Composable
fun PlanScreen(ui: UiState, state: AppState, actions: TaskActions, wide: Boolean, onRecurring: () -> Unit) {
    val today = ui.today.date
    var first by remember { mutableStateOf(today.minus(BEFORE, DateTimeUnit.DAY)) }
    var last by remember { mutableStateOf(today.plus(AFTER, DateTimeUnit.DAY)) }
    var monday by remember { mutableStateOf(mondayOf(today)) }   // wide: the shown week
    var showDone by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    val filterId = filter?.let { EntityId(it) }?.takeIf { ui.quests.quest(it) != null }
    val days = if (wide) weekDays(monday) else generateSequence(first) { it.plus(1, DateTimeUnit.DAY) }.takeWhile { it <= last }.toList()
    val byDay = Occurrences.tasksBetween(ui.quests, days.first(), days.last())
    val list = rememberLazyListState(initialFirstVisibleItemIndex = if (wide) 0 else BEFORE)
    val scope = rememberCoroutineScope()
    val drag = remember { DragState() }

    if (!wide) LaunchedEffect(list) {
        snapshotFlow { list.firstVisibleItemIndex to list.layoutInfo.visibleItemsInfo.lastOrNull()?.index }.collect { (f, l) ->
            if (l != null && l >= days.size - 3) last = last.plus(28, DateTimeUnit.DAY)
            if (f <= 1 && first > today.minus(365, DateTimeUnit.DAY)) {
                first = first.minus(28, DateTimeUnit.DAY)
                list.scrollToItem(f + 28)
            }
        }
    }
    val visibleFirst = days.getOrNull(list.firstVisibleItemIndex) ?: today

    var container by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { container = it.boundsInRoot().topLeft }) {
        val colWidth = if (wide) planColumnWidth(maxWidth - 24.dp, 8.dp) else maxWidth - 32.dp
        Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
            val month: @Composable (Modifier) -> Unit = { m ->
                Text(Format.monthTitle(visibleFirst.year, visibleFirst.month.number), m.padding(start = 8.dp), color = colors.ink2, maxLines = 1)
            }
            val todayButton: @Composable () -> Unit = {
                if (wide) TextButton(onClick = { monday = mondayOf(today); scope.launch { list.scrollToItem(0) } }) { Text(stringResource(Res.string.cal_this_week)) }
                else TextButton(onClick = { scope.launch { list.animateScrollToItem(days.indexOf(today).coerceAtLeast(0)) } }) { Text(stringResource(Res.string.plan_today)) }
            }
            val doneToggle: @Composable () -> Unit = {
                IconButton(onClick = { showDone = !showDone }) {
                    Icon(if (showDone) Icons.EyeOff else Icons.Eye, stringResource(if (showDone) Res.string.plan_hide_done else Res.string.plan_show_done), tint = colors.ink2)
                }
            }
            // Wide: one week back/forward. Phone: to the previous/next Monday, so weekdays stay put.
            val step: (Int) -> Unit = { dir ->
                if (wide) { monday = monday.plus(7 * dir, DateTimeUnit.DAY); scope.launch { list.scrollToItem(0) } }
                else {
                    val m = mondayOf(visibleFirst)
                    val target = if (dir > 0) m.plus(7, DateTimeUnit.DAY) else if (m == visibleFirst) m.minus(7, DateTimeUnit.DAY) else m
                    scope.launch { list.animateScrollToItem(days.indexOf(target).coerceIn(0, days.lastIndex)) }
                }
            }
            val stepper: @Composable () -> Unit = {
                IconButton(onClick = { step(-1) }) { Icon(Icons.Back, stringResource(Res.string.plan_earlier)) }
                IconButton(onClick = { step(1) }) { Icon(Icons.Forward, stringResource(Res.string.plan_later)) }
            }
            if (wide) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.plan_title), style = MaterialTheme.typography.titleMedium)
                QuestFilter(ui, filterId) { filter = it?.value }
                Text(Format.weekLabel(days.first(), days.last()), Modifier.weight(1f).padding(start = 8.dp), color = colors.ink2, maxLines = 1)
                stepper()
                todayButton()
                TextButton(onClick = onRecurring) { Text(stringResource(Res.string.plan_recurring)) }
                doneToggle()
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.plan_title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    QuestFilter(ui, filterId) { filter = it?.value }
                    IconButton(onClick = onRecurring) { Icon(Icons.Repeat, stringResource(Res.string.plan_recurring), tint = colors.ink2) }
                    doneToggle()
                }
                Row(verticalAlignment = Alignment.CenterVertically) { month(Modifier.weight(1f)); stepper(); todayButton() }
            }
            LazyRow(
                state = list, horizontalArrangement = Arrangement.spacedBy(8.dp),
                // Mouse wheel over the day heads scrolls through the days (desktop has no horizontal swipe).
                modifier = Modifier.fillMaxSize().pointerInput(list) {
                    awaitPointerEventScope {
                        while (true) {
                            val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                            if (e.type != androidx.compose.ui.input.pointer.PointerEventType.Scroll) continue
                            val c = e.changes.first()
                            if (c.position.y > 64.dp.toPx()) continue
                            val d = c.scrollDelta
                            val amount = (if (kotlin.math.abs(d.y) > kotlin.math.abs(d.x)) d.y else d.x) * 60.dp.toPx()
                            if (amount != 0f) { scope.launch { list.scrollBy(amount) }; c.consume() }
                        }
                    }
                },
            ) {
                itemsIndexed(days, key = { _, d -> d.toString() }) { _, d ->
                    val tasks = byDay[d].orEmpty().filter { filterId == null || it.task.quest == filterId }
                    DayColumn(d, today, tasks, ui, state, actions, drag, colWidth, showDone, wide, filterId)
                }
            }
        }
        drag.dragging?.let { t ->
            val o = de.daywork.app.ui.tasks.overlayOffset(drag.cardTopLeft, drag.startPointer, drag.pointer, container)
            Box(Modifier.offset { IntOffset(o.x.roundToInt(), o.y.roundToInt()) }.width(colWidth).alpha(0.9f)) {
                TaskCard(t, ui, actions, compact = wide, showDrag = wide)
            }
        }
    }
}

@Composable
private fun DayColumn(
    d: LocalDate, today: LocalDate, tasks: List<DayTask>, ui: UiState, state: AppState, actions: TaskActions, drag: DragState,
    width: androidx.compose.ui.unit.Dp, showDone: Boolean, wide: Boolean, filter: EntityId?,
) {
    val open = tasks.filter { !it.task.done }
    val done = tasks.filter { it.task.done }
    var doneOpen by remember(d) { mutableStateOf(false) }
    val label = Format.dayShortMonth(d)
    // A column of a week no longer shown must not catch drops.
    androidx.compose.runtime.DisposableEffect(d) { onDispose { drag.columns.remove(d) } }
    val desc = if (d == today) pluralStringResource(Res.plurals.plan_column_desc_today, open.size, label, open.size) else pluralStringResource(Res.plurals.plan_column_desc, open.size, label, open.size)
    Column(
        Modifier.width(width).fillMaxHeight().alpha(if (d < today) 0.6f else 1f)
            .onGloballyPositioned { drag.columns[d] = it.boundsInRoot() }
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = desc }) {
            Text(Format.weekdayName(d), style = MaterialTheme.typography.labelSmall, color = if (d == today) colors.accent else colors.ink2)
            Text(Format.dayShort(d).substringAfter(' '), style = MaterialTheme.typography.titleMedium)
            Box(Modifier.fillMaxWidth().height(2.dp).background(if (d == today) colors.accent else colors.line))
        }
        TaskInput(stringResource(Res.string.task_add), requireQuest = false, quests = ui.quests.activeQuests,
            onCreate = { t, q, top -> state.createTask(t, d, q, top) },
            onCreateQuest = { n -> state.createQuest(n, "rocket", null, "", false) },
            fixedQuest = filter, label = stringResource(Res.string.plan_add_on, Format.dayShort(d)))
        for (t in open) {
            val dragging = drag.dragging?.task?.id == t.task.id
            androidx.compose.runtime.DisposableEffect(t.task.id) { onDispose { drag.items.remove(t.task.id) } }
            val drop: (DayTask, LocalDate, EntityId?) -> Unit = { task, date, before ->
                // Only a real, visible task can be the anchor; a virtual occurrence or a stale id means "at the end".
                val anchor = before?.takeIf { id -> ui.quests.task(id)?.let { !it.deleted && it.date == date } == true }
                if (date != task.task.date || task.virtual) actions.moveTo(task, date) else actions.reorder(task, anchor)
            }
            Box(Modifier.alpha(if (dragging) 0.3f else 1f).dragSource(drag, t, onDrop = drop)) {
                // Desktop/tablet: the handle drags right away (mouse); long press works everywhere.
                TaskCard(t, ui, actions, compact = wide, showDrag = wide, dragHandle = Modifier.dragSource(drag, t, onDrop = drop, immediate = true))
            }
        }
        if (done.isNotEmpty()) {
            Text(
                stringResource(Res.string.plan_done_group, done.size), color = colors.ink2, style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp).clickable { doneOpen = !doneOpen }.padding(vertical = 10.dp),
            )
            if (doneOpen || showDone) for (t in done) TaskCard(t, ui, actions, compact = wide)
        }
    }
}
