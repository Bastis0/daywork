package de.daywork.app.ui.transfer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.platform.FilePort
import de.daywork.app.settings.HourFormat
import de.daywork.app.state.ImportController
import de.daywork.app.state.ImportErrorKind
import de.daywork.app.state.ImportStep
import de.daywork.app.ui.Icons
import de.daywork.app.ui.dialogs.FormDialog
import de.daywork.app.ui.dialogs.InputField
import de.daywork.app.ui.dialogs.parseDateInput
import de.daywork.app.ui.dialogs.parseTimeInput
import de.daywork.app.ui.review.Segmented
import de.daywork.app.ui.settings.Label
import de.daywork.app.ui.theme.colors
import de.daywork.core.importer.DateOrder
import de.daywork.core.importer.Decision
import de.daywork.core.importer.Field
import de.daywork.core.importer.ImportItem
import de.daywork.core.importer.ImportMapping
import de.daywork.core.importer.ImportMappings
import de.daywork.core.importer.ImportRule
import de.daywork.core.importer.Issue
import de.daywork.core.importer.Outcome
import de.daywork.core.importer.Target
import de.daywork.core.model.AbsenceKind
import kotlin.time.Duration
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import de.daywork.core.event.FullDay
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** CSV import (spec 8): files → mapping → preview → result. */
@Composable
fun ImportDialog(c: ImportController, files: FilePort?, clock24h: Boolean) {
    var confirmClose by remember { mutableStateOf(false) }
    val close = { if (c.writing) Unit else if (c.unsaved) confirmClose = true else c.close() }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Box(Modifier.fillMaxSize().background(colors.bg).windowInsetsPadding(WindowInsets.safeDrawing)) { ImportScreen(c, files, clock24h, close) }
        if (confirmClose) AlertDialog(
            onDismissRequest = { confirmClose = false },
            title = { Text(stringResource(Res.string.import_close_title)) },
            text = { Text(stringResource(Res.string.import_close_text)) },
            confirmButton = { Button(onClick = { confirmClose = false; c.close() }) { Text(stringResource(Res.string.import_close_confirm)) } },
            dismissButton = { TextButton(onClick = { confirmClose = false }) { Text(stringResource(Res.string.import_close_stay)) } },
        )
    }
}

@Composable
fun ImportScreen(c: ImportController, files: FilePort?, clock24h: Boolean, onClose: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.import_title), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            IconButton(onClick = onClose, enabled = !c.writing) { Icon(Icons.Close, stringResource(Res.string.close)) }
        }
        if (c.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (c.step) {
                ImportStep.FILES -> FilesStep(c, files)
                ImportStep.MAPPING -> MappingStep(c)
                ImportStep.PREVIEW -> PreviewStep(c, clock24h)
                ImportStep.RESULT -> ResultStep(c, onClose)
            }
        }
    }
}

// ---- 1 files ----

@Composable
private fun FilesStep(c: ImportController, files: FilePort?) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(Res.string.import_files_text))
        Text(stringResource(Res.string.import_files_toggl), color = colors.ink2)
        c.error?.let { e ->
            Text(stringResource(when (e.kind) {
                ImportErrorKind.EMPTY -> Res.string.import_error_empty
                ImportErrorKind.TOO_LARGE -> Res.string.import_error_large
                ImportErrorKind.UNCLOSED_QUOTE -> Res.string.import_error_quote
                ImportErrorKind.HEADER_DIFFERS -> Res.string.import_error_header
                ImportErrorKind.READ_FAILED -> Res.string.import_error_read
            }, e.file), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = colors.negative)
        }
        Button(onClick = { files?.let { c.pick(it) } }, enabled = files != null && !c.busy) { Text(stringResource(Res.string.import_pick)) }
    }
}

// ---- 2 mapping ----

private val fieldNames: Map<Field, StringResource> = mapOf(
    Field.START_DATE to Res.string.import_field_start_date, Field.START_TIME to Res.string.import_field_start_time,
    Field.END_DATE to Res.string.import_field_end_date, Field.END_TIME to Res.string.import_field_end_time,
    Field.DURATION to Res.string.import_field_duration, Field.PROJECT to Res.string.import_field_project,
    Field.TAGS to Res.string.import_field_tags, Field.DESCRIPTION to Res.string.import_field_description,
)
private val ruleFields = listOf(Field.PROJECT, Field.TAGS, Field.DESCRIPTION)

