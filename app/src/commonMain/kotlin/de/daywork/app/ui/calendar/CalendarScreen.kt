package de.daywork.app.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.border
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.style.TextDecoration
import de.daywork.app.ui.today.QuestBlock
import de.daywork.core.recurrence.DayTask
import de.daywork.core.recurrence.Occurrences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.state.AppState
import de.daywork.app.state.UiState
import de.daywork.app.ui.Icons
import de.daywork.app.ui.quests.QuestColors
import de.daywork.app.ui.theme.colors
import de.daywork.app.ui.theme.track
import de.daywork.app.ui.today.questBlocks
import de.daywork.app.ui.today.timelineBlocks
import de.daywork.app.ui.today.BlockKind
import de.daywork.core.model.EntityId
import de.daywork.core.report.QuestReport
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import org.jetbrains.compose.resources.stringResource

private val HOUR = 40.dp

private fun minuteLabel(min: Int, clock24h: Boolean) = if (min >= 1440) "24:00" else Format.time(LocalTime(min / 60, min % 60), clock24h)

/** "Kalender" (Quest §3.3): week grid (wide) or one day (phone) with work track and hatched time entries. */
@Composable
fun CalendarScreen(ui: UiState, state: AppState, wide: Boolean, onEntry: (EntityId) -> Unit, onLogTime: (LocalDate) -> Unit, onTask: (DayTask) -> Unit, showLogTime: Boolean = true) {
    val today = ui.today.date
    var anchor by rememberSaveable { mutableStateOf(today.toString()) }
    val day = LocalDate.parse(anchor)
    val monday = day.minus(day.dayOfWeek.isoDayNumber - 1, DateTimeUnit.DAY)
    val days = if (wide) (0 until 7).map { monday.plus(it, DateTimeUnit.DAY) } else listOf(day)
    val step = if (wide) 7 else 1
    val week = QuestReport.weekMinutes(ui.projection, day, ui.zone, ui.now)
    val goal = ui.settings.weekGoalHours
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            IconButton(onClick = { anchor = day.minus(step, DateTimeUnit.DAY).toString() }) {
                Icon(Icons.Back, stringResource(if (wide) Res.string.cal_prev_week else Res.string.cal_prev_day))
            }
            Text(if (wide) Format.weekLabel(days.first(), days.last()) else Format.dayShortMonth(day), style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = { anchor = day.plus(step, DateTimeUnit.DAY).toString() }) {
                Icon(Icons.Forward, stringResource(if (wide) Res.string.cal_next_week else Res.string.cal_next_day))
            }
            TextButton(onClick = { anchor = today.toString() }) { Text(stringResource(if (wide) Res.string.cal_this_week else Res.string.plan_today)) }
            Box(Modifier.weight(1f))
            if (wide) Text(stringResource(Res.string.cal_quest_time, Format.questHours(week.questMinutes), goal), color = colors.ink2, style = MaterialTheme.typography.labelMedium)
            if (showLogTime) Button(onClick = { onLogTime(if (day <= today) day else today) }, colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent)) {
                Text(stringResource(Res.string.cal_log_time))
            }
        }
        if (wide) {
            val share = (week.questMinutes / (goal * 60f)).coerceIn(0f, 1f)
            Box(Modifier.fillMaxWidth().height(3.dp).background(colors.track)) { Box(Modifier.fillMaxWidth(share).height(3.dp).background(colors.accent)) }
        }
        // Day heads
        Row(Modifier.padding(start = 44.dp, top = 6.dp)) {
            for (d in days) {
                val sum = QuestReport.dayMinutes(ui.projection, d, ui.zone, ui.now).filterKeys { it != null }.values.sum()
                Column(Modifier.weight(1f).background(if (d == today) colors.accent.copy(alpha = 0.08f) else colors.bg).padding(4.dp)) {
                    Text(Format.dayShortMonth(d), style = MaterialTheme.typography.labelMedium, color = if (d == today) colors.accent else colors.ink1, maxLines = 1)
                    Text("${Format.questHours(sum)} h", style = MaterialTheme.typography.labelSmall, color = colors.ink2)
                }
            }
        }
        val plannedByDay = Occurrences.tasksBetween(ui.quests, days.first(), days.last()).mapValues { (_, l) -> l.filter { it.task.time != null } }
        val anyEntries = days.any { d -> questBlocks(ui.projection.timers, d, ui.zone, ui.now).isNotEmpty() || plannedByDay[d].orEmpty().isNotEmpty() }
        if (!anyEntries) Text(stringResource(Res.string.cal_empty), color = colors.ink2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 4.dp))
        val scroll = rememberScrollState()
        val density = LocalDensity.current
        LaunchedEffect(anchor) {
            val firstMin = (days.flatMap { questBlocks(ui.projection.timers, it, ui.zone, ui.now) }.map { it.fromMin } + plannedByDay.values.flatten().map { minuteOfDay(it.task.time!!.start) })
                .minOrNull() ?: (7 * 60)
            scroll.scrollTo(with(density) { (HOUR * (minOf(firstMin, 7 * 60) / 60)).roundToPx() })
        }
        Row(Modifier.fillMaxSize().verticalScroll(scroll)) {
            Column(Modifier.width(44.dp)) {
                for (h in 0 until 24) Box(Modifier.height(HOUR)) { Text(minuteLabel(h * 60, ui.settings.clock24h), color = colors.ink2, style = MaterialTheme.typography.labelSmall) }
            }
            for (d in days) DayGrid(d, today, ui, plannedByDay[d].orEmpty(), onEntry, onTask, Modifier.weight(1f))
        }
    }
}

