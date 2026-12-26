package de.daywork.app.ui

import de.daywork.app.format.Texts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.platform.DesktopOptions
import de.daywork.app.state.AppState
import de.daywork.app.state.UiState
import de.daywork.app.state.UndoAction
import de.daywork.app.state.UndoKind
import de.daywork.app.state.UserMessage
import de.daywork.app.ui.plan.RepeatEditor
import de.daywork.app.ui.command.Command
import de.daywork.app.ui.command.CommandGroup
import de.daywork.app.ui.command.CommandPalette
import de.daywork.app.ui.command.Shortcut
import de.daywork.app.ui.command.ShortcutHelp
import de.daywork.app.ui.command.shortcutFor
import de.daywork.app.ui.tasks.TaskInput
import androidx.compose.foundation.focusable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.TextButton
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import de.daywork.app.ui.focus.FocusScreen
import de.daywork.app.ui.focus.focusTask
import de.daywork.app.ui.calendar.CalendarScreen
import de.daywork.app.ui.calendar.LogTimeDialog
import de.daywork.app.ui.calendar.TimeEntryDialog
import de.daywork.app.ui.plan.PlanScreen
import de.daywork.app.ui.plan.RecurringDialog
import de.daywork.app.ui.quests.QuestDialog
import de.daywork.app.ui.quests.QuestsScreen
import de.daywork.app.ui.tasks.QuestPickDialog
import de.daywork.app.ui.tasks.TaskActions
import de.daywork.app.ui.tasks.TaskDialog
import de.daywork.app.ui.tasks.rememberTaskActions
import de.daywork.app.ui.tasks.resolveTask
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import de.daywork.app.ui.theme.colors
import de.daywork.app.ui.layout.TagesbandFrame
import de.daywork.app.ui.layout.CockpitFrame
import de.daywork.app.platform.FilePort
import de.daywork.app.ui.transfer.CsvExportDialog
import de.daywork.app.ui.transfer.ImportDialog
import de.daywork.app.ui.transfer.PdfExportDialog
import de.daywork.app.ui.dialogs.AbsenceDialog
import de.daywork.app.ui.dialogs.AddWorkDialog
import de.daywork.app.ui.dialogs.ConflictDialog
import de.daywork.app.ui.dialogs.CorrectionConflictDialog
import de.daywork.app.ui.dialogs.ForgottenStopDialog
import de.daywork.app.ui.dialogs.SectionDialog
import de.daywork.app.ui.review.ReviewScreen
import de.daywork.app.ui.settings.SettingsDialog
import de.daywork.app.ui.today.TodayScreen
import de.daywork.app.ui.work.ReminderBanner
import de.daywork.app.ui.work.WorkCard
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

enum class Area(private val text: StringResource?, val icon: ImageVector) {
    TODAY(Res.string.area_today, Icons.Today),
    PLAN(Res.string.area_plan, Icons.Plan),
    CALENDAR(Res.string.area_calendar, Icons.Calendar),
    QUESTS(null, Icons.Quests),
    REVIEW(Res.string.area_review, Icons.Review);

    /** The name of the topics area depends on the chosen wording. */
    val label: StringResource @Composable get() = text ?: Terms.areaItems.res
}

/** Below this width: bottom bar (phone); from it on: navigation rail (tablet, desktop). */
val WIDE = 600.dp

@Composable
fun AppShell(state: AppState, dataPath: String = "", desktop: DesktopOptions? = null, keys: ShellKeys? = null, initialArea: Area = Area.TODAY, files: FilePort? = null) {
    val ui by state.ui.collectAsState()
    CompositionLocalProvider(LocalTerm provides ui.settings.term) { AppShellContent(state, dataPath, desktop, keys, initialArea, files) }
}

