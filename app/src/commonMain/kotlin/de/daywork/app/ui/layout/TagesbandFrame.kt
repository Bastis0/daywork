package de.daywork.app.ui.layout

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.ui.Area
import de.daywork.app.ui.AreaContent
import de.daywork.app.ui.DialogRequest
import de.daywork.app.ui.Icons
import de.daywork.app.ui.MoreMenuItems
import de.daywork.app.ui.NachtragenMenu
import de.daywork.app.ui.ShellScope
import de.daywork.app.ui.SyncIndicator
import de.daywork.app.ui.WorkArea
import de.daywork.app.ui.quests.QuestColors
import de.daywork.app.ui.tasks.TaskCard
import de.daywork.app.ui.tasks.TaskInput
import de.daywork.app.ui.theme.appearance
import de.daywork.app.ui.theme.cardRadiusDp
import de.daywork.app.ui.theme.colors
import de.daywork.app.ui.theme.styledCard
import de.daywork.app.ui.theme.selectedFill
import de.daywork.app.ui.today.todaySplit
import de.daywork.core.recurrence.Occurrences
import kotlinx.datetime.atStartOfDayIn
import org.jetbrains.compose.resources.stringResource

/** Layout „Tagesband“: tabs on top instead of the rail; „Heute“ = work card, day band, „Jetzt und als Nächstes“, tasks by topic. */
@Composable
fun BoxScope.TagesbandFrame(s: ShellScope) {
    if (!s.wide) { TagesbandPhone(s); return }
    Column(Modifier.fillMaxSize()) {
        TagesbandTopBar(s)
        if (s.area == Area.TODAY) TagesbandToday(s, Modifier.weight(1f))
        else {
            WorkArea(s.ui, s.state, s.open, collapsed = true, addWork = false) { s.setArea(Area.REVIEW) }
            Box(Modifier.weight(1f).fillMaxWidth()) { AreaContent(s.area, s.ui, s.state, s.open, s.actions, wide = true, classic = false) }
        }
    }
}

@Composable
private fun TagesbandTopBar(s: ShellScope) {
    val ui = s.ui
    var menu by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
    val roomy = maxWidth >= ROOMY
    val syncText = maxWidth >= 1200.dp   // below, the tabs need the room
    Row(
        Modifier.fillMaxWidth().height(64.dp).background(colors.surface).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(10.dp).background(colors.positive, CircleShape))
        Text("DayWork", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(end = 12.dp))
        Row(Modifier.weight(1f).fillMaxHeight().horizontalScroll(rememberScrollState()).selectableGroup()) {
            for (a in Area.entries) {
                val on = a == s.area
                Column(
                    Modifier.fillMaxHeight().selectable(on, role = Role.Tab, onClick = { s.setArea(a) }).padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(stringResource(a.label), color = if (on) colors.accent else colors.ink2, style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.padding(vertical = 18.dp))
                    Box(Modifier.width(32.dp).height(3.dp).background(if (on) colors.accent else colors.surface, RoundedCornerShape(2.dp)))
                }
            }
        }
        SearchOrIcon(s, roomy)
        if (s.desktop?.miniWindowSupported == true && ui.runningTimer != null) {
            IconButton(onClick = { s.desktop.showMini() }) { Icon(Icons.Minimize, contentDescription = stringResource(Res.string.minimize)) }
        }
        NachtragenButton(s, roomy)
        SyncIndicator(ui, !syncText, s.state::syncNow) { s.open(DialogRequest.SyncDetails) }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.More, contentDescription = stringResource(Res.string.menu)) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                MoreMenuItems(ui, s.state, s.open, s.desktop, s.onFocus, null) { menu = false }
            }
        }
    }
    }
}

/** From this width on the top bars show the search field and „Nachtragen“ with text; below as icon buttons (tablet portrait). */
internal val ROOMY = 1000.dp