@Composable
fun targetName(t: Target): String = when (t) {
    Target.Work -> stringResource(Res.string.import_target_work)
    is Target.Absence -> Format.absenceKind(t.kind)
    Target.Holiday -> stringResource(Res.string.import_target_holiday)
    Target.Skip -> stringResource(Res.string.import_target_skip)
}

private val targets: List<Target> = listOf(Target.Work) + AbsenceKind.entries.map { Target.Absence(it) } + listOf(Target.Holiday, Target.Skip)

@Composable
private fun MappingStep(c: ImportController) {
    val t = c.table ?: return
    val m = c.mapping ?: return
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(Res.string.import_mapping_text, c.fileNames.joinToString(", ")))
        Text(stringResource(Res.string.import_mapping_columns, t.header.joinToString(" · ")), color = colors.ink2, style = MaterialTheme.typography.bodySmall)
        val none = stringResource(Res.string.import_column_none)
        val columns: List<Pair<Int?, String>> = listOf<Pair<Int?, String>>(null to none) + t.header.mapIndexed { i, h -> i to h.ifBlank { "#${i + 1}" } }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (f in Field.entries) Column {
                Select(stringResource(fieldNames.getValue(f)), columns, m.columns[f], { i -> c.map(m.copy(columns = if (i == null) m.columns - f else m.columns + (f to i))) })
                val sample = t.rows.firstNotNullOfOrNull { r -> m.cell(r, f).ifEmpty { null } }
                if (sample != null) Text(stringResource(Res.string.import_sample, sample.take(30)), color = colors.ink2, style = MaterialTheme.typography.bodySmall)
            }
        }
        Select(
            stringResource(Res.string.import_date_order),
            listOf(DateOrder.YMD to stringResource(Res.string.import_date_ymd), DateOrder.DMY to stringResource(Res.string.import_date_dmy), DateOrder.MDY to stringResource(Res.string.import_date_mdy)),
            m.dateOrder, { c.map(m.copy(dateOrder = it)) },
        )
        if (ImportMappings.dateOrderAmbiguous(t, m)) Text("⚠ " + stringResource(Res.string.import_date_ambiguous), color = colors.negative)
        val zoneOk = runCatching { TimeZone.of(m.zoneId) }.isSuccess
        InputField(stringResource(Res.string.import_zone), m.zoneId, { c.map(m.copy(zoneId = it.trim())) }, if (zoneOk) null else stringResource(Res.string.import_zone_invalid))
        Text(stringResource(Res.string.import_rules), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        Text(stringResource(Res.string.import_rules_text), color = colors.ink2, style = MaterialTheme.typography.bodySmall)
        for (r in m.rules) Row(verticalAlignment = Alignment.CenterVertically) {
            val text = stringResource(Res.string.import_rule, stringResource(fieldNames.getValue(r.field)), r.value, targetName(r.target))
            Text(text, Modifier.weight(1f))
            IconButton(onClick = { c.map(m.copy(rules = m.rules - r)) }) { Icon(Icons.Trash, stringResource(Res.string.import_rule_remove, text)) }
        }
        NewRule(c, m)
        Select(stringResource(Res.string.import_fallback), listOf(Target.Work, Target.Skip).map { it to targetName(it) }, m.fallback, { c.map(m.copy(fallback = it)) })
        if (!m.isComplete()) Text(stringResource(Res.string.import_mapping_incomplete), color = colors.negative)
        Button(onClick = { c.toPreview() }, enabled = m.isComplete()) { Text(stringResource(Res.string.import_to_preview)) }
    }
}