@Composable
private fun AppShellContent(state: AppState, dataPath: String, desktop: DesktopOptions?, keys: ShellKeys?, initialArea: Area, files: FilePort?) {
    val ui by state.ui.collectAsState()
    var area by remember { mutableStateOf(initialArea) }
    var navTick by remember { mutableStateOf(0) }
    // Every navigation counts, even to the area already shown (layouts with own pages, e.g. Cockpit „Woche“, follow it).
    val goArea: (Area) -> Unit = { area = it; navTick++ }
    var dialog by remember { mutableStateOf<DialogRequest?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val open: (DialogRequest) -> Unit = { dialog = it }
    var focusOn by remember { mutableStateOf<de.daywork.core.recurrence.DayTask?>(null) }
    var focusOpen by remember { mutableStateOf(false) }
    val actions = rememberTaskActions(
        state, { state.ui.value },
        open = { dialog = DialogRequest.Task(it) }, repeat = { dialog = DialogRequest.Repeat(it) },
        changeQuest = { dialog = DialogRequest.QuestPick(it) }, focus = { focusOn = it; focusOpen = true },
    )
    val taskRequest by state.taskRequest.collectAsState()
    LaunchedEffect(taskRequest) {
        val t = taskRequest ?: return@LaunchedEffect
        focusOpen = false
        dialog = DialogRequest.Task(t)
        state.taskRequestDone()
    }
    val focusRequest by state.focusRequest.collectAsState()
    LaunchedEffect(focusRequest) {
        val t = focusRequest ?: return@LaunchedEffect
        dialog = null
        focusOn = t
        focusOpen = true
        state.focusRequestDone()
    }
    val undoLabel = stringResource(Res.string.undo)
    val undoTexts = undoTexts()
    LaunchedEffect(ui.undo) {
        val u = ui.undo ?: return@LaunchedEffect
        val r = snackbar.showSnackbar(undoTexts(u), actionLabel = undoLabel, duration = SnackbarDuration.Short)
        if (r == SnackbarResult.ActionPerformed) state.undo()
    }

    LaunchedEffect(ui.message) {
        val m = ui.message ?: return@LaunchedEffect
        snackbar.showSnackbar(getString(messageText(m)))
        state.dismissMessage()
    }
    val commands = shellCommands(ui, state, open, goArea, { focusOpen = true })
    val typing = remember { mutableStateOf<Any?>(null) }
    val handleKey: (KeyEvent) -> Boolean = handle@{ e ->
        if (e.type != KeyEventType.KeyDown) return@handle false
        val sc = shortcutFor(e.key, e.isCtrlPressed || e.isMetaPressed, e.isShiftPressed, typing = typing.value != null, hasTask = actions.current.value != null)
            ?: return@handle false
        val t = actions.current.value
        when (sc) {
            Shortcut.PALETTE -> if (state.importer.open) return@handle false else dialog = DialogRequest.Palette
            Shortcut.ESCAPE -> when {
                state.importer.open -> return@handle false   // its own dialog asks before closing
                dialog != null -> dialog = null
                focusOpen -> focusOpen = false
                else -> return@handle false
            }
            else -> if (dialog != null || focusOpen || state.importer.open) return@handle false else when (sc) {
                Shortcut.NEW_TASK -> dialog = DialogRequest.NewTask
                Shortcut.FOCUS -> focusOpen = true
                Shortcut.GO_TODAY -> goArea(Area.TODAY)
                Shortcut.GO_PLAN -> goArea(Area.PLAN)
                Shortcut.GO_CALENDAR -> goArea(Area.CALENDAR)
                Shortcut.GO_QUESTS -> goArea(Area.QUESTS)
                Shortcut.GO_REVIEW -> goArea(Area.REVIEW)
                Shortcut.TOGGLE_OTHER -> state.updateSettings { it.copy(showOther = !it.showOther) }
                Shortcut.HELP -> dialog = DialogRequest.Help
                Shortcut.UNDO -> state.undo()
                Shortcut.SETTINGS -> dialog = DialogRequest.Settings
                Shortcut.TASK_TIMER -> t?.let { actions.toggleTimer(it) }
                Shortcut.TASK_DONE -> t?.let { actions.setDone(it, !it.task.done) }
                Shortcut.TASK_TODAY -> t?.let { actions.moveToday(it, ui.today.date) }
                Shortcut.TASK_TOMORROW -> t?.let { actions.moveTomorrow(it, ui.today.date) }
                Shortcut.TASK_NEXT_WEEK -> t?.let { actions.moveNextWeek(it) }
                Shortcut.TASK_DELETE -> t?.let { actions.delete(it); actions.current.value = null }
                else -> return@handle false
            }
        }
        true
    }
    keys?.handle = handleKey
    val rootFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { rootFocus.requestFocus() } }

    LaunchedEffect(ui.forgottenStop, state.importer.open) {
        // Not on top of an import (the app resumes after the system file dialog); asked once that is closed.
        ui.forgottenStop?.let { if (dialog == null && !state.importer.open) dialog = DialogRequest.ForgottenStop(it) }
    }

    androidx.compose.runtime.CompositionLocalProvider(LocalTyping provides typing) {
    BoxWithConstraints(
        Modifier.fillMaxSize().background(colors.bg).windowInsetsPadding(WindowInsets.safeDrawing)
            .focusRequester(rootFocus).focusable().onKeyEvent(handleKey),
    ) {
        val wide = maxWidth >= WIDE
        val shell = ShellScope(ui, state, area, goArea, open, actions, desktop, wide, navTick) { focusOpen = true }
        when (ui.settings.layout) {
            de.daywork.app.settings.AppLayout.CLASSIC -> ClassicFrame(shell)
            de.daywork.app.settings.AppLayout.TAGESBAND -> TagesbandFrame(shell)
            de.daywork.app.settings.AppLayout.COCKPIT -> CockpitFrame(shell)
        }
        AppSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 88.dp))
        if (focusOpen) FocusScreen(focusOn ?: focusTask(ui.quests, ui.runningTimer, ui.today.date), ui, state, actions) { focusOpen = false; focusOn = null }
        CompositionLocalProvider(LocalSnackbar provides snackbar) {
            DialogHost(dialog, ui, state, dataPath, desktop, files, open, actions, commands) { dialog = null }
        }
        if (state.importer.open) ImportDialog(state.importer, files, ui.settings.clock24h)
        state.updates?.let { UpdateDialog(it) }
    }
    }
}