@Composable
internal fun SearchOrIcon(s: ShellScope, roomy: Boolean) {
    if (roomy) SearchField(s)
    else IconButton(onClick = { s.open(DialogRequest.Palette) }) { Icon(Icons.Search, contentDescription = stringResource(Res.string.search_open)) }
}

@Composable
internal fun NachtragenButton(s: ShellScope, roomy: Boolean) {
    var open by remember { mutableStateOf(false) }
    Box {
        if (roomy) Button(onClick = { open = true }, modifier = Modifier.heightIn(min = 40.dp)) {
            Icon(Icons.Add, null, Modifier.size(16.dp)); Text(stringResource(Res.string.menu_nachtragen), Modifier.padding(start = 6.dp))
        } else IconButton(onClick = { open = true }) { Icon(Icons.Add, contentDescription = stringResource(Res.string.menu_nachtragen), tint = colors.accent) }
        NachtragenMenu(open, { open = false }, s.ui.today.date, s.open)
    }
}

@Composable
private fun TagesbandToday(s: ShellScope, modifier: Modifier) {
    val ui = s.ui
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        WorkArea(ui, s.state, s.open, collapsed = false, addWork = false) { s.setArea(Area.REVIEW) }
        DayBand(ui, compact = false, onEntry = { s.open(DialogRequest.TimeEntry(it)) }, modifier = Modifier.padding(horizontal = 12.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NextCard(s, Modifier.weight(1f))
            TasksByTopic(s, Modifier.weight(1.5f))
        }
    }
}

/** Running focus and the next planned tasks (today after now, then the next days). */
@Composable
internal fun NextCard(s: ShellScope, modifier: Modifier) {
    val ui = s.ui
    val a = appearance
    val date = ui.today.date
    val nowMin = ((ui.now - date.atStartOfDayIn(ui.zone)).inWholeMinutes).toInt()
    val next = remember(ui.quests, date, nowMin) { upcoming({ Occurrences.tasksOn(ui.quests, it) }, date, nowMin) }
    Column(modifier.styledCard(a, cardRadiusDp(a), colors.surface, colors.line).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(Res.string.next_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        val task = ui.runningTask
        val timer = ui.runningTimer
        if (task != null && timer != null) {
            val ref = Occurrences.tasksOn(ui.quests, date).firstOrNull { it.task.id == task.id } ?: de.daywork.core.recurrence.DayTask(task, false)   // also a task of another day
            Row(
                Modifier.fillMaxWidth().background(colors.selectedFill, RoundedCornerShape(12.dp)).padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(ui.quests.quest(task.quest)?.name ?: stringResource(Res.string.section_other), color = colors.accent, style = MaterialTheme.typography.labelSmall)
                    Text(task.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(Format.duration(((ui.now - timer.start).inWholeMinutes).toInt(), ui.settings.hourFormat), style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = { s.actions.toggleTimer(ref) }) {
                    Icon(Icons.Pause, stringResource(Res.string.task_timer_stop, task.title), tint = colors.accent)
                }
            }
        }
        if (next.isEmpty() && task == null) Text(stringResource(Res.string.next_none), color = colors.ink2, style = MaterialTheme.typography.bodyMedium)
        for (u in next) {
            val time = Format.time(u.start, ui.settings.clock24h)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { s.open(DialogRequest.Task(u.ref)) }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Another day: its date above the time (Bastian 28.11.2026), the weekday alone is ambiguous.
                Column(Modifier.width(72.dp)) {
                    if (u.date != date) Text(Format.weekdayDate(u.date), style = MaterialTheme.typography.labelSmall, color = colors.ink2, maxLines = 1)
                    Text(time, style = MaterialTheme.typography.labelLarge)
                }
                Column(Modifier.weight(1f)) {
                    Text(u.ref.task.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    ui.quests.quest(u.ref.task.quest)?.let { Text(it.name, color = colors.ink2, style = MaterialTheme.typography.labelSmall) }
                }
            }
        }
    }
}

/** Today's tasks grouped by topic in two columns, „Sonstiges“ last (respects „Sonstiges ausblenden“). */
@Composable
internal fun TasksByTopic(s: ShellScope, modifier: Modifier, columns: Int = 2) {
    val ui = s.ui
    val a = appearance
    val date = ui.today.date
    val all = Occurrences.tasksOn(ui.quests, date)
    val (questTasks, other) = todaySplit(all, null)
    val otherName = stringResource(Res.string.section_other)
    val groups = questTasks.groupBy { it.task.quest }.toList().map { (q, ts) ->
        val quest = ui.quests.quest(q)
        Triple(quest?.name ?: otherName, quest?.let { QuestColors.color(it.color, colors.dark, colors.ink3) } ?: colors.ink3, ts)
    } + if (ui.settings.showOther && other.isNotEmpty()) listOf(Triple(otherName, colors.ink3, other)) else emptyList()
    Column(modifier.styledCard(a, cardRadiusDp(a), colors.surface, colors.line).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(Res.string.band_tasks), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        TaskInput(stringResource(Res.string.task_add), requireQuest = false, quests = ui.quests.activeQuests,
            onCreate = { t, q, top -> s.state.createTask(t, date, q, top) },
            onCreateQuest = { n -> s.state.createQuest(n, "rocket", null, "", false) })
        if (all.isEmpty()) Text(stringResource(Res.string.tasks_empty), color = colors.ink2, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (c in 0 until columns) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    groups.filterIndexed { i, _ -> i % columns == c }.forEach { (name, color, ts) ->
                        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.size(9.dp).background(color, RoundedCornerShape(3.dp)))
                            Text(name, Modifier.semantics { heading() }, style = MaterialTheme.typography.labelLarge)
                        }
                        for (t in ts) TaskCard(t, ui, s.actions, compact = true)
                    }
                }
            }
        }
    }
}

