package de.daywork.app.ui.layout

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.vector.ImageVector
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
import de.daywork.app.ui.review.WorkReview
import de.daywork.app.ui.review.QuestReviewScreen
import androidx.compose.runtime.key
import de.daywork.app.ui.theme.DayWorkTheme
import de.daywork.app.ui.theme.appearance
import de.daywork.app.ui.theme.cardRadiusDp
import de.daywork.app.ui.theme.colors
import de.daywork.app.ui.theme.styledCard
import de.daywork.app.ui.today.TodayScreen
import de.daywork.app.ui.work.PeriodTile
import de.daywork.app.ui.work.diffColor
import de.daywork.core.model.Place
import de.daywork.core.recurrence.Occurrences
import de.daywork.core.report.PeriodKind
import org.jetbrains.compose.resources.StringResource
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource

/** Pages of the cockpit sidebar; TODAY is the dashboard, TASKS the classic „Heute“ (tasks and timeline). */
enum class CockpitPage { TODAY, WORK, CALENDAR, TASKS, PLAN, QUESTS, REVIEW }

/** The page an area (shortcuts H/P/C/Q/R, palette) selects. */
fun cockpitPage(a: Area): CockpitPage = when (a) {
    Area.TODAY -> CockpitPage.TODAY
    Area.PLAN -> CockpitPage.PLAN
    Area.CALENDAR -> CockpitPage.CALENDAR
    Area.QUESTS -> CockpitPage.QUESTS
    Area.REVIEW -> CockpitPage.REVIEW
}

/** Layout „Cockpit“: dark sidebar with the groups ZEIT and AUFGABEN, dashboard of tiles on „Heute“. */
@Composable
fun BoxScope.CockpitFrame(s: ShellScope) {
    var page by remember { mutableStateOf(cockpitPage(s.area)) }
    var work by remember { mutableStateOf(WorkView(PeriodKind.MONTH, 0)) }
    LaunchedEffect(s.area, s.navTick) { page = cockpitPage(s.area) }
    val go: (CockpitPage) -> Unit = { p ->
        if (p == CockpitPage.WORK && page != CockpitPage.WORK) work = WorkView(PeriodKind.MONTH, work.tick + 1)
        page = p
        when (p) {
            CockpitPage.TODAY -> s.setArea(Area.TODAY)
            CockpitPage.CALENDAR -> s.setArea(Area.CALENDAR)
            CockpitPage.PLAN -> s.setArea(Area.PLAN)
            CockpitPage.QUESTS -> s.setArea(Area.QUESTS)
            CockpitPage.REVIEW -> s.setArea(Area.REVIEW)
            else -> Unit
        }
    }
    val openWork: (PeriodKind) -> Unit = { k -> work = WorkView(k, work.tick + 1); page = CockpitPage.WORK }
    val c = CockpitNav(page, go, openWork, work)
    if (!s.wide) { CockpitPhone(s, c); return }
    Row(Modifier.fillMaxSize()) {
        val a = appearance
        DayWorkTheme(dark = true, appearance = a, reduceMotion = s.ui.settings.reduceMotion) { Sidebar(s, page, go) }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            CockpitHeader(s, page)
            CockpitPageContent(s, c, Modifier.weight(1f))
        }
    }
}

@Composable
private fun Sidebar(s: ShellScope, page: CockpitPage, go: (CockpitPage) -> Unit) {
    Column(Modifier.width(248.dp).fillMaxHeight().background(colors.bg).padding(horizontal = 12.dp, vertical = 16.dp).selectableGroup()) {
        Row(Modifier.padding(start = 8.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(12.dp).background(colors.positive, CircleShape))
            Text("DayWork", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        Group(Res.string.cockpit_group_overview)
        Item(CockpitPage.TODAY, stringResource(Area.TODAY.label), Area.TODAY.icon, page, go)
        Item(CockpitPage.CALENDAR, stringResource(Area.CALENDAR.label), Area.CALENDAR.icon, page, go)
        Group(Res.string.cockpit_group_time)
        Item(CockpitPage.WORK, stringResource(Res.string.review_work), Icons.Office, page, go)
        Group(Res.string.cockpit_group_tasks)
        Item(CockpitPage.PLAN, stringResource(Area.PLAN.label), Area.PLAN.icon, page, go)
        Item(CockpitPage.QUESTS, stringResource(Area.QUESTS.label), Area.QUESTS.icon, page, go)
        Item(CockpitPage.REVIEW, stringResource(Area.REVIEW.label), Area.REVIEW.icon, page, go)
        Box(Modifier.weight(1f))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { s.open(DialogRequest.Settings) }.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.More, null, Modifier.size(18.dp), tint = colors.ink2)
            Text(stringResource(Res.string.menu_settings), color = colors.ink2, style = MaterialTheme.typography.bodyMedium)
        }
        Row(Modifier.padding(start = 4.dp)) { SyncIndicator(s.ui, false, s.state::syncNow) { s.open(DialogRequest.SyncDetails) } }
    }
}