/** The app's snackbar, for full-screen dialogs that would hide it. */
internal val LocalSnackbar = staticCompositionLocalOf<SnackbarHostState?> { null }

@Composable
internal fun AppSnackbarHost(state: SnackbarHostState, modifier: Modifier) = SnackbarHost(state, modifier) {
    // Snackbars are dark in both themes: the action uses the gold of the dark theme (contrast > 7:1 there).
    androidx.compose.material3.Snackbar(it, actionColor = de.daywork.app.ui.theme.DarkColors.accent)
}

@Composable
internal fun TopBar(ui: UiState, area: Area, state: AppState, open: (DialogRequest) -> Unit, desktop: DesktopOptions?, compact: Boolean, onFocus: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var nachtragen by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val title = if (area == Area.TODAY) stringResource(Res.string.today_title, Format.dayShortMonth(ui.today.date))
        else stringResource(area.label)
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        SyncIndicator(ui, compact, state::syncNow) { open(DialogRequest.SyncDetails) }
        if (desktop?.miniWindowSupported == true && ui.runningTimer != null) {
            IconButton(onClick = { desktop.showMini() }) { Icon(Icons.Minimize, contentDescription = stringResource(Res.string.minimize)) }
        }
        IconButton(onClick = { open(DialogRequest.Palette) }) { Icon(Icons.Search, contentDescription = stringResource(Res.string.search_open)) }
        if (!compact) Box(Modifier.padding(horizontal = 4.dp)) {
            Button(onClick = { nachtragen = true }, modifier = Modifier.heightIn(min = 40.dp)) {
                Icon(Icons.Add, null, Modifier.size(16.dp)); Text(stringResource(Res.string.menu_nachtragen), Modifier.padding(start = 6.dp))
                Icon(Icons.ExpandMore, null, Modifier.padding(start = 2.dp).size(16.dp))
            }
            NachtragenMenu(nachtragen, { nachtragen = false }, ui.today.date, open)
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.More, contentDescription = stringResource(Res.string.menu)) }
            if (compact) NachtragenMenu(nachtragen, { nachtragen = false }, ui.today.date, open)
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                MoreMenuItems(ui, state, open, desktop, onFocus, if (compact) ({ nachtragen = true }) else null) { menu = false }
            }
        }
    }
}

