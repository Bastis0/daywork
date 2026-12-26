package de.daywork.app.ui.review

import org.jetbrains.compose.resources.pluralStringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.ui.Terms
import de.daywork.app.ui.res
import de.daywork.app.state.UiState
import de.daywork.app.ui.DialogRequest
import de.daywork.app.ui.EmptyState
import de.daywork.app.ui.Icons
import de.daywork.app.ui.theme.colors
import de.daywork.app.ui.theme.selectedFill
import de.daywork.app.ui.today.BlockKind
import de.daywork.app.ui.today.timelineBlocks
import de.daywork.app.ui.work.diffColor
import de.daywork.core.event.TimeRange
import de.daywork.core.report.DaySummary
import de.daywork.core.report.PeriodKind
import de.daywork.core.report.PeriodReport
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource

/** Rückblick with tabs Quests | Arbeitszeit (spec 7.1, mockup rueckblick-arbeitszeit). */
@Composable
fun ReviewScreen(ui: UiState, wide: Boolean, initialWork: Boolean = false, initialKind: PeriodKind? = null, open: (DialogRequest) -> Unit) {
    var workTab by rememberSaveable { mutableStateOf(initialWork) }
    Column(Modifier.fillMaxSize()) {
        Segmented(
            listOf(false to stringResource(Terms.areaItems.res), true to stringResource(Res.string.review_work)),
            workTab, { workTab = it }, Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        )
        if (workTab) WorkReview(ui, wide, initialKind, open)
        else QuestReviewScreen(ui, wide)
    }
}