@Composable
private fun NewRule(c: ImportController, m: ImportMapping) {
    val t = c.table ?: return
    val fields = ruleFields.filter { it in m.columns }
    if (fields.isEmpty()) return
    var chosen by remember { mutableStateOf(fields.first()) }
    val field = chosen.takeIf { it in fields } ?: fields.first()
    val values = remember(t, m.columns, field) { ImportMappings.values(t, m, field).take(100) }
    var value by remember(field) { mutableStateOf<String?>(null) }
    var target by remember { mutableStateOf<Target>(Target.Absence(AbsenceKind.VACATION)) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Select(stringResource(Res.string.import_rule_if), fields.map { it to stringResource(fieldNames.getValue(it)) }, field, { chosen = it })
        Select<String?>(
            stringResource(Res.string.import_rule_value),
            listOf<Pair<String?, String>>(null to stringResource(Res.string.import_rule_choose)) + values.map { (v, n) -> v to "$v ($n)" },
            value, { value = it },
        )
        Select(stringResource(Res.string.import_rule_target), targets.map { it to targetName(it) }, target, { target = it })
        OutlinedButton(enabled = value != null, onClick = {
            value?.let { v -> c.map(m.copy(rules = m.rules.filterNot { it.field == field && it.value.equals(v, ignoreCase = true) } + ImportRule(field, v, target))) }
            value = null
        }, modifier = Modifier.align(Alignment.Bottom)) { Text(stringResource(Res.string.import_rule_add)) }
    }
}

// ---- 3 preview ----

private enum class Filter { ALL, ISSUES, DUPLICATES }

private val issueNames: Map<Issue, StringResource> = mapOf(
    Issue.SKIPPED_TIME to Res.string.issue_skipped_time,
    Issue.UNREADABLE to Res.string.issue_unreadable, Issue.FUTURE to Res.string.issue_future, Issue.ZERO to Res.string.issue_zero,
    Issue.ABSENCE_OVER_MIDNIGHT to Res.string.issue_absence_midnight, Issue.LONG to Res.string.issue_long,
    Issue.OVERLAP_FILE to Res.string.issue_overlap_file, Issue.OVERLAP_EXISTING to Res.string.issue_overlap_existing,
    Issue.HOLIDAY_UNCLEAR to Res.string.issue_holiday_unclear, Issue.MIDNIGHT to Res.string.issue_midnight,
    Issue.DURATION_MISMATCH to Res.string.issue_duration, Issue.ABSENCE_WITHOUT_SOLL to Res.string.issue_no_soll,
    Issue.PUBLIC_HOLIDAY to Res.string.issue_public_holiday, Issue.OVERLAP_ABSENCE to Res.string.issue_overlap_absence,
    Issue.KNOWN_CHANGED to Res.string.issue_known_changed, Issue.KNOWN_OTHER_TIMES to Res.string.issue_known_other_times,
)

private fun minutes(d: Duration) = d.inWholeMinutes.toInt()

