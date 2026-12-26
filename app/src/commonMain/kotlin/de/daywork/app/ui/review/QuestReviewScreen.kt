package de.daywork.app.ui.review

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.runtime.remember
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.ui.Terms
import de.daywork.app.ui.res
import de.daywork.app.state.UiState
import de.daywork.app.ui.Icons
import de.daywork.app.ui.quests.QuestColors
import de.daywork.app.ui.theme.colors
import de.daywork.core.model.EntityId
import de.daywork.core.report.QuestReport
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import org.jetbrains.compose.resources.stringResource

private fun pct(part: Int, whole: Int): Int = if (whole <= 0) 0 else (part * 100 / whole)

/** Rückblick → Quests (Quest §3.6) plus "Geplant / Nebentätigkeiten" (spec 7.1). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuestReviewScreen(ui: UiState, wide: Boolean) {
    val today = ui.today.date
    var anchor by rememberSaveable { mutableStateOf(today.toString()) }
    val day = LocalDate.parse(anchor)
    val monday = day.minus(day.dayOfWeek.isoDayNumber - 1, DateTimeUnit.DAY)
    val sunday = monday.plus(6, DateTimeUnit.DAY)
    val w = QuestReport.weekMinutes(ui.projection, day, ui.zone, ui.now)
    val goal = ui.settings.weekGoalHours
    val f = ui.settings.hourFormat
    val total = w.questMinutes + w.otherMinutes
    val daysWithTime = w.days.count { (_, m) -> m.filterKeys { it != null }.values.sum() > 0 }
    val planned = QuestReport.plannedVsSide(ui.projection, monday, sunday, ui.zone, ui.now)
    val dark = colors.dark
    val grey = colors.ink3
    fun color(id: EntityId?): Color = ui.quests.quests[id ?: EntityId("")]?.let { QuestColors.color(it.color, dark, grey) } ?: grey
    fun name(id: EntityId) = ui.quests.quests[id]?.name ?: "?"

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FlowRow(itemVerticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.qr_title), style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = { anchor = day.minus(7, DateTimeUnit.DAY).toString() }) { Icon(Icons.Back, stringResource(Res.string.cal_prev_week)) }
            Text(Format.weekLabel(monday, sunday), color = colors.ink2)
            IconButton(onClick = { anchor = day.plus(7, DateTimeUnit.DAY).toString() }) { Icon(Icons.Forward, stringResource(Res.string.cal_next_week)) }
            TextButton(onClick = { anchor = today.toString() }) { Text(stringResource(Res.string.cal_this_week)) }
        }
        if (total == 0) {
            Text(stringResource(Res.string.qr_empty), color = colors.ink2)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val cardMod = Modifier.widthIn(min = 200.dp).let { if (wide) it.width(280.dp) else it.fillMaxWidth() }
            Card(stringResource(Res.string.qr_hours), stringResource(Res.string.qr_goal, Format.questHours(w.questMinutes), goal),
                stringResource(Res.string.qr_goal_pct, "${pct(w.questMinutes, goal * 60)} %"), cardMod)
            Card(stringResource(Res.string.qr_avg), "${Format.questHours(if (daysWithTime == 0) 0 else w.questMinutes / daysWithTime)} h",
                stringResource(Res.string.qr_avg_hint), cardMod)
            val qp = pct(w.questMinutes, total)
            Card(stringResource(Res.string.qr_share), stringResource(Res.string.qr_share_value, "$qp %", "${if (total == 0) 0 else 100 - qp} %"), null, cardMod)
            if (planned.workMinutes > 0) {
                val pp = pct(planned.plannedMinutes, planned.workMinutes)
                Card(stringResource(Res.string.qr_planned), stringResource(Res.string.qr_planned_value, "$pp %", "${100 - pp} %"),
                    stringResource(Terms.qrPlannedHint.res, Format.duration(planned.workMinutes, ui.settings.hourFormat), Format.duration(planned.plannedMinutes, ui.settings.hourFormat)), cardMod)
            }
        }
        // Per day, stacked by quest
        Section(stringResource(Res.string.qr_by_day)) {
            val max = w.days.maxOf { (_, m) -> m.filterKeys { it != null }.values.sum() }.coerceAtLeast(60)
            val desc = w.days.joinToString(", ") { (d, m) -> "${Format.weekdayShort(d)}: ${Format.questHours(m.filterKeys { it != null }.values.sum())} h" }
            Row(Modifier.fillMaxWidth().height(140.dp).semantics { contentDescription = desc }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((d, m) in w.days) Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally) {
                    val sum = m.filterKeys { it != null }.values.sum()
                    if (sum > 0) Text(Format.duration(sum, f), style = MaterialTheme.typography.labelSmall, color = colors.ink2, maxLines = 1)
                    for ((q, min) in m.filterKeys { it != null }) Box(Modifier.fillMaxWidth(0.45f).height((92f * min / max).dp).background(color(q)))
                    Text(Format.weekdayShort(d), style = MaterialTheme.typography.labelSmall, color = if (d == today) colors.accent else colors.ink2)
                }
            }
        }
        Section(stringResource(Terms.qrByItem.res)) {
            val sorted = w.totalByQuest.entries.sortedByDescending { it.value }
            val max = sorted.firstOrNull()?.value ?: 1
            val rows = remember(ui.quests, ui.projection.timers, monday, ui.now) { taskWeekRows(ui.quests, ui.projection.timers, monday, ui.zone, ui.now) }
            val noTopic = stringResource(Terms.noItem.res)
            val plannedH = stringResource(Res.string.qr_col_planned)
            val spentH = stringResource(Res.string.qr_col_spent)
            if (rows.isNotEmpty()) Row(Modifier.fillMaxWidth().clearAndSetSemantics { }) {
                Box(Modifier.weight(1f))
                for (h in listOf(plannedH, spentH, "")) Text(h, Modifier.width(COL), style = MaterialTheme.typography.labelSmall, color = colors.ink3, textAlign = TextAlign.End)
            }
            val groups = sorted.map { it.key as EntityId? to it.value } + rows.map { it.quest }.distinct().filter { q -> sorted.none { it.key == q } }.map { q -> q to rows.filter { it.quest == q }.sumOf { it.spentMinutes } }
            for ((q, min) in groups) {
                val label = q?.let { name(it) } ?: noTopic
                val plannedSum = rows.filter { it.quest == q }.sumOf { it.plannedMinutes }
                Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = "$label: ${Format.duration(min, f)}" }, verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.width(140.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    Box(Modifier.weight(1f).padding(end = 8.dp).height(10.dp)) { Box(Modifier.fillMaxWidth((min.toFloat() / max).coerceIn(0f, 1f)).height(10.dp).background(color(q), RoundedCornerShape(3.dp))) }
                    Text(if (plannedSum > 0) Format.duration(plannedSum, f) else "", Modifier.width(COL), style = MaterialTheme.typography.labelMedium, color = colors.ink2, textAlign = TextAlign.End)
                    Text(Format.duration(min, f), Modifier.width(COL), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.End)
                    Box(Modifier.width(COL))
                }
                for (r in rows.filter { it.quest == q }) TaskRow(r, f)
            }
            if (total > 0) Row(Modifier.fillMaxWidth().padding(top = 8.dp).height(8.dp)) {
                if (w.questMinutes > 0) Box(Modifier.weight(w.questMinutes.toFloat()).fillMaxHeight().background(colors.accent))
                if (w.otherMinutes > 0) Box(Modifier.weight(w.otherMinutes.toFloat()).fillMaxHeight().background(colors.ink3))
            }
        }
        Section(stringResource(Res.string.qr_last_weeks)) {
            val weeks = QuestReport.lastWeeks(ui.projection, 6, sunday, ui.zone, ui.now)
            val max = weeks.maxOf { it.second }.coerceAtLeast(60)
            val avg = weeks.map { it.second }.average().toFloat()
            val line = colors.ink2
            val desc = weeks.joinToString(", ") { (m, min) -> "${Format.week(m)}: ${Format.questHours(min)} h" }
            Row(
                Modifier.fillMaxWidth().height(120.dp).semantics { contentDescription = desc }.drawBehind {
                    val y = size.height - 16.dp.toPx() - (avg / max) * (size.height - 20.dp.toPx())
                    drawLine(line, Offset(0f, y), Offset(size.width, y), 1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)))
                },
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for ((m, min) in weeks) Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth(0.45f).height((96f * min / max).dp).background(if (m == monday) colors.accent else colors.ink3, RoundedCornerShape(3.dp)))
                    Text("${Format.week(m)}", style = MaterialTheme.typography.labelSmall, color = colors.ink2)
                }
            }
        }
    }
}

private val COL = 64.dp

/** A task under its topic: planned, recorded and (when planned) the difference; a series shows „(3×)“. */
@Composable
private fun TaskRow(r: TaskWeekRow, f: de.daywork.app.settings.HourFormat) {
    val title = if (r.count > 1) stringResource(Res.string.qr_task_times, r.title, r.count) else r.title
    val planned = if (r.plannedMinutes > 0) Format.duration(r.plannedMinutes, f) else "–"
    val spent = Format.duration(r.spentMinutes, f)
    val diff = if (r.plannedMinutes > 0) Format.diff(r.spentMinutes - r.plannedMinutes, f) else ""
    val desc = stringResource(Res.string.qr_task_desc, title, planned, spent)
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = desc }, verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).padding(start = 16.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
        Text(planned, Modifier.width(COL), style = MaterialTheme.typography.labelMedium, color = colors.ink2, textAlign = TextAlign.End)
        Text(spent, Modifier.width(COL), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.End)
        Text(diff, Modifier.width(COL), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.End,
            color = colors.ink2)
    }
}

@Composable
private fun Card(title: String, value: String, hint: String?, modifier: Modifier) {
    Column(modifier.border(1.dp, colors.line, RoundedCornerShape(8.dp)).background(colors.surface, RoundedCornerShape(8.dp)).padding(12.dp)) {
        Text(title, color = colors.ink2, style = MaterialTheme.typography.labelSmall)
        Text(value, style = MaterialTheme.typography.titleMedium)
        hint?.let { Text(it, color = colors.ink2, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().border(1.dp, colors.line, RoundedCornerShape(8.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        content()
    }
}