@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(8.dp)
    Row(modifier.border(1.dp, colors.lineStrong, shape).selectableGroup()) {
        for ((value, label) in options) {
            val on = value == selected
            Text(
                label,
                Modifier.heightIn(min = 40.dp).background(colors.bg, shape).background(if (on) colors.selectedFill else Color.Transparent, shape)
                    .selectable(on, role = Role.Tab, onClick = { onSelect(value) }).padding(horizontal = 14.dp, vertical = 10.dp),
                color = if (on) colors.ink1 else colors.ink2, style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

private fun shift(kind: PeriodKind, d: LocalDate, n: Int): LocalDate = when (kind) {
    PeriodKind.WEEK -> d.plus(7 * n, DateTimeUnit.DAY)
    PeriodKind.MONTH -> d.plus(n, DateTimeUnit.MONTH)
    PeriodKind.YEAR -> d.plus(n, DateTimeUnit.YEAR)
}

@Composable
internal fun WorkReview(ui: UiState, wide: Boolean, initialKind: PeriodKind?, open: (DialogRequest) -> Unit) {
    var kind by remember(initialKind) { mutableStateOf(initialKind ?: PeriodKind.MONTH) }
    var anchor by remember { mutableStateOf(ui.today.date) }
    var expanded by remember { mutableStateOf(setOf<LocalDate>()) }
    val p = remember(ui.projection, ui.now, kind, anchor, ui.zone) { PeriodReport.of(ui.projection, kind, anchor, ui.zone, ui.now) }
    val yearP = remember(ui.projection, ui.now, anchor, ui.zone, kind, p) { if (kind == PeriodKind.YEAR) p else PeriodReport.of(ui.projection, PeriodKind.YEAR, anchor, ui.zone, ui.now) }
    val f = ui.settings.hourFormat
    val today = ui.today.date
    val title = when (kind) {
        PeriodKind.WEEK -> Format.weekLabel(p.from, p.to)
        PeriodKind.MONTH -> Format.monthTitle(p.from.year, p.from.month.number)
        PeriodKind.YEAR -> "${p.from.year}"
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { anchor = shift(kind, anchor, -1) }) { Icon(Icons.Back, stringResource(Res.string.period_prev)) }
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = { anchor = shift(kind, anchor, 1) }) { Icon(Icons.Forward, stringResource(Res.string.period_next)) }
                    TextButton(onClick = { anchor = today }) { Text(stringResource(Res.string.period_today)) }
                }
                Segmented(
                    listOf(PeriodKind.WEEK to stringResource(Res.string.period_week), PeriodKind.MONTH to stringResource(Res.string.period_month),
                        PeriodKind.YEAR to stringResource(Res.string.period_year)),
                    kind, { kind = it },
                )
                if (wide) {
                    OutlinedButton(onClick = { open(DialogRequest.Absence()) }) { Text("+ " + stringResource(Res.string.absence_title)) }
                    OutlinedButton(onClick = { open(DialogRequest.AddWork()) }) { Text(stringResource(Res.string.menu_add_work)) }
                }
                ExportActions(wide, p.from, p.to, if (today >= p.from && today <= p.to) today else p.from, open)
            }
        }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val m = Modifier.widthIn(min = 160.dp).weight(1f)
                Kpi(m, stringResource(Res.string.kpi_ist_soll), "${Format.duration(p.istMinutes, f)} / ${Format.duration(p.sollToDateMinutes, f)}") {
                    Text(Format.diff(p.diffToDateMinutes, f) + " " + stringResource(if (p.diffToDateMinutes < 0) Res.string.kpi_open else Res.string.kpi_ahead),
                        color = diffColor(p.diffToDateMinutes), style = MaterialTheme.typography.bodySmall)
                }
                Kpi(m, stringResource(Res.string.kpi_avg), Format.duration(p.avgWorkPerWorkday, f)) {
                    val workdays = p.days.count { it.date <= today && it.workMinutes > 0 }
                    Text(pluralStringResource(Res.plurals.kpi_workdays, workdays, workdays), color = colors.ink2, style = MaterialTheme.typography.bodySmall)
                }
                Kpi(m, stringResource(Res.string.kpi_absences), stringResource(Res.string.kpi_absence_days, Format.days(p.absenceDays.values.sum()))) {
                    Text(Format.absenceDays(p.absenceDays), color = colors.ink2, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (kind == PeriodKind.YEAR) {
            val months = monthRows(p, today)
            item {
                DayBars(months.reversed().map {
                    val label = Format.monthShort(it.month)
                    Bar(label, it.ist, it.soll, if (it.ist >= it.soll) BarKind.OK else BarKind.LOW,
                        stringResource(Res.string.bar_desc, Format.monthName(it.month), Format.duration(it.ist, f), Format.duration(it.soll, f)), Format.duration(it.ist, f))
                })
            }
            if (months.isEmpty() && p.from <= today) item { EmptyState(stringResource(Res.string.review_empty)) }   // a future year shows only the box
            item {
                YearOverview(yearP.from.year, yearMonths(yearP, today), f, wide) { m -> kind = PeriodKind.MONTH; anchor = LocalDate(yearP.from.year, m, 1) }
            }
        } else {
            item {
                DayBars(p.days.map { d ->
                    Bar(if (kind == PeriodKind.WEEK) Format.weekdayShort(d.date) else "${d.date.day}", d.istMinutes, d.sollMinutes, bar(d, today),
                        stringResource(Res.string.bar_desc, Format.dayShort(d.date), Format.duration(d.istMinutes, f), Format.duration(d.sollMinutes, f)), Format.duration(d.istMinutes, f))
                })
            }
            val weeks = groupByWeek(p, today)
            if (weeks.all { w -> w.days.all { it.workMinutes == 0 && it.creditMinutes == 0 } }) item { EmptyState(stringResource(Res.string.review_empty)) }
            if (wide) item { HeaderRow() }
            for (w in weeks) {
                item(key = "w${w.from}") {
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(Format.weekLabel(w.from, w.to), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = colors.ink2)
                        Text("${Format.duration(w.ist, f)} / ${Format.duration(w.soll, f)} ", style = MaterialTheme.typography.labelLarge)
                        Text(Format.diff(w.diff, f) + " " + stringResource(Res.string.until_today), color = diffColor(w.diff), style = MaterialTheme.typography.labelLarge)
                    }
                }
                items(w.days, key = { "d${it.date}" }) { d ->
                    DayRow(d, ui, wide, d.date in expanded, { expanded = if (d.date in expanded) expanded - d.date else expanded + d.date }, open)
                }
            }
            item {
                YearOverview(yearP.from.year, yearMonths(yearP, today), f, wide) { m -> kind = PeriodKind.MONTH; anchor = LocalDate(yearP.from.year, m, 1) }
            }
            item { AbsenceList(ui.projection.absences, p.from, p.to, ui.settings.clock24h) { open(DialogRequest.Absence(it)) } }
        }
    }
}

