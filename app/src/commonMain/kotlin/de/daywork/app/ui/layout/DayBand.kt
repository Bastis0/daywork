package de.daywork.app.ui.layout

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.state.UiState
import de.daywork.app.ui.quests.QuestColors
import de.daywork.app.ui.theme.appearance
import de.daywork.app.ui.theme.cardRadiusDp
import de.daywork.app.ui.theme.colors
import de.daywork.app.ui.theme.styledCard
import de.daywork.app.ui.theme.track
import de.daywork.app.ui.today.BlockKind
import de.daywork.app.ui.today.QuestBlock
import de.daywork.app.ui.today.TimelineBlock
import de.daywork.app.ui.today.questBlocks
import de.daywork.app.ui.today.timelineBlocks
import de.daywork.core.model.EntityId
import de.daywork.core.recurrence.DayTask
import de.daywork.core.recurrence.Occurrences
import kotlinx.datetime.LocalTime
import kotlinx.datetime.atStartOfDayIn
import org.jetbrains.compose.resources.stringResource

/** A planned task of the day (open, with a time), minutes since local midnight. */
data class PlannedBlock(val task: EntityId, val title: String, val fromMin: Int, val toMin: Int)

/** Open tasks with a planned time, by start. */
fun plannedBlocks(tasks: List<DayTask>): List<PlannedBlock> = tasks
    .filter { !it.task.done && it.task.time != null }
    .map { t ->
        val p = t.task.time!!
        val from = p.start.hour * 60 + p.start.minute
        val to = (p.end.hour * 60 + p.end.minute).let { if (it <= from) 1440 else it }   // across midnight: up to the day's end
        PlannedBlock(t.task.id, t.task.title, from, to)
    }
    .sortedBy { it.fromMin }

/** Shown span of the band: 07:00–19:00, grown to whole hours around every block and the now line. */
fun bandRange(work: List<TimelineBlock>, focus: List<QuestBlock>, planned: List<PlannedBlock>, nowMin: Int?): Pair<Int, Int> {
    val mins = work.flatMap { listOf(it.fromMin, it.toMin) } + focus.flatMap { listOf(it.fromMin, it.toMin) } +
        planned.flatMap { listOf(it.fromMin, it.toMin) } + listOfNotNull(nowMin)
    val from = minOf(7 * 60, (mins.minOrNull() ?: 7 * 60) / 60 * 60).coerceAtLeast(0)
    val to = maxOf(19 * 60, ((mins.maxOrNull() ?: 0) + 59) / 60 * 60).coerceAtMost(24 * 60)
    return from to to
}

/** Hour label of the band: „07“ with the 24-hour clock, „7“ / „12“ with the 12-hour clock. */
fun bandHourLabel(min: Int, clock24h: Boolean): String {
    val h = (min / 60) % 24
    return if (clock24h) h.toString().padStart(2, '0') else (if (h % 12 == 0) 12 else h % 12).toString()
}

private fun bandLabel(min: Int, clock24h: Boolean) = if (min >= 1440) "24:00" else Format.time(LocalTime(min / 60, min % 60), clock24h)