/** Items of the ⋯ menu, shared by every layout; [onNachtragen] adds „Nachtragen“ (phone). */
@Composable
internal fun MoreMenuItems(ui: UiState, state: AppState, open: (DialogRequest) -> Unit, desktop: DesktopOptions?, onFocus: () -> Unit, onNachtragen: (() -> Unit)?, showSettings: Boolean = true, close: () -> Unit) {
    DropdownMenuItem(text = { Text(stringResource(Res.string.menu_sync_details)) }, onClick = { close(); open(DialogRequest.SyncDetails) })
    DropdownMenuItem(text = { Text(stringResource(Res.string.menu_focus_mode)) }, onClick = { close(); onFocus() })
    if (onNachtragen != null) DropdownMenuItem(text = { Text(stringResource(Res.string.menu_nachtragen)) }, onClick = { close(); onNachtragen() })
    DropdownMenuItem(text = { Text(stringResource(Res.string.menu_manual)) }, onClick = { close(); open(DialogRequest.Manual) })
    if (showSettings) DropdownMenuItem(text = { Text(stringResource(Res.string.menu_settings)) }, onClick = { close(); open(DialogRequest.Settings) })
    if (desktop != null) DropdownMenuItem(text = { Text(stringResource(Res.string.menu_quit)) }, onClick = { close(); desktop.quit() })
}

/** Work card on top of every area plus the reminder banner. */
@Composable
internal fun WorkArea(ui: UiState, state: AppState, open: (DialogRequest) -> Unit, collapsed: Boolean, addWork: Boolean = true, startStop: Boolean = true, openDay: () -> Unit) {
    WorkCard(ui, collapsed, onStart = state::start, onStop = state::stop, onOpenDay = openDay, onAddWork = if (addWork) ({ open(DialogRequest.AddWork()) }) else null, startStop = startStop)
    ReminderBanner(ui, onContinue = state::dismissBanner, onStop = { ui.running?.let { open(DialogRequest.ForgottenStop(it.start)) } })
}

@Composable
internal fun AreaContent(area: Area, ui: UiState, state: AppState, open: (DialogRequest) -> Unit, actions: TaskActions, wide: Boolean, classic: Boolean = true) {
    when (area) {
        Area.TODAY -> TodayScreen(ui, state, actions, wide) { open(DialogRequest.TimeEntry(it)) }
        Area.CALENDAR -> CalendarScreen(ui, state, wide, onEntry = { open(DialogRequest.TimeEntry(it)) }, onLogTime = { open(DialogRequest.LogTime(it)) }, onTask = { open(DialogRequest.Task(it)) }, showLogTime = classic)
        Area.QUESTS -> QuestsScreen(ui, state, showNewButton = classic) { open(DialogRequest.Quest(it)) }
        Area.PLAN -> PlanScreen(ui, state, actions, wide) { open(DialogRequest.Recurring) }
        Area.REVIEW -> ReviewScreen(ui, wide, open = open)
    }
}