/** CSV and PDF for the shown period: buttons when wide, a menu on the phone. */
@Composable
private fun ExportActions(wide: Boolean, from: LocalDate, to: LocalDate, month: LocalDate, open: (DialogRequest) -> Unit) {
    val actions = listOf(
        stringResource(Res.string.export_csv_open) to DialogRequest.ExportCsv(from, to),
        stringResource(Res.string.export_pdf_open) to DialogRequest.ExportPdf(month),
    )
    if (wide) for ((text, request) in actions) OutlinedButton(onClick = { open(request) }) { Text(text) }
    else Box {
        var menu by remember { mutableStateOf(false) }
        IconButton(onClick = { menu = true }) { Icon(Icons.More, stringResource(Res.string.export_menu)) }
        DropdownMenu(menu, { menu = false }) {
            for ((text, request) in actions) DropdownMenuItem(text = { Text(text) }, onClick = { menu = false; open(request) })
        }
    }
}

@Composable
private fun Kpi(modifier: Modifier, label: String, value: String, extra: @Composable () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Column(modifier.background(colors.surface, shape).border(1.dp, colors.line, shape).padding(horizontal = 12.dp, vertical = 10.dp)) {
        Text(label.uppercase(), style = MaterialTheme.typography.labelSmall, color = colors.ink2)
        Text(value, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 4.dp))
        extra()
    }
}

private val columns = listOf(Res.string.col_date, Res.string.col_place, Res.string.col_start, Res.string.col_end, Res.string.col_pause,
    Res.string.col_work, Res.string.col_soll, Res.string.col_diff, Res.string.col_remark)
private val weights = listOf(1.1f, 1.2f, 0.8f, 0.8f, 0.8f, 0.8f, 0.8f, 0.8f, 3f)

@Composable
private fun HeaderRow() {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        columns.forEachIndexed { i, c -> Text(stringResource(c), Modifier.weight(weights[i]), style = MaterialTheme.typography.labelSmall, color = colors.ink2) }
    }
}

@Composable
private fun remarkText(r: Remark, clock24h: Boolean): String = when (r) {
    is Remark.Holiday -> Format.holiday(r.name)
    is Remark.AbsenceRemark -> Format.absenceKind(r.kind) +
        ((r.scope as? TimeRange)?.let { " ${Format.time(it.from, clock24h)}–${Format.time(it.to, clock24h)}" } ?: "") +
        " · " + stringResource(if (r.credited) Res.string.credited_short else Res.string.not_credited_short)
    Remark.Edited -> "✎ " + stringResource(Res.string.edited)
    Remark.ExtraWork -> stringResource(Res.string.extra_work)
}

