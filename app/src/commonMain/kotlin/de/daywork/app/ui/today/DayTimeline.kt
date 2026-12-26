package de.daywork.app.ui.today

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.ui.theme.colors
import de.daywork.app.ui.calendar.hatch
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.datetime.LocalTime
import org.jetbrains.compose.resources.stringResource

private fun label(min: Int, clock24h: Boolean) =
    if (min >= 1440) "24:00" else Format.time(LocalTime(min / 60, min % 60), clock24h)

/** How a time entry is shown: color (null = grey, no quest) and the text for screen readers. */
data class QuestBlockStyle(val color: Color?, val title: String)

/** Vertical day timeline: green work track, dashed gaps, hatched time entries, now line (spec 7.1). */
@Composable
fun DayTimeline(
    blocks: List<TimelineBlock>, nowMin: Int?, clock24h: Boolean, modifier: Modifier = Modifier,
    quests: List<QuestBlock> = emptyList(), styleOf: (QuestBlock) -> QuestBlockStyle = { QuestBlockStyle(null, "") },
    onQuestBlock: (QuestBlock) -> Unit = {},
) {
    val (from, to) = visibleRange(blocks + quests.map { TimelineBlock(BlockKind.WORK, it.fromMin, it.toMin, null) }, nowMin)
    val hourHeight = 36.dp
    val hours = (to - from) / 60
    val green = colors.positive
    val line = colors.line
    val ink = colors.ink3
    val accent = colors.accent
    val parts = blocks.map {
        val a = label(it.fromMin, clock24h)
        val b = label(it.toMin, clock24h)
        when (it.kind) {
            BlockKind.WORK -> stringResource(Res.string.timeline_work, a, b)
            BlockKind.GAP -> stringResource(Res.string.timeline_gap, a, b)
            BlockKind.RUNNING -> stringResource(Res.string.timeline_running, a)
        }
    }
    val questParts = quests.map {
        val st = styleOf(it)
        if (it.running) stringResource(Res.string.timeline_entry_running, st.title, label(it.fromMin, clock24h))
        else stringResource(Res.string.timeline_entry, st.title, label(it.fromMin, clock24h), label(it.toMin, clock24h))
    }
    val grey = colors.ink3
    val styles = quests.map { styleOf(it) }
    val empty = stringResource(Res.string.timeline_empty)
    val desc = if (parts.isEmpty() && questParts.isEmpty()) empty else (parts + questParts).joinToString(", ")
    val shape = RoundedCornerShape(8.dp)
    Column(modifier.fillMaxWidth().background(colors.surface, shape).border(1.dp, colors.line, shape).padding(12.dp)) {
        Text(stringResource(Res.string.timeline_title), style = MaterialTheme.typography.titleSmall)
        if (blocks.isEmpty() && quests.isEmpty()) Text(empty, color = colors.ink2, style = MaterialTheme.typography.bodySmall)
        Row(Modifier.padding(top = 8.dp).semantics(mergeDescendants = true) { contentDescription = desc }) {
            Column(Modifier.width(48.dp)) {
                for (h in 0 until hours) {
                    Box(Modifier.height(hourHeight)) {
                        Text(label(from + h * 60, clock24h), color = colors.ink2, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            Canvas(Modifier.weight(1f).height(hourHeight * hours).pointerInput(quests, from, to) {
                detectTapGestures { pos ->
                    val perMin = size.height / (to - from).toFloat()
                    val minute = from + (pos.y / perMin).toInt()
                    quests.lastOrNull { minute in it.fromMin..it.toMin && pos.x > 28.dp.toPx() }?.let(onQuestBlock)
                }
            }) {
                val perMin = size.height / (to - from)
                for (h in 0..hours) drawLine(line, Offset(0f, h * 60 * perMin), Offset(size.width, h * 60 * perMin), 1f)
                val trackX = 8.dp.toPx()
                val trackW = 14.dp.toPx()
                for (b in blocks) {
                    val y1 = (b.fromMin - from) * perMin
                    val y2 = (b.toMin - from) * perMin
                    when (b.kind) {
                        BlockKind.GAP -> drawLine(
                            ink, Offset(trackX + trackW / 2, y1), Offset(trackX + trackW / 2, y2), 2f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
                        )
                        else -> drawRoundRect(
                            green.copy(alpha = if (b.kind == BlockKind.RUNNING) 0.55f else 0.85f),
                            Offset(trackX, y1), Size(trackW, maxOf(2f, y2 - y1)), CornerRadius(4f, 4f),
                        )
                    }
                }
                val laneX = 30.dp.toPx()
                quests.forEachIndexed { i, q ->
                    val y1 = (q.fromMin - from) * perMin
                    val y2 = (q.toMin - from) * perMin
                    val c = styles[i].color ?: grey
                    hatch(c, Offset(laneX, y1), Size(size.width - laneX - 4.dp.toPx(), maxOf(3f, y2 - y1)))
                }
                if (nowMin != null && nowMin in from..to) {
                    val y = (nowMin - from) * perMin
                    drawLine(accent, Offset(0f, y), Offset(size.width, y), 2f)
                }
            }
        }
    }
}