private fun minuteOfDay(t: LocalTime) = t.hour * 60 + t.minute

@Composable
private fun DayGrid(d: LocalDate, today: LocalDate, ui: UiState, planned: List<DayTask>, onEntry: (EntityId) -> Unit, onTask: (DayTask) -> Unit, modifier: Modifier) {
    val line = colors.line
    val green = colors.positive
    val accent = colors.accent
    val work = timelineBlocks(ui.projection.sections, d, ui.zone, ui.now).filter { it.kind != BlockKind.GAP }
    val blocks = questBlocks(ui.projection.timers, d, ui.zone, ui.now)
    // Planned and recorded side by side, so both stay readable and can be opened.
    val placed = layoutEntries<Any>(blocks.map { it to (it.fromMin to it.toMin) } + planned.map { it to (minuteOfDay(it.task.time!!.start) to minuteOfDay(it.task.time!!.end)) })
    val nowMin = if (d == today) ((ui.now - d.atStartOfDayIn(ui.zone)).inWholeMinutes).toInt() else null
    val workDesc = work.map { stringResource(Res.string.cal_work_desc, minuteLabel(it.fromMin, ui.settings.clock24h), minuteLabel(it.toMin, ui.settings.clock24h)) }
    BoxWithConstraints(
        modifier.height(HOUR * 24).background(if (d == today) colors.accent.copy(alpha = 0.05f) else colors.bg)
            .semantics { if (workDesc.isNotEmpty()) contentDescription = workDesc.joinToString(", ") }
            .drawBehind {
                val perMin = size.height / 1440f
                for (h in 0..24) drawLine(line, Offset(0f, h * 60 * perMin), Offset(size.width, h * 60 * perMin), 1f)
                drawLine(line, Offset(0f, 0f), Offset(0f, size.height), 1f)
                for (w in work) drawRect(green.copy(alpha = 0.8f), Offset(2f, w.fromMin * perMin), Size(3.dp.toPx(), maxOf(2f, (w.toMin - w.fromMin) * perMin)))
                nowMin?.let { drawLine(accent, Offset(0f, it * perMin), Offset(size.width, it * perMin), 2f) }
            },
    ) {
        val laneArea = maxWidth - 8.dp
        for (p in placed) {
            val planned = p.id as? DayTask
            if (planned != null) {
                PlannedBlock(planned, ui, Modifier.offset(x = 7.dp + laneArea / p.lanes * p.lane, y = HOUR * (p.from / 60f)).width(laneArea / p.lanes - 1.dp),
                    HOUR * ((p.to - p.from) / 60f)) { onTask(planned) }
                continue
            }
            val b = p.id as QuestBlock
            val q = ui.quests.quests[b.quest ?: EntityId("")]
            val c = q?.let { QuestColors.color(it.color, colors.dark, colors.ink3) } ?: colors.ink3
            val title = ui.quests.task(b.task)?.title ?: ""
            val laneWidth: Dp = laneArea / p.lanes
            val top = HOUR * (b.fromMin / 60f)
            val height = HOUR * ((b.toMin - b.fromMin) / 60f)
            val desc = stringResource(Res.string.cal_entry_desc, title, q?.name ?: stringResource(Res.string.section_other),
                minuteLabel(b.fromMin, ui.settings.clock24h), minuteLabel(b.toMin, ui.settings.clock24h))
            Box(
                Modifier.offset(x = 7.dp + laneWidth * p.lane, y = top).width(laneWidth - 1.dp).height(if (height < 2.dp) 2.dp else height)
                    .drawBehind { hatch(c, Offset.Zero, size) }
                    .clickable { onEntry(b.timer) }
                    .semantics(mergeDescendants = true) { contentDescription = desc },
            ) {
                if (height >= 24.dp) Column(Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) {
                    Text(title, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (height >= 40.dp) Text("${minuteLabel(b.fromMin, ui.settings.clock24h)}–${minuteLabel(b.toMin, ui.settings.clock24h)}", style = MaterialTheme.typography.labelSmall, color = colors.ink2)
                }
            }
        }
    }
}

/** A planned task: only an outline, so it cannot be taken for recorded time. */
@Composable
private fun PlannedBlock(t: DayTask, ui: UiState, modifier: Modifier, height: Dp, onClick: () -> Unit) {
    val q = ui.quests.quest(t.task.quest)
    val c = q?.let { QuestColors.color(it.color, colors.dark, colors.ink3) } ?: colors.ink3
    val range = t.task.time!!.let { Format.timeRange(it.start, it.end, ui.settings.clock24h) }
    val desc = stringResource(Res.string.cal_planned_desc, t.task.title, range)
    val shape = RoundedCornerShape(4.dp)
    Box(
        modifier.height(maxOf(height, 12.dp)).alpha(if (t.task.done) 0.55f else 1f).background(c.copy(alpha = 0.08f), shape).border(1.5.dp, c, shape)
            .clickable(onClick = onClick).semantics(mergeDescendants = true) { contentDescription = desc },
    ) {
        if (height >= 24.dp) Column(Modifier.padding(horizontal = 5.dp, vertical = 2.dp)) {
            Text(t.task.title, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textDecoration = if (t.task.done) TextDecoration.LineThrough else null)
            if (height >= 40.dp) Text(range, style = MaterialTheme.typography.labelSmall, color = colors.ink2, maxLines = 1)
        }
    }
}