@Composable
private fun PreviewStep(c: ImportController, clock24h: Boolean) {
    val plan = c.plan ?: return
    var filter by remember { mutableStateOf<Filter?>(null) }
    val shown = filter ?: if (plan.items.any { it.issues.isNotEmpty() }) Filter.ISSUES else Filter.ALL
    val items = when (shown) {
        Filter.ALL -> plan.items
        Filter.ISSUES -> plan.items.filter { it.issues.isNotEmpty() && (it.outcome != Outcome.DUPLICATE || Issue.KNOWN_OTHER_TIMES in it.issues) }
        Filter.DUPLICATES -> plan.items.filter { it.outcome == Outcome.DUPLICATE }
    }
    var editing by remember { mutableStateOf<ImportItem?>(null) }
    var confirmSkip by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        listOf(
                            pluralStringResource(Res.plurals.import_count_new, plan.count(Outcome.IMPORT), plan.count(Outcome.IMPORT)),
                            pluralStringResource(Res.plurals.import_count_open, plan.open, plan.open),
                            pluralStringResource(Res.plurals.import_count_duplicate, plan.count(Outcome.DUPLICATE), plan.count(Outcome.DUPLICATE)),
                            pluralStringResource(Res.plurals.import_count_skip, plan.count(Outcome.SKIP), plan.count(Outcome.SKIP)),
                        ).joinToString(" · "),
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleMedium,
                    )
                    for (y in plan.sums()) Text(
                        "${y.year}: " + (listOf(stringResource(Res.string.import_target_work) + " " + Format.duration(minutes(y.work), HourFormat.CLOCK)) +
                            y.absence.entries.sortedBy { it.key }.map { (k, d) -> "${Format.absenceKind(k)} ${Format.duration(minutes(d), HourFormat.CLOCK)}" }).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(stringResource(Res.string.import_sums_hint), color = colors.ink2, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { c.toMapping() }, enabled = !c.writing) { Text(stringResource(Res.string.import_change_mapping)) }
                    Segmented(
                        listOf(Filter.ISSUES to stringResource(Res.string.import_filter_issues), Filter.DUPLICATES to stringResource(Res.string.import_filter_duplicates),
                            Filter.ALL to stringResource(Res.string.import_filter_all)),
                        shown, { filter = it },
                    )
                    if (items.isEmpty()) Text(stringResource(Res.string.import_filter_empty), color = colors.ink2)
                }
            }
            items(items.sortedBy { if (it.outcome == Outcome.OPEN) 0 else 1 }, key = { "${it.row.file}:${it.row.line}:${it.key.value}" }) { i ->
                ItemCard(i, plan.zone, clock24h, c.decisions[i.key], !c.writing, { c.decide(i.key, it) }, { editing = i })
            }
        }
        Column(Modifier.fillMaxWidth().background(colors.surface).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            c.changed?.let { Text(stringResource(Res.string.import_changed), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = colors.negative) }
            if (c.failed) Text(stringResource(Res.string.import_failed), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = colors.negative)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { c.run() }, enabled = !c.busy && plan.open == 0 && plan.count(Outcome.IMPORT) > 0) {
                    Text(pluralStringResource(Res.plurals.import_run, plan.count(Outcome.IMPORT), plan.count(Outcome.IMPORT)))
                }
                if (plan.open > 0) OutlinedButton(onClick = { confirmSkip = true }, enabled = !c.busy) { Text(stringResource(Res.string.import_skip_open)) }
            }
            if (plan.open > 0) Text(stringResource(Res.string.import_open_hint), color = colors.ink2, style = MaterialTheme.typography.bodySmall)
        }
    }
    editing?.let { i -> EditDialog(i, plan.zone, { c.decide(i.key, it) }) { editing = null } }
    if (confirmSkip) AlertDialog(
        onDismissRequest = { confirmSkip = false },
        title = { Text(stringResource(Res.string.import_skip_open)) },
        text = { Text(pluralStringResource(Res.plurals.import_skip_open_text, plan.open, plan.open)) },
        confirmButton = { Button(onClick = { confirmSkip = false; c.skipAllOpen() }) { Text(stringResource(Res.string.import_skip_open_confirm)) } },
        dismissButton = { TextButton(onClick = { confirmSkip = false }) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
private fun ItemCard(i: ImportItem, zone: TimeZone, clock24h: Boolean, decision: Decision?, enabled: Boolean, decide: (Decision?) -> Unit, edit: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Column(
        Modifier.fillMaxWidth().background(colors.surface, shape).border(1.dp, if (i.outcome == Outcome.OPEN) colors.negative else colors.line, shape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val s = i.start?.toLocalDateTime(zone)
        val e = i.end?.toLocalDateTime(zone)
        val time = if (s == null || e == null) i.row.cells.filter { it.isNotBlank() }.joinToString(" · ").take(120)
        else if (i.scope == FullDay) "${Format.weekdayShort(s.date)} ${Format.date(s.date)} · ${stringResource(Res.string.absence_full_day)} · " +
            Format.duration(minutes(i.end!! - i.start!!), HourFormat.CLOCK)
        else "${Format.weekdayShort(s.date)} ${Format.date(s.date)} ${Format.time(s.time, clock24h)} – " +
            (if (e.date != s.date) Format.date(e.date) + " " else "") + Format.time(e.time, clock24h) +
            " · " + Format.duration(minutes(i.end!! - i.start!!), HourFormat.CLOCK)
        Text(time, style = MaterialTheme.typography.bodyLarge)
        val status = stringResource(when (i.outcome) {
            Outcome.IMPORT -> Res.string.import_status_import
            Outcome.DUPLICATE -> Res.string.import_status_duplicate
            Outcome.SKIP -> Res.string.import_status_skip
            Outcome.OPEN -> Res.string.import_status_open
        })
        val edited = if (decision is Decision.Edit) " · ✎ " + stringResource(Res.string.edited) else ""
        Text("${targetName(i.target)} · $status$edited · ${stringResource(Res.string.import_row, i.row.file, i.row.line)}", color = colors.ink2, style = MaterialTheme.typography.bodySmall)
        for (x in i.issues) Text((if (x.blocking) "⚠ " else "") + stringResource(issueNames.getValue(x)),
            color = if (x.blocking && i.outcome == Outcome.OPEN) colors.negative else colors.ink2, style = MaterialTheme.typography.bodySmall)
        if (decision != null || i.outcome == Outcome.IMPORT || i.outcome == Outcome.OPEN) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val blocking = i.issues.filter { it.blocking }
            if (i.outcome == Outcome.OPEN && blocking.all { it.acceptable }) OutlinedButton(enabled = enabled, onClick = {
                decide(if (decision is Decision.Edit) decision.copy(accepted = blocking.toSet()) else Decision.Accept(blocking.toSet()))
            }) { Text(stringResource(Res.string.import_accept)) }
            if (i.outcome == Outcome.OPEN || decision == null) OutlinedButton(onClick = { decide(Decision.Skip) }, enabled = enabled) { Text(stringResource(Res.string.import_skip)) }
            if (decision != null) TextButton(onClick = { decide(null) }, enabled = enabled) { Text(stringResource(Res.string.import_decision_undo)) }
            if (decision != Decision.Skip && i.outcome != Outcome.DUPLICATE) OutlinedButton(onClick = edit, enabled = enabled) { Text(stringResource(Res.string.import_edit)) }
        }
    }
}

@Composable
private fun EditDialog(i: ImportItem, zone: TimeZone, onSave: (Decision.Edit) -> Unit, onDismiss: () -> Unit) {
    val s = i.start?.toLocalDateTime(zone)
    val e = i.end?.toLocalDateTime(zone)
    var fromDate by remember { mutableStateOf(s?.let { Format.date(it.date) }.orEmpty()) }
    var fromTime by remember { mutableStateOf(s?.let { Format.time(it.time, true) }.orEmpty()) }
    var toDate by remember { mutableStateOf(e?.let { Format.date(it.date) }.orEmpty()) }
    var toTime by remember { mutableStateOf(e?.let { Format.time(it.time, true) }.orEmpty()) }
    var target by remember { mutableStateOf(i.target) }
    var tried by remember { mutableStateOf(false) }
    val year = s?.year ?: 2000
    val fd = parseDateInput(fromDate, year)
    val ft = parseTimeInput(fromTime)
    val td = parseDateInput(toDate, year)
    val tt = parseTimeInput(toTime)
    val dateMsg = stringResource(Res.string.date_invalid)
    val timeMsg = stringResource(Res.string.time_invalid)
    val orderMsg = stringResource(Res.string.msg_end_before_start)
    // The fields show minutes; an unchanged time keeps its seconds.
    fun time(d: LocalDate?, t: LocalTime?, original: LocalDateTime?): LocalDateTime? = when {
        d == null || t == null -> null
        original != null && d == original.date && t.hour == original.hour && t.minute == original.minute -> original
        else -> LocalDateTime(d, t)
    }
    val from = time(fd, ft, s)
    val to = time(td, tt, e)
    val order = from != null && to != null && to <= from
    fun <T> err(v: T?, msg: String) = if (tried && v == null) msg else null
    FormDialog(stringResource(Res.string.import_edit_title), onDismiss, onConfirm = {
        tried = true
        if (from != null && to != null && !order) { onSave(Decision.Edit(from, to, target)); onDismiss() }
    }) {
        InputField(stringResource(Res.string.import_field_start_date), fromDate, { fromDate = it }, err(fd, dateMsg))
        InputField(stringResource(Res.string.start), fromTime, { fromTime = it }, err(ft, timeMsg))
        InputField(stringResource(Res.string.import_field_end_date), toDate, { toDate = it }, err(td, dateMsg))
        InputField(stringResource(Res.string.end), toTime, { toTime = it }, err(tt, timeMsg) ?: if (tried && order) orderMsg else null)
        Select(stringResource(Res.string.import_rule_target), (targets - Target.Holiday).map { it to targetName(it) }, target, { target = it })
    }
}

// ---- 4 result ----

@Composable
private fun ResultStep(c: ImportController, onClose: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val n = c.imported ?: 0
        Text(pluralStringResource(Res.plurals.import_done, n, n), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleLarge)
        Text(stringResource(Res.string.import_done_hint), color = colors.ink2)
        Button(onClick = onClose) { Text(stringResource(Res.string.close)) }
    }
}