/** Phone: header with search and „Nachtragen“, compact day band, bottom bar with a raised Start/Stopp button in the middle. */
@Composable
private fun TagesbandPhone(s: ShellScope) {
    val ui = s.ui
    var nachtragen by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val title = if (s.area == Area.TODAY) stringResource(Res.string.today_title, Format.dayShortMonth(ui.today.date)) else stringResource(s.area.label)
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            SyncIndicator(ui, true, s.state::syncNow) { s.open(DialogRequest.SyncDetails) }
            IconButton(onClick = { s.open(DialogRequest.Palette) }) { Icon(Icons.Search, contentDescription = stringResource(Res.string.search_open)) }
            Box {
                IconButton(onClick = { nachtragen = true }) { Icon(Icons.Add, contentDescription = stringResource(Res.string.menu_nachtragen), tint = colors.accent) }
                NachtragenMenu(nachtragen, { nachtragen = false }, s.ui.today.date, s.open)
            }
        }
        if (s.area == Area.TODAY) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                WorkArea(ui, s.state, s.open, collapsed = false, addWork = false, startStop = false) { s.setArea(Area.REVIEW) }
                DayBand(ui, compact = true, onEntry = { s.open(DialogRequest.TimeEntry(it)) }, modifier = Modifier.padding(horizontal = 12.dp))
                NextCard(s, Modifier.fillMaxWidth().padding(horizontal = 12.dp))
                TasksByTopic(s, Modifier.fillMaxWidth().padding(horizontal = 12.dp), columns = 1)
            }
        } else {
            WorkArea(ui, s.state, s.open, collapsed = true, addWork = false, startStop = false) { s.setArea(Area.REVIEW) }
            Box(Modifier.weight(1f).fillMaxWidth()) { AreaContent(s.area, ui, s.state, s.open, s.actions, wide = false, classic = false) }
        }
        TagesbandBottomBar(s)
    }
}