@Composable
private fun Group(text: StringResource) = Text(
    stringResource(text), Modifier.padding(start = 12.dp, top = 14.dp, bottom = 4.dp).semantics { heading() },
    color = colors.ink2, style = MaterialTheme.typography.labelSmall,
)

@Composable
private fun Item(p: CockpitPage, label: String, icon: ImageVector, page: CockpitPage, go: (CockpitPage) -> Unit) {
    val on = p == page
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).background(if (on) colors.elevated else colors.bg, RoundedCornerShape(10.dp))
            .selectable(on, role = Role.Tab) { go(p) }.padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = if (on) colors.accent else colors.ink2)
        Text(label, color = if (on) colors.ink1 else colors.ink2, style = MaterialTheme.typography.bodyMedium, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
private fun CockpitHeader(s: ShellScope, page: CockpitPage) {
    var menu by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
    val roomy = maxWidth >= ROOMY
    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 8.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val title = when (page) {
            CockpitPage.TODAY -> stringResource(Res.string.today_title, Format.dayShortMonth(s.ui.today.date))
            CockpitPage.WORK -> stringResource(Res.string.review_work)
            CockpitPage.TASKS -> stringResource(Res.string.band_tasks)
            CockpitPage.CALENDAR -> stringResource(Area.CALENDAR.label)
            CockpitPage.PLAN -> stringResource(Area.PLAN.label)
            CockpitPage.QUESTS -> stringResource(Area.QUESTS.label)
            CockpitPage.REVIEW -> stringResource(Area.REVIEW.label)
        }
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        SearchOrIcon(s, roomy)
        if (s.desktop?.miniWindowSupported == true && s.ui.runningTimer != null) {
            IconButton(onClick = { s.desktop.showMini() }) { Icon(Icons.Minimize, contentDescription = stringResource(Res.string.minimize)) }
        }
        NachtragenButton(s, roomy)
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.More, contentDescription = stringResource(Res.string.menu)) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                MoreMenuItems(s.ui, s.state, s.open, s.desktop, s.onFocus, null, showSettings = false) { menu = false }
            }
        }
    }
}
}

/** What the frame knows about navigation: the page, how to go elsewhere, and the „Arbeitszeit“ view to show. */
internal class WorkView(val kind: PeriodKind, val tick: Int)
internal class CockpitNav(val page: CockpitPage, val go: (CockpitPage) -> Unit, val openWork: (PeriodKind) -> Unit, val work: WorkView)

@Composable
private fun CockpitPageContent(s: ShellScope, c: CockpitNav, modifier: Modifier) {
    if (c.page == CockpitPage.TODAY) { CockpitToday(s, c, modifier); return }
    Column(modifier.fillMaxWidth()) {
        WorkArea(s.ui, s.state, s.open, collapsed = true, addWork = false) { c.openWork(PeriodKind.MONTH) }
        Box(Modifier.weight(1f).fillMaxWidth()) { CockpitBody(s, c, wide = true) }
    }
}

