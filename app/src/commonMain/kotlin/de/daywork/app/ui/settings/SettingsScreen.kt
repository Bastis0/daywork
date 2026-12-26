package de.daywork.app.ui.settings

import androidx.compose.material3.FilterChip
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.FlowRow
import de.daywork.app.format.Language
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import de.daywork.app.ui.AppSnackbarHost
import de.daywork.app.ui.LocalSnackbar
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.ui.Terms
import de.daywork.app.ui.res
import de.daywork.app.platform.DesktopOptions
import de.daywork.app.settings.HourFormat
import de.daywork.app.settings.Term
import de.daywork.app.settings.ThemeMode
import de.daywork.app.settings.Appearance
import de.daywork.app.settings.AppLayout
import de.daywork.app.state.AppState
import de.daywork.app.state.UiState
import de.daywork.app.ui.Icons
import de.daywork.app.ui.WIDE
import de.daywork.app.ui.dialogs.InputField
import de.daywork.app.ui.dialogs.parseDateInput
import de.daywork.app.ui.dialogs.parseTimeInput
import de.daywork.app.ui.review.Segmented
import de.daywork.app.ui.theme.colors
import de.daywork.core.AppInfo
import de.daywork.core.model.State
import kotlinx.datetime.TimeZone
import org.jetbrains.compose.resources.stringResource

/** Settings as a full-size dialog (phone: full screen; wide: two columns). */
@Composable
fun SettingsDialog(ui: UiState, state: AppState, dataPath: String, desktop: DesktopOptions?, onImport: () -> Unit, onExportCsv: () -> Unit, onExportPdf: () -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(colors.bg)) {
            SettingsScreen(ui, state, dataPath, desktop, onImport, onExportCsv, onExportPdf, onDismiss)
            // The shell's snackbar is behind this dialog: messages ("Im Browser geöffnet", failures) show here too.
            LocalSnackbar.current?.let { AppSnackbarHost(it, Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp)) }
        }
    }
}

@Composable
fun SettingsScreen(ui: UiState, state: AppState, dataPath: String, desktop: DesktopOptions? = null, onImport: () -> Unit = {}, onExportCsv: () -> Unit = {}, onExportPdf: () -> Unit = {}, onClose: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= WIDE * 1.5f
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.settings_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f).semantics { heading() })
                IconButton(onClick = onClose) { Icon(Icons.Close, stringResource(Res.string.close)) }
            }
            val left: @Composable () -> Unit = {
                GeneralSection(ui, state)
                QuestSection(ui, state)
                ScheduleSection(ui, state)
                ReminderSection(ui, state)
            }
            val right: @Composable () -> Unit = {
                SyncSection(ui, state)
                de.daywork.app.ui.transfer.TransferSection(onImport, onExportCsv, onExportPdf)
                if (desktop != null) DesktopSection(desktop, ui, state)
                AboutSection(ui, state, dataPath)
            }
            if (wide) Row(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) { left() }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) { right() }
            } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                left(); right()
            }
        }
    }
}

@Composable
fun SettingsGroup(title: String, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Column(Modifier.fillMaxWidth().background(colors.surface, shape).border(1.dp, colors.line, shape).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        content()
    }
}

@Composable
fun Label(text: String) = Text(text, style = MaterialTheme.typography.labelMedium, color = colors.ink2)