@Composable
private fun DayRow(d: DaySummary, ui: UiState, wide: Boolean, isExpanded: Boolean, toggle: () -> Unit, open: (DialogRequest) -> Unit) {
    val f = ui.settings.hourFormat
    val c24 = ui.settings.clock24h
    val running = d.date == ui.today.date && ui.running != null
    fun t(i: kotlin.time.Instant?) = i?.toLocalDateTime(ui.zone)?.time?.let { Format.time(it, c24) } ?: "–"
    val place = d.places.joinToString(", ") { Format.place(it) }.ifEmpty { "–" }
    val remarks = remarks(d).map { remarkText(it, c24) } + listOfNotNull(if (d.needsAttention) "⚠" else null)
    val shape = RoundedCornerShape(8.dp)
    val label = stringResource(if (isExpanded) Res.string.collapse_day else Res.string.expand_day, Format.dayShort(d.date))
    Column(Modifier.fillMaxWidth().background(colors.surface, shape).border(1.dp, if (d.needsAttention) colors.negative else colors.line, shape)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClickLabel = label, onClick = toggle).padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (wide) {
                val cells = listOf(
                    (if (isExpanded) "▾ " else "▸ ") + Format.dayShort(d.date), place, t(d.firstStart),
                    if (running) stringResource(Res.string.running) else t(d.lastEnd), Format.duration(d.pauseMinutes, f),
                    Format.duration(d.istMinutes, f), Format.duration(d.sollMinutes, f), Format.diff(d.diffMinutes, f), remarks.joinToString(" · "),
                )
                cells.forEachIndexed { i, c ->
                    Text(c, Modifier.weight(weights[i]), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                        color = if (i == 7) diffColor(d.diffMinutes) else if (i == 8) colors.ink2 else colors.ink1)
                }
            } else {
                Column(Modifier.weight(1f)) {
                    Text((if (isExpanded) "▾ " else "▸ ") + "${Format.dayShort(d.date)} · $place", style = MaterialTheme.typography.bodyLarge)
                    if (remarks.isNotEmpty()) Text(remarks.joinToString(" · "), color = colors.ink2, style = MaterialTheme.typography.bodySmall)
                }
                Text("${Format.duration(d.istMinutes, f)} / ${Format.duration(d.sollMinutes, f)} ", style = MaterialTheme.typography.bodyMedium)
                Text(Format.diff(d.diffMinutes, f), color = diffColor(d.diffMinutes), style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (isExpanded) DayDetails(d, ui, open)
    }
}

@Composable
private fun DayDetails(d: DaySummary, ui: UiState, open: (DialogRequest) -> Unit) {
    val f = ui.settings.hourFormat
    val c24 = ui.settings.clock24h
    val dayStart = d.date.atStartOfDayIn(ui.zone)
    val dayEnd = d.date.plus(1, DateTimeUnit.DAY).atStartOfDayIn(ui.zone)
    val sections = ui.projection.sections.filter { it.start < dayEnd && (it.end ?: ui.now) > dayStart }.sortedBy { it.start }
    val conflictIds = ui.projection.conflicts.flatMap { it.sections }.toSet()
    fun hm(min: Int) = if (min >= 1440) "24:00" else Format.time(LocalTime(min / 60, min % 60), c24)
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for (gap in timelineBlocks(sections, d.date, ui.zone, ui.now).filter { it.kind == BlockKind.GAP }) {
            Text("${stringResource(Res.string.gap)} ${hm(gap.fromMin)}–${hm(gap.toMin)} · ${Format.duration(gap.toMin - gap.fromMin, f)}",
                color = colors.ink2, style = MaterialTheme.typography.bodySmall)
        }
        for (s in sections) {
            val st = s.start.toLocalDateTime(ui.zone).time
            val en = s.end?.toLocalDateTime(ui.zone)?.time
            val dur = ((s.end ?: ui.now) - s.start).inWholeMinutes.toInt()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${Format.time(st, c24)}–${en?.let { Format.time(it, c24) } ?: stringResource(Res.string.running)} · ${Format.place(s.place)} · ${Format.duration(dur, f)}" +
                        if (s.edited) " · ✎ ${stringResource(Res.string.edited)}" else "",
                    Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                )
                if (s.id in conflictIds) {
                    val c = ui.projection.conflicts.first { s.id in it.sections }
                    TextButton(onClick = { open(DialogRequest.OverlapConflict(c)) }) { Text(stringResource(Res.string.attention), color = colors.negative) }
                } else if (ui.projection.correctionConflicts.any { it.section == s.id }) {
                    TextButton(onClick = { open(DialogRequest.CorrectionConflict(s.id)) }) { Text(stringResource(Res.string.attention), color = colors.negative) }
                }
                TextButton(onClick = { open(DialogRequest.Section(s.id)) }) { Text("✎ " + stringResource(Res.string.edit_section)) }
            }
        }
        TextButton(onClick = { open(DialogRequest.AddWork(d.date)) }) { Text("+ " + stringResource(Res.string.menu_add_work)) }
    }
}