@Composable
private fun DialogHost(
    dialog: DialogRequest?, ui: UiState, state: AppState, dataPath: String, desktop: DesktopOptions?, files: FilePort?,
    open: (DialogRequest) -> Unit, actions: TaskActions, commands: List<Command>, close: () -> Unit,
) {
    when (dialog) {
        is DialogRequest.Task -> androidx.compose.runtime.key(dialog.ref.task.id) {
            TaskDialog(dialog.ref, ui, state, actions, onRepeat = { open(DialogRequest.Repeat(it)) }, onEntry = { open(DialogRequest.TimeEntry(it.id)) }, onDismiss = close)
        }
        DialogRequest.Palette -> CommandPalette(commands, onDismiss = close)
        DialogRequest.Help -> ShortcutHelp(onDismiss = close)
        DialogRequest.NewTask -> NewTaskDialog(ui, state, onDismiss = close)
        is DialogRequest.TimeEntry -> TimeEntryDialog(dialog.timer, ui, state, onDismiss = close)
        is DialogRequest.LogTime -> LogTimeDialog(ui, state, dialog.date, onDismiss = close)
        DialogRequest.Recurring -> RecurringDialog(ui, state, onEdit = { open(DialogRequest.RepeatRule(it.id)) }, onDismiss = close)
        is DialogRequest.RepeatRule -> ui.quests.recurrences[dialog.id]?.takeIf { !it.deleted }?.let { rule ->
            RepeatEditor(rule, rule.start, rule.time,
                onSave = { r -> state.saveRecurrence(rule.id, rule.title, rule.quest, r.every, r.unit, r.start, r.end, r.pin, rule.description, r.time) },
                onRemove = { state.deleteRecurrence(rule.id) }, onDismiss = close)
        } ?: close()
        is DialogRequest.Quest -> QuestDialog(dialog.existing, ui, state, onDismiss = close)
        is DialogRequest.QuestPick -> QuestPickDialog(dialog.ref, ui, state, onDismiss = close)
        is DialogRequest.Repeat -> {
            val t = resolveTask(ui, dialog.ref)
            val rule = t?.task?.recurrence?.let { ui.quests.recurrences[it] }?.takeIf { !it.deleted }
            if (t == null) close()
            else if (rule != null) RepeatEditor(rule, t.task.date, rule.time,
                onSave = { r -> state.saveRecurrence(rule.id, rule.title, rule.quest, r.every, r.unit, r.start, r.end, r.pin, rule.description, r.time) },
                onRemove = { state.deleteRecurrence(rule.id) }, onDismiss = close)
            else RepeatEditor(null, t.task.date, t.task.time, onSave = { r -> state.makeRecurring(t, r.every, r.unit, r.end, r.pin, r.time) }, onRemove = null, onDismiss = close)
        }
        null -> Unit
        DialogRequest.Manual -> de.daywork.app.platform.ManualHost(close)
        DialogRequest.SyncDetails -> SyncDetailsDialog(ui, onSyncNow = { state.syncNow(); close() }, onDismiss = close)
        is DialogRequest.AddWork -> AddWorkDialog(ui, dialog.date, onSave = state::addPast, onDismiss = close)
        is DialogRequest.Section -> ui.projection.sections.firstOrNull { it.id == dialog.id }?.let { s ->
            SectionDialog(s, ui, onSave = { a, b, p, c -> state.correct(s.id, a, b, p, c) }, onVoid = { state.void(s.id, it) }, onDismiss = close)
        } ?: close()
        is DialogRequest.OverlapConflict -> ConflictDialog(dialog.conflict, ui, onResolve = { r, k -> state.resolve(dialog.conflict, r, k) }, onDismiss = close)
        is DialogRequest.CorrectionConflict -> ui.projection.sections.firstOrNull { it.id == dialog.section }?.let { s ->
            CorrectionConflictDialog(s, ui, onEdit = { open(DialogRequest.Section(s.id)) }, onDismiss = close)
        } ?: close()
        is DialogRequest.ForgottenStop -> ForgottenStopDialog(dialog.start, ui,
            onSet = { state.finishForgotten(it); close() }, onKeep = { state.keepRunning(); close() })
        is DialogRequest.Absence -> AbsenceDialog(dialog.existing, ui.today.date, dialog.initialKind,
            onSave = { state.saveAbsence(it.id, it.kind, it.from, it.to, it.scope, it.credited, it.note) },
            onVoid = { dialog.existing?.let { state.voidAbsence(it.id) } }, onDismiss = close)
        is DialogRequest.ExportCsv -> CsvExportDialog(ui, state, files, dialog.from, dialog.to, onDismiss = close)
        is DialogRequest.ExportPdf -> PdfExportDialog(ui, state, files, dialog.month, onDismiss = close)
        DialogRequest.Settings -> SettingsDialog(ui, state, dataPath, desktop, onImport = { close(); state.importer.start() }, onExportCsv = { open(exportCsvRequest(ui)) }, onExportPdf = { open(DialogRequest.ExportPdf(ui.today.date)) }, onDismiss = close)
    }
}

/** Desktop: the window forwards key events no field consumed (when nothing in the shell has focus). */
class ShellKeys { var handle: (KeyEvent) -> Boolean = { false } }