/** Horizontal day band (layout „Tagesband“): lane „Arbeit“ (work sections), lane „Fokus“ (time entries and planned tasks), now line. */
@Composable
fun DayBand(ui: UiState, compact: Boolean, onEntry: (EntityId) -> Unit, modifier: Modifier = Modifier) {
    val date = ui.today.date
    val work = timelineBlocks(ui.projection.sections, date, ui.zone, ui.now)
    val focus = questBlocks(ui.projection.timers, date, ui.zone, ui.now)
    val planned = plannedBlocks(Occurrences.tasksOn(ui.quests, date))
    val nowMin = ((ui.now - date.atStartOfDayIn(ui.zone)).inWholeMinutes).toInt()
    val (from, to) = bandRange(work, focus, planned, nowMin)
    val c24 = ui.settings.clock24h
    val noQuest = stringResource(Res.string.section_other)
    fun titleOf(b: QuestBlock) = ui.quests.task(b.task)?.title ?: ui.quests.quests[b.quest ?: EntityId("")]?.name ?: noQuest
    val parts = work.map {
        val a = bandLabel(it.fromMin, c24); val b = bandLabel(it.toMin, c24)
        when (it.kind) {
            BlockKind.WORK -> stringResource(Res.string.timeline_work, a, b)
            BlockKind.GAP -> stringResource(Res.string.timeline_gap, a, b)
            BlockKind.RUNNING -> stringResource(Res.string.timeline_running, a)
        }
    } + focus.map {
        if (it.running) stringResource(Res.string.timeline_entry_running, titleOf(it), bandLabel(it.fromMin, c24))
        else stringResource(Res.string.timeline_entry, titleOf(it), bandLabel(it.fromMin, c24), bandLabel(it.toMin, c24))
    } + planned.map { stringResource(Res.string.band_planned, it.title, bandLabel(it.fromMin, c24), bandLabel(it.toMin, c24)) }
    val desc = stringResource(Res.string.band_desc, if (parts.isEmpty()) stringResource(Res.string.timeline_empty) else parts.joinToString(", "))
    val laneH: Dp = if (compact) 12.dp else 28.dp
    val focusTop: Dp = if (compact) 18.dp else 40.dp
    val focusH: Dp = if (compact) 8.dp else 28.dp
    val labelsTop: Dp = focusTop + focusH + 6.dp
    val green = colors.positive
    val accent = colors.accent
    val dark = colors.dark
    val grey = colors.ink3
    val a = appearance
    Column(modifier.fillMaxWidth().styledCard(a, cardRadiusDp(a), colors.surface, colors.line).padding(horizontal = 16.dp, vertical = 12.dp)) {
        if (!compact) Text(stringResource(Res.string.band_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(bottom = 8.dp))
        Row(Modifier.semantics(mergeDescendants = true) { contentDescription = desc }) {
            if (!compact) Column(Modifier.width(56.dp)) {
                Text(stringResource(Res.string.band_work), Modifier.height(focusTop).padding(top = 8.dp), color = colors.ink2, style = MaterialTheme.typography.labelSmall)
                Text(stringResource(Res.string.band_focus), Modifier.padding(top = 6.dp), color = colors.ink2, style = MaterialTheme.typography.labelSmall)
            }
            BoxWithConstraints(Modifier.weight(1f).height(labelsTop + 16.dp)) {
                val w = maxWidth
                fun x(min: Int): Dp = w * ((min.coerceIn(from, to) - from).toFloat() / (to - from))   // DST: 25-hour days stay inside
                val step = if (compact) 180 else 60
                for (h in from..to step 60) {
                    if (!compact) Box(Modifier.offset(x = x(h)).width(1.dp).height(focusTop + focusH).background(colors.line))
                }
                Box(Modifier.fillMaxWidth().height(laneH).background(colors.track, RoundedCornerShape(6.dp)))
                for (b in work) if (b.kind != BlockKind.GAP) {
                    val shape = if (b.kind == BlockKind.RUNNING) RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp) else RoundedCornerShape(6.dp)
                    Box(Modifier.offset(x = x(b.fromMin)).width(maxOf(2.dp, x(b.toMin) - x(b.fromMin))).height(laneH).background(green, shape))
                }
                for (b in focus) {
                    val q = ui.quests.quests[b.quest ?: EntityId("")]
                    val tint = q?.let { QuestColors.color(it.color, dark, grey) } ?: grey
                    Box(
                        Modifier.offset(x = x(b.fromMin), y = focusTop).width(maxOf(2.dp, x(b.toMin) - x(b.fromMin))).height(focusH)
                            .background(tint.copy(alpha = 0.25f), RoundedCornerShape(6.dp)).border(1.dp, tint, RoundedCornerShape(6.dp))
                            .then(if (compact) Modifier else Modifier.clickable { onEntry(b.timer) }).padding(horizontal = 6.dp),   // compact: too small to tap
                        contentAlignment = Alignment.CenterStart,
                    ) { if (!compact) Text(titleOf(b), maxLines = 1, overflow = TextOverflow.Clip, style = MaterialTheme.typography.labelSmall) }
                }
                for (p in planned) {
                    Box(
                        Modifier.offset(x = x(p.fromMin), y = focusTop).width(maxOf(2.dp, x(p.toMin) - x(p.fromMin))).height(focusH)
                            .drawBehind {
                                drawRoundRect(accent, cornerRadius = CornerRadius(6.dp.toPx()),
                                    style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f))))
                            }.padding(horizontal = 6.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) { if (!compact) Text(p.title, maxLines = 1, overflow = TextOverflow.Clip, color = accent, style = MaterialTheme.typography.labelSmall) }
                }
                if (nowMin in from..to) Box(Modifier.offset(x = x(nowMin) - 1.dp, y = (-4).dp).width(2.dp).height(focusTop + focusH + 8.dp).background(colors.negative))
                for (h in from until to step step) {
                    Text(bandHourLabel(h, c24), Modifier.offset(x = x(h), y = labelsTop), color = colors.ink2, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