/** Everything but the dashboard; „Arbeitszeit“ and „Rückblick“ without the tab switch (no duplicates). */
@Composable
private fun CockpitBody(s: ShellScope, c: CockpitNav, wide: Boolean) {
    val ui = s.ui
    when (c.page) {
        CockpitPage.WORK -> key(c.work.kind, c.work.tick) { WorkReview(ui, wide, c.work.kind, s.open) }
        CockpitPage.REVIEW -> QuestReviewScreen(ui, wide)
        CockpitPage.TASKS -> TodayScreen(ui, s.state, s.actions, wide) { s.open(DialogRequest.TimeEntry(it)) }
        CockpitPage.CALENDAR -> AreaContent(Area.CALENDAR, ui, s.state, s.open, s.actions, wide, classic = false)
        CockpitPage.PLAN -> AreaContent(Area.PLAN, ui, s.state, s.open, s.actions, wide, classic = false)
        CockpitPage.QUESTS -> AreaContent(Area.QUESTS, ui, s.state, s.open, s.actions, wide, classic = false)
        CockpitPage.TODAY -> Unit
    }
}

/** Dashboard: ring | week (2) / focus | month | absences / tasks (2) | next. */
@Composable
internal fun CockpitToday(s: ShellScope, c: CockpitNav, modifier: Modifier, compact: Boolean = false) {
    val ui = s.ui
    val gap = 14.dp
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = if (compact) 12.dp else 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(gap)) {
        ReminderAndBanner(s)   // first, so „Arbeitest du noch?“ is never below the fold
        if (compact) {
            RingTile(s, Modifier.fillMaxWidth())
            Tile(Modifier.fillMaxWidth()) { WeekBarsTile(ui, true, { c.openWork(PeriodKind.WEEK) }) }
            MonthTile(s, c, Modifier.fillMaxWidth())
            FocusTile(s, Modifier.fillMaxWidth())
            AbsenceTile(s, Modifier.fillMaxWidth())
        } else {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(gap)) {
                RingTile(s, Modifier.weight(1f).fillMaxHeight())
                Tile(Modifier.weight(2f).fillMaxHeight()) { WeekBarsTile(ui, false, { c.openWork(PeriodKind.WEEK) }) }
            }
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(gap)) {
                FocusTile(s, Modifier.weight(1f).fillMaxHeight())
                MonthTile(s, c, Modifier.weight(1f).fillMaxHeight())
                AbsenceTile(s, Modifier.weight(1f).fillMaxHeight())
            }
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                TasksByTopic(s, Modifier.weight(2f))
                NextCard(s, Modifier.weight(1f))
            }
        }
    }
}

/** The reminder banner („Arbeitest du noch?“) must stay visible in every layout. */
@Composable
private fun ReminderAndBanner(s: ShellScope) {
    de.daywork.app.ui.work.ReminderBanner(s.ui, onContinue = s.state::dismissBanner, onStop = { s.ui.running?.let { s.open(DialogRequest.ForgottenStop(it.start)) } })
}

@Composable
private fun Tile(modifier: Modifier, content: @Composable () -> Unit) {
    val a = appearance
    Box(modifier.styledCard(a, cardRadiusDp(a), colors.surface, colors.line).padding(16.dp)) { content() }
}

@Composable
private fun RingTile(s: ShellScope, modifier: Modifier) {
    val ui = s.ui
    val t = ui.today
    val f = ui.settings.hourFormat
    Tile(modifier) { Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            DayRing(ui, 110.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (t.sollMinutes > 0) {
                    val left = t.sollMinutes - t.istMinutes
                    Text(
                        if (left > 0) stringResource(Res.string.ring_left, Format.duration(left, f)) else stringResource(Res.string.ring_over, Format.duration(-left, f)),
                        color = diffColor(t.diffMinutes), style = MaterialTheme.typography.titleSmall,
                    )
                }
                val running = ui.running
                if (running != null) {
                    val since = Format.time(running.start.toLocalDateTime(ui.zone).time, ui.settings.clock24h)
                    Text(
                        if (running.place != null) stringResource(Res.string.running_since, since, Format.place(running.place))
                        else stringResource(Res.string.running_since_no_place, since),
                        color = colors.ink2, style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedButton(onClick = s.state::stop, enabled = !ui.pending, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp), modifier = Modifier.heightIn(min = 48.dp)) {
                        Icon(Icons.Stop, null, Modifier.size(14.dp)); Text(stringResource(Res.string.stop), Modifier.padding(start = 6.dp), maxLines = 1, softWrap = false)
                    }
                } else {
                    Button(onClick = { s.state.start(Place.OFFICE) }, enabled = !ui.pending, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp), modifier = Modifier.heightIn(min = 48.dp)) {
                        Icon(Icons.Play, null, Modifier.size(14.dp)); Text(stringResource(Res.string.start_office), Modifier.padding(start = 6.dp))
                    }
                    OutlinedButton(onClick = { s.state.start(Place.HOME) }, enabled = !ui.pending, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp), modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(Res.string.start_home))
                    }
                }
            }
        }
        de.daywork.app.ui.work.Markers(ui) { s.setArea(Area.REVIEW) }
    } }
}