/** Phone "+" (spec 7.2): new task, absence, add work, log time. */
@Composable
internal fun PlusButton(modifier: Modifier, ui: UiState, open: (DialogRequest) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box(modifier) {
        FloatingActionButton(onClick = { menu = true }, containerColor = colors.accent, contentColor = colors.onAccent) {
            Icon(Icons.Add, stringResource(Res.string.plus_open))
        }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem(text = { Text(stringResource(Res.string.cmd_new_task)) }, onClick = { menu = false; open(DialogRequest.NewTask) })
            DropdownMenuItem(text = { Text(stringResource(Res.string.menu_absence)) }, onClick = { menu = false; open(DialogRequest.Absence()) })
            DropdownMenuItem(text = { Text(stringResource(Res.string.menu_add_work)) }, onClick = { menu = false; open(DialogRequest.AddWork()) })
            DropdownMenuItem(text = { Text(stringResource(Res.string.cal_log_time)) }, onClick = { menu = false; open(DialogRequest.LogTime(ui.today.date)) })
        }
    }
}

/** "Neue Aufgabe" (N, "+"): one input for today, `#` assigns a quest. */
@Composable
private fun NewTaskDialog(ui: UiState, state: AppState, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.new_task_title)) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
        text = {
            TaskInput(stringResource(Res.string.task_add), requireQuest = false, quests = ui.quests.activeQuests,
                onCreate = { t, q, top -> state.createTask(t, ui.today.date, q, top); onDismiss() },
                onCreateQuest = { n -> state.createQuest(n, "rocket", null, "", false) },
                label = stringResource(Res.string.new_task_field))
        },
    )
}

/** Everything the palette offers (Quest §3.8 plus DayWork's work-time actions) and the task search. */
@Composable
private fun shellCommands(ui: UiState, state: AppState, open: (DialogRequest) -> Unit, go: (Area) -> Unit, focus: () -> Unit): List<Command> {
    val a = CommandGroup.ACTIONS
    val result = mutableListOf(
        Command("new-task", stringResource(Res.string.cmd_new_task), a, "N") { open(DialogRequest.NewTask) },
        Command("new-quest", stringResource(Terms.itemNew.res), a, null) { open(DialogRequest.Quest(null)) },
        Command("recurring", stringResource(Res.string.cmd_recurring), a, null) { open(DialogRequest.Recurring) },
        Command("other", stringResource(Res.string.cmd_toggle_other), a, "V") { state.updateSettings { it.copy(showOther = !it.showOther) } },
        Command("focus", stringResource(Res.string.menu_focus_mode), a, "F") { focus() },
    )
    if (ui.running == null) {
        result += Command("start-office", stringResource(Res.string.cmd_start_office), a, null) { state.start(de.daywork.core.model.Place.OFFICE) }
        result += Command("start-home", stringResource(Res.string.cmd_start_home), a, null) { state.start(de.daywork.core.model.Place.HOME) }
    } else result += Command("stop", stringResource(Res.string.cmd_stop), a, null) { state.stop() }
    result += listOf(
        Command("add-work", stringResource(Res.string.menu_add_work), a, null) { open(DialogRequest.AddWork()) },
        Command("absence", stringResource(Res.string.menu_absence), a, null) { open(DialogRequest.Absence()) },
        Command("log-time", stringResource(Res.string.cal_log_time), a, null) { open(DialogRequest.LogTime(ui.today.date)) },
        Command("import", stringResource(Res.string.import_open), a, null) { state.importer.start() },
        Command("export-csv", stringResource(Res.string.export_csv_open), a, null) { open(exportCsvRequest(ui)) },
        Command("export-pdf", stringResource(Res.string.export_pdf_open), a, null) { open(DialogRequest.ExportPdf(ui.today.date)) },
        Command("sync", stringResource(Res.string.menu_sync_now), a, null) { state.syncNow() },
        Command("shortcuts", stringResource(Res.string.cmd_shortcuts), a, "?") { open(DialogRequest.Help) },
        Command("theme", stringResource(Res.string.cmd_theme), a, null) {
            state.updateSettings { s -> s.copy(themeMode = de.daywork.app.settings.ThemeMode.entries[(s.themeMode.ordinal + 1) % de.daywork.app.settings.ThemeMode.entries.size]) }
        },
    )
    val keys = mapOf(Area.TODAY to "H", Area.PLAN to "P", Area.CALENDAR to "C", Area.QUESTS to "Q", Area.REVIEW to "R")
    for (area in Area.entries) {
        val label = stringResource(area.label)
        result += Command("go-$area", label, CommandGroup.GO_TO, keys[area]) { go(area) }
    }
    result += Command("go-settings", stringResource(Res.string.cmd_settings), CommandGroup.GO_TO, "${Texts.ctrl}+,") { open(DialogRequest.Settings) }
    for (q in ui.quests.activeQuests) result += Command("quest-${q.id.value}", q.name, CommandGroup.QUESTS, null) { open(DialogRequest.Quest(q)) }
    val today = ui.today.date
    val tasks = de.daywork.core.recurrence.Occurrences.tasksBetween(ui.quests, today.minus(60, kotlinx.datetime.DateTimeUnit.DAY), today.plus(60, kotlinx.datetime.DateTimeUnit.DAY))
        .values.flatten().distinctBy { it.task.id }
    for (t in tasks) result += Command("task-${t.task.id.value}", t.task.title, CommandGroup.TASKS, Format.dayShort(t.task.date)) { open(DialogRequest.Task(t)) }
    return result
}