@Composable
fun SwitchRow(text: String, note: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(text)
            if (note != null) Text(note, color = colors.ink2, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** Own name, as for the other languages. */
private const val OBERPFAELZISCH = "Oberpf\u00E4lzisch"

@Composable
private fun GeneralSection(ui: UiState, state: AppState) {
    val s = ui.settings
    SettingsGroup(stringResource(Res.string.settings_general)) {
        Label(stringResource(Res.string.settings_language))
        val languages = listOf(null to stringResource(Res.string.language_device), Language.DE to "Deutsch", Language.EN to "English", Language.CS to "Čeština", Language.BAR to OBERPFAELZISCH)
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((l, name) in languages) FilterChip(s.language == l, { state.updateSettings { it.copy(language = l) } }, { Text(name) })
        }
        Label(stringResource(Res.string.settings_term))
        Segmented(Term.entries.map { it to stringResource(Terms.taskItem.of(it)) }, s.term, { t -> state.updateSettings { it.copy(term = t) } })
        Label(stringResource(Res.string.settings_layout))
        Segmented(
            listOf(AppLayout.CLASSIC to stringResource(Res.string.layout_classic), AppLayout.TAGESBAND to stringResource(Res.string.layout_tagesband),
                AppLayout.COCKPIT to stringResource(Res.string.layout_cockpit)),
            s.layout, { l -> state.updateSettings { it.copy(layout = l) } },
        )
        Label(stringResource(Res.string.settings_theme))
        Segmented(
            listOf(ThemeMode.SYSTEM to stringResource(Res.string.theme_system), ThemeMode.DARK to stringResource(Res.string.theme_dark),
                ThemeMode.LIGHT to stringResource(Res.string.theme_light)),
            s.themeMode, { m -> state.updateSettings { it.copy(themeMode = m) } },
        )
        Label(stringResource(Res.string.settings_card_style))
        Segmented(
            listOf(Appearance.WEICH to stringResource(Res.string.appearance_weich), Appearance.RUHIG to stringResource(Res.string.appearance_ruhig)),
            s.appearance, { a -> state.updateSettings { it.copy(appearance = a) } },
        )
        Label(stringResource(Res.string.settings_hour_format))
        Segmented(listOf(HourFormat.CLOCK to "7:36", HourFormat.DECIMAL to Format.duration(456, HourFormat.DECIMAL)), s.hourFormat, { h -> state.updateSettings { it.copy(hourFormat = h) } })
        Label(stringResource(Res.string.settings_clock_format))
        Segmented(listOf(true to stringResource(Res.string.clock_24), false to stringResource(Res.string.clock_12)), s.clock24h,
            { c -> state.updateSettings { it.copy(clock24h = c) } })
        ZonePicker(ui, state)
        SwitchRow(stringResource(Res.string.settings_reduce_motion), null, s.reduceMotion) { v -> state.updateSettings { it.copy(reduceMotion = v) } }
    }
}

@Composable
private fun ZonePicker(ui: UiState, state: AppState) {
    var query by remember { mutableStateOf("") }
    Label(stringResource(Res.string.settings_zone))
    val device = TimeZone.currentSystemDefault().id
    Text(ui.settings.zoneId ?: stringResource(Res.string.settings_zone_device, device))
    InputField(stringResource(Res.string.settings_zone_search), query, { query = it }, null)
    if (query.length >= 2) {
        val matches = remember(query) { TimeZone.availableZoneIds.filter { it.contains(query, ignoreCase = true) }.sorted().take(8) }
        Column {
            TextButton(onClick = { state.updateSettings { it.copy(zoneId = null) }; query = "" }) { Text(stringResource(Res.string.settings_zone_device, device)) }
            for (z in matches) TextButton(onClick = { state.updateSettings { it.copy(zoneId = z) }; query = "" }) { Text(z) }
        }
    }
}

@Composable
private fun ScheduleSection(ui: UiState, state: AppState) {
    var adding by remember { mutableStateOf(false) }
    SettingsGroup(stringResource(Res.string.settings_work)) {
        Label(stringResource(Res.string.settings_schedule))
        val rules = ui.projection.schedule.sortedByDescending { it.validFrom }
        if (rules.isEmpty()) Text(stringResource(Res.string.settings_schedule_default))
        for (r in rules) Text(stringResource(Res.string.settings_schedule_rule, Format.date(r.validFrom), Format.weekSchedule(r.minutesMonToSun), Format.stateName(r.state)))
        Text(stringResource(Res.string.settings_schedule_hint), color = colors.ink2, style = MaterialTheme.typography.bodySmall)
        if (!adding) OutlinedButton(onClick = { adding = true }) { Text(stringResource(Res.string.settings_schedule_new)) }
        else NewRuleForm(ui, rules.firstOrNull()?.minutesMonToSun, rules.firstOrNull()?.state ?: State.NW,
            onSave = { from, mins, st -> state.setSchedule(from, mins, st); adding = false }, onCancel = { adding = false })
    }
}

@Composable
private fun NewRuleForm(ui: UiState, base: List<Int>?, baseState: State, onSave: (kotlinx.datetime.LocalDate, List<Int>, State) -> Unit, onCancel: () -> Unit) {
    val days = Format.weekdaysShort
    var validFrom by remember { mutableStateOf(Format.date(ui.today.date)) }
    val values = remember { (base ?: listOf(480, 480, 480, 480, 480, 0, 0)).map { mutableStateOf(Format.duration(it, HourFormat.CLOCK)) } }
    var st by remember { mutableStateOf(baseState) }
    var menu by remember { mutableStateOf(false) }
    var dateErr by remember { mutableStateOf(false) }
    var valueErr by remember { mutableStateOf(false) }
    InputField(stringResource(Res.string.settings_schedule_valid_from), validFrom, { validFrom = it; dateErr = false }, if (dateErr) stringResource(Res.string.date_invalid) else null)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        days.forEachIndexed { i, d -> InputField(d, values[i].value, { values[i].value = it; valueErr = false }, null, numeric = true, modifier = Modifier.weight(1f)) }
    }
    if (valueErr) Text(stringResource(Res.string.settings_schedule_invalid), color = colors.negative, style = MaterialTheme.typography.bodySmall)
    Label(stringResource(Res.string.settings_schedule_state))
    Box {
        OutlinedButton(onClick = { menu = true }) { Text(Format.stateName(st)) }
        DropdownMenu(menu, { menu = false }) {
            State.entries.sortedBy { Format.stateName(it) }.forEach { s ->
                DropdownMenuItem(text = { Text(Format.stateName(s)) }, onClick = { st = s; menu = false })
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        androidx.compose.material3.Button(onClick = {
            val from = parseDateInput(validFrom, ui.today.date.year)
            val mins = values.map { v -> parseHours(v.value) }
            dateErr = from == null
            valueErr = mins.any { it == null }
            if (from != null && mins.all { it != null }) onSave(from, mins.map { it!! }, st)
        }) { Text(stringResource(Res.string.save)) }
        TextButton(onClick = onCancel) { Text(stringResource(Res.string.cancel)) }
    }
}

/** `8`, `8:00`, `7:30`, `0` → minutes 0..1440; null otherwise. */
fun parseHours(text: String): Int? {
    val s = text.trim()
    if (s == "24" || s == "24:00") return 1440
    if (Regex("""\d{1,2}""").matches(s)) return s.toInt().takeIf { it in 0..24 }?.times(60)
    return parseTimeInput(s)?.let { it.hour * 60 + it.minute }?.takeIf { Regex("""\d{1,2}[:.]\d{2}""").matches(s) }
}

@Composable
private fun ReminderSection(ui: UiState, state: AppState) {
    var late by remember(ui.settings.lateHour) { mutableStateOf(ui.settings.lateHour) }
    var hours by remember(ui.settings.maxContinuousMinutes) { mutableStateOf("${ui.settings.maxContinuousMinutes / 60}") }
    var lateErr by remember { mutableStateOf(false) }
    var hoursErr by remember { mutableStateOf(false) }
    SettingsGroup(stringResource(Res.string.settings_reminders)) {
        InputField(stringResource(Res.string.settings_late_hour), late, { late = it; lateErr = false }, if (lateErr) stringResource(Res.string.time_invalid) else null, numeric = true)
        InputField(stringResource(Res.string.settings_max_hours), hours, { hours = it; hoursErr = false }, if (hoursErr) stringResource(Res.string.settings_max_hours_invalid) else null, numeric = true)
        OutlinedButton(onClick = {
            val t = parseTimeInput(late)
            val h = hours.trim().toIntOrNull()?.takeIf { it in 1..24 }
            lateErr = t == null
            hoursErr = h == null
            if (t != null && h != null) state.updateSettings { it.copy(lateHour = Format.time(t, true), maxContinuousMinutes = h * 60) }
        }) { Text(stringResource(Res.string.save)) }
        de.daywork.app.platform.LocalPhone.current?.let { phone ->
            val allowed by phone.fullScreenAllowed.collectAsState()
            if (!allowed) {
                Text(stringResource(Res.string.settings_fullscreen_off), color = colors.ink2, style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = phone::allowFullScreen) { Text(stringResource(Res.string.settings_fullscreen_allow)) }
            }
        }
    }
}

@Composable
private fun DesktopSection(desktop: DesktopOptions, ui: UiState, state: AppState) {
    var on by remember { mutableStateOf(desktop.autostartEnabled()) }
    var failed by remember { mutableStateOf(false) }
    SettingsGroup(stringResource(Res.string.settings_desktop)) {
        if (desktop.autostartSupported) {
            SwitchRow(stringResource(Res.string.autostart), stringResource(Res.string.autostart_note), on) { v ->
                failed = desktop.setAutostart(v).isFailure
                on = desktop.autostartEnabled()
            }
            if (failed) Text(stringResource(Res.string.autostart_failed), color = colors.negative, style = MaterialTheme.typography.bodySmall)
        } else {
            Text(stringResource(Res.string.autostart))
            Text(stringResource(Res.string.autostart_unsupported), color = colors.ink2, style = MaterialTheme.typography.bodySmall)
        }
        if (!desktop.trayAvailable) Text(stringResource(Res.string.no_tray), color = colors.ink2, style = MaterialTheme.typography.bodySmall)
        if (desktop.miniWindowSupported) SwitchRow(stringResource(Res.string.settings_mini_work_line), null, ui.settings.miniWorkLine) { v ->
            state.updateSettings { it.copy(miniWorkLine = v) }
        }
        if (desktop.quietSupported) SwitchRow(stringResource(Res.string.settings_quiet), stringResource(Res.string.settings_quiet_note), ui.settings.quietWithMini) { v ->
            state.updateSettings { it.copy(quietWithMini = v) }
        }
    }
}

/** Quest settings: week goal, plan column width, UI size. */
@Composable
private fun QuestSection(ui: UiState, state: AppState) {
    val s = ui.settings
    var goal by remember { mutableStateOf(s.weekGoalHours.toString()) }
    val goalValue = goal.trim().toIntOrNull()?.takeIf { it in 1..168 }
    SettingsGroup(stringResource(Terms.areaItems.res)) {
        de.daywork.app.ui.dialogs.InputField(stringResource(Res.string.settings_week_goal), goal, { v ->
            goal = v
            v.trim().toIntOrNull()?.takeIf { it in 1..168 }?.let { h -> state.updateSettings { it.copy(weekGoalHours = h) } }
        }, if (goalValue == null) stringResource(Res.string.settings_week_goal_invalid) else null, numeric = true)
        Label(stringResource(Res.string.settings_ui_scale))
        Segmented(listOf(0.85f to "85 %", 1f to "100 %", 1.15f to "115 %", 1.3f to "130 %"), s.uiScale, { v -> state.updateSettings { it.copy(uiScale = v) } })
    }
}

private const val SOURCE_URL = "https://github.com/Bastis0/daywork"

@Composable
private fun AboutSection(ui: UiState, state: AppState, dataPath: String) {
    SettingsGroup(stringResource(Res.string.settings_about)) {
        Text(stringResource(Res.string.about_version, AppInfo.version))
        Text(stringResource(Res.string.about_author), color = colors.ink2)
        Text(stringResource(Res.string.about_license_line), color = colors.ink2)
        val uriHandler = LocalUriHandler.current
        val openSource = { runCatching { uriHandler.openUri(SOURCE_URL) }; Unit }
        val sourceOpenLabel = stringResource(Res.string.about_source_open)
        TextButton(
            onClick = openSource,
            contentPadding = PaddingValues(0.dp),
            modifier = Modifier.semantics { onClick(label = sourceOpenLabel) { openSource(); true } },
        ) { Text(stringResource(Res.string.about_source)) }
        Text(stringResource(Res.string.about_device, ui.device.name, ui.device.id.value), color = colors.ink2)
        if (dataPath.isNotEmpty()) Text(stringResource(Res.string.about_data, dataPath), color = colors.ink2)
        if (ui.dataFallback) Text(stringResource(Res.string.data_fallback), color = colors.negative)
        Text(stringResource(Res.string.about_font), color = colors.ink2, style = MaterialTheme.typography.bodySmall)
        state.updates?.let { u -> de.daywork.app.ui.UpdateAboutRows(u, ui.settings.autoUpdateCheck) { on -> state.updateSettings { it.copy(autoUpdateCheck = on) } } }
        var legal by remember { mutableStateOf<LegalText?>(null) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { legal = LegalText.LICENSE }) { Text(stringResource(Res.string.about_license)) }
            OutlinedButton(onClick = { legal = LegalText.NOTICES }) { Text(stringResource(Res.string.about_notices)) }
        }
        legal?.let { k ->
            val title = stringResource(if (k == LegalText.LICENSE) Res.string.about_license else Res.string.about_notices)
            LegalDialog(k, title) { legal = null }
        }
    }
}