@Composable
private fun MonthTile(s: ShellScope, c: CockpitNav, modifier: Modifier) {
    val ui = s.ui
    val m = ui.month
    Tile(modifier.clickable(role = Role.Button) { c.openWork(PeriodKind.MONTH) }) {
        PeriodTile(Format.monthName(ui.today.date.month.ordinal + 1), m.istMinutes, m.days.sumOf { it.sollMinutes }, m.diffToDateMinutes, ui.settings.hourFormat)
    }
}

/** Running focus on the accent colour; otherwise „Kein Fokus“ and the first open task with a play button. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun FocusTile(s: ShellScope, modifier: Modifier) {
    val ui = s.ui
    val a = appearance
    val date = ui.today.date
    val today = remember(ui.quests, date) { Occurrences.tasksOn(ui.quests, date) }
    val task = ui.runningTask
    val timer = ui.runningTimer
    Column(modifier.styledCard(a, cardRadiusDp(a), colors.accent, colors.accent).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (task != null && timer != null) {
            val ref = today.firstOrNull { it.task.id == task.id } ?: de.daywork.core.recurrence.DayTask(task, false)   // also a task of another day
            Text(ui.quests.quest(task.quest)?.name ?: stringResource(Res.string.section_other), color = colors.onAccent, style = MaterialTheme.typography.labelSmall)
            Text(task.title, color = colors.onAccent, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(Format.duration(((ui.now - timer.start).inWholeMinutes).toInt(), ui.settings.hourFormat), color = colors.onAccent, style = MaterialTheme.typography.headlineMedium)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { s.actions.toggleTimer(ref) }, colors = ButtonDefaults.buttonColors(containerColor = colors.onAccent, contentColor = colors.accent), modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(Res.string.focus_pause))
                }
                TextButton(onClick = { s.actions.setDone(ref, true) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(Res.string.focus_complete), color = colors.onAccent) }
            }
        } else {
            Text(stringResource(Res.string.cockpit_focus_none), color = colors.onAccent, style = MaterialTheme.typography.titleMedium)
            today.firstOrNull { !it.task.done }?.let { first ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(first.task.title, Modifier.weight(1f), color = colors.onAccent, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    IconButton(onClick = { s.actions.toggleTimer(first) }) { Icon(Icons.Play, stringResource(Res.string.task_timer_start, first.task.title), tint = colors.onAccent) }
                }
            }
        }
    }
}

/** The next absence still to come and the last one, with „+ Eintragen“. */
@Composable
private fun AbsenceTile(s: ShellScope, modifier: Modifier) {
    val ui = s.ui
    val today = ui.today.date
    val list = ui.projection.absences
    val next = list.filter { it.toDate >= today }.minByOrNull { it.fromDate }
    val last = list.filter { it.toDate < today }.maxByOrNull { it.toDate }
    Tile(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.cockpit_absences), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleSmall)
                TextButton(onClick = { s.open(DialogRequest.Absence()) }) { Text("+ " + stringResource(Res.string.cockpit_absence_add)) }
            }
            if (next == null && last == null) Text(stringResource(Res.string.cockpit_absence_none), color = colors.ink2, style = MaterialTheme.typography.bodySmall)
            for (ab in listOfNotNull(next, last)) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).background(colors.elevated, RoundedCornerShape(10.dp))
                        .clickable(role = Role.Button) { s.open(DialogRequest.Absence(ab)) }.padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(Format.absenceKind(ab.kind), style = MaterialTheme.typography.bodyMedium)
                        val range = if (ab.fromDate == ab.toDate) Format.date(ab.fromDate) else "${Format.date(ab.fromDate)} – ${Format.date(ab.toDate)}"
                        Text("$range · " + stringResource(if (ab.credited) Res.string.credited_short else Res.string.not_credited_short), color = colors.ink2, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

/** Phone: tiles stacked, dark bottom bar „Zeit · Aufgaben · Mehr“ (Plan, Kalender, Themen, Rückblick under „Mehr“). */
@Composable
private fun CockpitPhone(s: ShellScope, c: CockpitNav) {
    val ui = s.ui
    val page = c.page
    val go = c.go
    var nachtragen by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val title = if (page == CockpitPage.TODAY) stringResource(Res.string.today_title, Format.dayShortMonth(ui.today.date)) else when (page) {
                CockpitPage.TASKS -> stringResource(Res.string.band_tasks)
                CockpitPage.WORK -> stringResource(Res.string.review_work)
                else -> stringResource(s.area.label)
            }
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            SyncIndicator(ui, true, s.state::syncNow) { s.open(DialogRequest.SyncDetails) }
            IconButton(onClick = { s.open(DialogRequest.Palette) }) { Icon(Icons.Search, contentDescription = stringResource(Res.string.search_open)) }
            Box {
                IconButton(onClick = { nachtragen = true }) { Icon(Icons.Add, contentDescription = stringResource(Res.string.menu_nachtragen), tint = colors.accent) }
                NachtragenMenu(nachtragen, { nachtragen = false }, s.ui.today.date, s.open)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (page) {
                CockpitPage.TODAY -> CockpitToday(s, c, Modifier.fillMaxSize(), compact = true)
                else -> Column(Modifier.fillMaxSize()) {
                    WorkArea(ui, s.state, s.open, collapsed = true, addWork = false) { c.openWork(PeriodKind.MONTH) }
                    Box(Modifier.weight(1f).fillMaxWidth()) { CockpitBody(s, c, wide = false) }
                }
            }
        }
        val outerDark = colors.dark
        val a = appearance
        DayWorkTheme(dark = true, appearance = a, reduceMotion = ui.settings.reduceMotion) {
            Row(Modifier.fillMaxWidth().height(64.dp).background(colors.bg).selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
                @Composable
                fun Item(on: Boolean, label: String, icon: ImageVector, onClick: () -> Unit) = Column(
                    Modifier.weight(1f).heightIn(min = 56.dp).selectable(on, role = Role.Tab, onClick = onClick),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Icon(icon, null, tint = if (on) colors.accent else colors.ink2)
                    Text(label, color = if (on) colors.accent else colors.ink2, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Item(page == CockpitPage.TODAY, stringResource(Res.string.cockpit_tab_time), Area.TODAY.icon) { go(CockpitPage.TODAY) }
                Item(page == CockpitPage.TASKS, stringResource(Res.string.band_tasks), Icons.Check) { go(CockpitPage.TASKS) }
                Box(Modifier.weight(1f)) {
                    val moreOn = page in setOf(CockpitPage.WORK, CockpitPage.PLAN, CockpitPage.CALENDAR, CockpitPage.QUESTS, CockpitPage.REVIEW)
                    Column(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp).selectable(moreOn, role = Role.Tab, onClick = { more = true }),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(Icons.More, null, tint = if (moreOn) colors.accent else colors.ink2)
                        Text(stringResource(Res.string.more), color = if (moreOn) colors.accent else colors.ink2, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                    // The menu follows the app's theme, not the dark bar.
                    DayWorkTheme(dark = outerDark, appearance = a, reduceMotion = ui.settings.reduceMotion) {
                        DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                            androidx.compose.material3.DropdownMenuItem(text = { Text(stringResource(Res.string.review_work)) }, onClick = { more = false; go(CockpitPage.WORK) })
                            for ((p, area) in listOf(CockpitPage.PLAN to Area.PLAN, CockpitPage.CALENDAR to Area.CALENDAR, CockpitPage.QUESTS to Area.QUESTS, CockpitPage.REVIEW to Area.REVIEW)) {
                                androidx.compose.material3.DropdownMenuItem(text = { Text(stringResource(area.label)) }, onClick = { more = false; go(p) })
                            }
                            MoreMenuItems(ui, s.state, s.open, s.desktop, s.onFocus, null) { more = false }
                        }
                    }
                }
            }
        }
    }
}