/** Without a chosen period: this month. */
private fun exportCsvRequest(ui: UiState) = DialogRequest.ExportCsv(ui.month.from, ui.month.to)

/** Toast text per undo kind (Quest: "Aufgabe gelöscht · Rückgängig"). */
@Composable
private fun undoTexts(): (UndoAction) -> String {
    val deleted = stringResource(Res.string.undo_task_deleted)
    val questDeleted = stringResource(Terms.undoItemDeleted.res)
    val entryDeleted = stringResource(Res.string.undo_entry_deleted)
    val today = stringResource(Res.string.undo_moved_today, "%s")
    val tomorrow = stringResource(Res.string.undo_moved_tomorrow, "%s")
    val week = stringResource(Res.string.undo_moved_next_week, "%s")
    val moved = stringResource(Res.string.undo_moved, "%s")
    val done = stringResource(Res.string.undo_done, "%s")
    val ruleDeleted = stringResource(Res.string.undo_rule_deleted)
    return { u ->
        when (u.kind) {
            UndoKind.TASK_DELETED -> deleted
            UndoKind.QUEST_DELETED -> questDeleted
            UndoKind.ENTRY_DELETED -> entryDeleted
            UndoKind.MOVED_TODAY -> today.replace("%s", u.title)
            UndoKind.MOVED_TOMORROW -> tomorrow.replace("%s", u.title)
            UndoKind.MOVED_NEXT_WEEK -> week.replace("%s", u.title)
            UndoKind.MOVED -> moved.replace("%s", u.title)
            UndoKind.DONE -> done.replace("%s", u.title)
            UndoKind.RULE_DELETED -> ruleDeleted
        }
    }
}

fun messageText(m: UserMessage): StringResource = when (m) {
    UserMessage.END_BEFORE_START -> Res.string.msg_end_before_start
    UserMessage.END_IN_FUTURE -> Res.string.msg_end_in_future
    UserMessage.INVALID_INPUT -> Res.string.msg_invalid
    UserMessage.WRITE_FAILED -> Res.string.msg_write_failed
    UserMessage.EXPORT_SAVED -> Res.string.export_saved
    UserMessage.DATA_FALLBACK -> Res.string.data_fallback
    UserMessage.QUIET_FAILED -> Res.string.msg_quiet_failed
    UserMessage.PROTECTION_FAILED -> Res.string.msg_protection_failed
    UserMessage.BROWSER_OPENED -> Res.string.msg_browser_opened
    UserMessage.EXPORT_FAILED -> Res.string.export_failed
    UserMessage.SAVED -> Res.string.msg_saved
    UserMessage.OVERLAPS_WORK -> Res.string.msg_overlaps_work
}