@Composable
private fun TagesbandBottomBar(s: ShellScope) {
    val ui = s.ui
    var more by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().height(72.dp).background(colors.surface).selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        @Composable
        fun Item(a: Area?, label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
            val on = a != null && a == s.area
            Column(
                Modifier.weight(1f).heightIn(min = 56.dp).selectable(on, role = Role.Tab, onClick = onClick),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Icon(icon, null, tint = if (on) colors.accent else colors.ink2)
                Text(label, color = if (on) colors.accent else colors.ink2, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Item(Area.TODAY, stringResource(Area.TODAY.label), Area.TODAY.icon) { s.setArea(Area.TODAY) }
        Item(Area.PLAN, stringResource(Area.PLAN.label), Area.PLAN.icon) { s.setArea(Area.PLAN) }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { CentreStartStop(s) }
        Item(Area.QUESTS, stringResource(Area.QUESTS.label), Area.QUESTS.icon) { s.setArea(Area.QUESTS) }
        Box(Modifier.weight(1f)) {
            val moreOn = s.area == Area.CALENDAR || s.area == Area.REVIEW
            Column(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).selectable(moreOn, role = Role.Tab, onClick = { more = true }),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Icon(Icons.More, null, tint = if (moreOn) colors.accent else colors.ink2)
                Text(stringResource(Res.string.more), color = if (moreOn) colors.accent else colors.ink2, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
            DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                for (a in listOf(Area.CALENDAR, Area.REVIEW)) {
                    androidx.compose.material3.DropdownMenuItem(text = { Text(stringResource(a.label)) }, onClick = { more = false; s.setArea(a) })
                }
                MoreMenuItems(ui, s.state, s.open, s.desktop, s.onFocus, null) { more = false }
            }
        }
    }
}

/** Raised round button: stops running work, otherwise starts at the last place (Büro by default). */
@Composable
private fun CentreStartStop(s: ShellScope) {
    val ui = s.ui
    val running = ui.running != null
    var choose by remember { mutableStateOf(false) }
    // Running: stops right away. Stopped: a small menu asks for the place (Bastian 28.11.2026).
    val desc = stringResource(if (running) Res.string.stop_desc else Res.string.start_desc)
    Box {
        Box(
            Modifier.offset(y = (-14).dp).size(62.dp).background((if (running) colors.ink1 else colors.accent).copy(alpha = if (ui.pending) 0.5f else 1f), CircleShape)
                .border(4.dp, colors.bg, CircleShape)
                .clickable(enabled = !ui.pending, role = Role.Button, onClickLabel = desc) { if (running) s.state.stop() else choose = true }
                .semantics { contentDescription = desc }.testTag("tagesband-start-stop"),
            contentAlignment = Alignment.Center,
        ) {
            if (ui.pending) androidx.compose.material3.CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = if (running) colors.bg else colors.onAccent)
            else Icon(if (running) Icons.Stop else Icons.Play, null, Modifier.size(20.dp), tint = if (running) colors.bg else colors.onAccent)
        }
        androidx.compose.material3.DropdownMenu(expanded = choose && !running, onDismissRequest = { choose = false }) {
            for ((place, label) in listOf(de.daywork.core.model.Place.OFFICE to Res.string.start_office, de.daywork.core.model.Place.HOME to Res.string.start_home)) {
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    leadingIcon = { Icon(Icons.Play, null, Modifier.size(16.dp), tint = colors.accent) },
                    onClick = { choose = false; s.state.start(place) },
                )
            }
        }
    }
}

/** Search field of the top bars: opens the command palette. */
@Composable
internal fun SearchField(s: ShellScope, modifier: Modifier = Modifier) {
    Row(
        modifier.widthIn(min = 200.dp).heightIn(min = 40.dp).background(colors.bg, RoundedCornerShape(10.dp))
            .clickable(role = Role.Button) { s.open(DialogRequest.Palette) }.padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Search, null, Modifier.size(16.dp), tint = colors.ink2)
        Text(stringResource(Res.string.search_hint), color = colors.ink2, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f, fill = false))
        Text(stringResource(Res.string.search_key), color = colors.ink2, style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.border(1.dp, colors.lineStrong, RoundedCornerShape(5.dp)).padding(horizontal = 5.dp, vertical = 1.dp))
    }
}
