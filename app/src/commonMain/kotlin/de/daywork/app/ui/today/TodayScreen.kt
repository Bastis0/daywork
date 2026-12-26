package de.daywork.app.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.ui.Terms
import de.daywork.app.ui.res
import de.daywork.app.state.AppState
import de.daywork.app.state.UiState
import de.daywork.app.ui.EmptyState
import de.daywork.app.ui.Icons
import de.daywork.app.ui.quests.QuestColors
import de.daywork.app.ui.tasks.SwipeRow
import de.daywork.app.ui.tasks.TaskActions
import de.daywork.app.ui.tasks.TaskCard
import de.daywork.app.ui.tasks.TaskInput
import de.daywork.app.ui.theme.colors
import de.daywork.app.ui.theme.track
import de.daywork.core.model.EntityId
import de.daywork.core.recurrence.DayTask
import de.daywork.core.recurrence.Occurrences
import kotlinx.datetime.atStartOfDayIn
import org.jetbrains.compose.resources.stringResource

/** Tasks of [date] split for the start view: quest tasks (filtered; done last) and "Sonstiges" (done hidden). */
fun todaySplit(tasks: List<DayTask>, filter: EntityId?): Pair<List<DayTask>, List<DayTask>> {
    val quest = tasks.filter { it.task.quest != null && (filter == null || it.task.quest == filter) }.sortedBy { it.task.done }
    val other = tasks.filter { it.task.quest == null && !it.task.done }
    return quest to other
}

/** "Heute": quest hours, quest tasks, Sonstiges, day timeline; two columns when wide (tablet mockup). */
@Composable
fun TodayScreen(ui: UiState, state: AppState, actions: TaskActions, wide: Boolean, onEntry: (EntityId) -> Unit = {}) {
    val date = ui.today.date
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    val filterId = filter?.let { EntityId(it) }?.takeIf { ui.quests.quest(it) != null }
    val all = Occurrences.tasksOn(ui.quests, date)
    val (questTasks, otherTasks) = todaySplit(all, filterId)
    val blocks = timelineBlocks(ui.projection.sections, date, ui.zone, ui.now)
    val qBlocks = questBlocks(ui.projection.timers, date, ui.zone, ui.now)
    val nowMin = ((ui.now - date.atStartOfDayIn(ui.zone)).inWholeMinutes).toInt()
    val dark = colors.dark
    val grey = colors.ink3
    val noQuest = stringResource(Res.string.section_other)
    val timeline: @Composable (Modifier) -> Unit = { m ->
        DayTimeline(blocks, nowMin, ui.settings.clock24h, m, qBlocks, styleOf = { b ->
            val q = ui.quests.quests[b.quest ?: EntityId("")]
            de.daywork.app.ui.today.QuestBlockStyle(q?.let { QuestColors.color(it.color, dark, grey) }, q?.name ?: ui.quests.task(b.task)?.title ?: noQuest)
        }, onQuestBlock = { onEntry(it.timer) })
    }
    val tasks: @Composable (Modifier) -> Unit = { m ->
        Column(m, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            QuestHeader(ui)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Terms.sectionItemTasks.res), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.labelSmall, color = colors.ink2)
                QuestFilter(ui, filterId) { filter = it?.value }
            }
            TaskInput(stringResource(Terms.taskAddItem.res), requireQuest = true, quests = ui.quests.activeQuests,
                onCreate = { t, q, top -> state.createTask(t, date, q, top) },
                onCreateQuest = { n -> state.createQuest(n, "rocket", null, "", false) }, fixedQuest = filterId)
            for (t in questTasks) Card(t, ui, actions, wide)
            if (all.isEmpty()) EmptyState(stringResource(Res.string.tasks_empty), stringResource(Terms.tasksEmptyHint.res))
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(noQuest, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.labelSmall, color = colors.ink2)
                val show = ui.settings.showOther
                IconButton(onClick = { state.updateSettings { it.copy(showOther = !show) } }) {
                    Icon(if (show) Icons.Eye else Icons.EyeOff, stringResource(if (show) Res.string.other_hide else Res.string.other_show), tint = colors.ink2)
                }
            }
            if (ui.settings.showOther) {
                TaskInput(stringResource(Res.string.task_add), requireQuest = false, quests = ui.quests.activeQuests,
                    onCreate = { t, q, top -> state.createTask(t, date, q, top) },
                    onCreateQuest = { n -> state.createQuest(n, "rocket", null, "", false) })
                for (t in otherTasks) Card(t, ui, actions, wide)
            }
        }
    }
    if (wide) {
        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            tasks(Modifier.weight(1.3f).verticalScroll(rememberScrollState()))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { timeline(Modifier) }
        }
    } else {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            tasks(Modifier)
            timeline(Modifier)
            androidx.compose.foundation.layout.Spacer(Modifier.height(80.dp))   // room for the "+" button
        }
    }
}

@Composable
private fun Card(t: DayTask, ui: UiState, actions: TaskActions, wide: Boolean) {
    SwipeRow(enabled = !wide, onRight = { actions.setDone(t, true) }, onLeft = { actions.moveTomorrow(t, ui.today.date) }) {
        TaskCard(t, ui, actions)
    }
}

/** "1,3 h heute" + bar "x h diese Woche · Ziel 20 h" (Quest §3.1). */
@Composable
private fun QuestHeader(ui: UiState) {
    val todayMin = ui.todayQuest.filterKeys { it != null }.values.sum()
    val goal = ui.settings.weekGoalHours
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(Res.string.quest_hours_today, Format.questHours(todayMin)), style = MaterialTheme.typography.titleLarge)
        Column(Modifier.weight(1f)) {
            val share = (ui.weekQuestMinutes / (goal * 60f)).coerceIn(0f, 1f)
            Box(Modifier.fillMaxWidth().height(4.dp).background(colors.track, RoundedCornerShape(2.dp))) {
                Box(Modifier.fillMaxWidth(share).height(4.dp).background(colors.accent, RoundedCornerShape(2.dp)))
            }
            Text(stringResource(Res.string.quest_hours_week, Format.questHours(ui.weekQuestMinutes), goal), color = colors.ink2, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
internal fun QuestFilter(ui: UiState, selected: EntityId?, onSelect: (EntityId?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filter, stringResource(Terms.filterItems.res), tint = if (selected != null) colors.accent else colors.ink2) }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(Terms.filterAll.res)) }, onClick = { open = false; onSelect(null) })
            for (q in ui.quests.activeQuests) DropdownMenuItem(
                text = { Text(q.name) }, onClick = { open = false; onSelect(q.id) },
                leadingIcon = { Box(Modifier.width(8.dp).height(8.dp).background(QuestColors.color(q.color, colors.dark, colors.ink3), RoundedCornerShape(4.dp))) },
            )
        }
    }
}
