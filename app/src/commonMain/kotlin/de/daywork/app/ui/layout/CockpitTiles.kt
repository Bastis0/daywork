package de.daywork.app.ui.layout

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.state.UiState
import de.daywork.app.ui.theme.colors
import de.daywork.app.ui.theme.track
import de.daywork.app.ui.work.diffColor
import de.daywork.app.ui.work.tileProgress
import de.daywork.core.report.PeriodSummary
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.stringResource

data class WeekBar(val date: LocalDate, val ist: Int, val soll: Int, val today: Boolean, val future: Boolean)

/** The seven days of [week] (Monday first) for the bars tile. */
fun weekBars(week: PeriodSummary, today: LocalDate): List<WeekBar> =
    week.days.take(7).map { WeekBar(it.date, if (it.date > today) 0 else it.istMinutes, it.sollMinutes, it.date == today, it.date > today) }

/** Minutes of the full bar height: the largest Ist or Soll, at least one hour. */
fun barScale(bars: List<WeekBar>): Int = maxOf(60, bars.maxOfOrNull { maxOf(it.ist, it.soll) } ?: 0)

/** Today's Ist ÷ Soll as a ring; „kein Soll“ on days without one (never a full or NaN ring). */
@Composable
fun DayRing(ui: UiState, size: Dp) {
    val t = ui.today
    val f = ui.settings.hourFormat
    val progress = tileProgress(t.istMinutes, t.sollMinutes)
    val ist = Format.duration(t.istMinutes, f)
    val soll = Format.duration(t.sollMinutes, f)
    val desc = stringResource(Res.string.ring_desc, ist, soll, (progress * 100).toInt())
    val trackColor = colors.track
    val arc = colors.positive
    Box(Modifier.size(size).clearAndSetSemantics { contentDescription = desc }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = this.size.minDimension * 0.09f
            val inset = w / 2
            val box = androidx.compose.ui.geometry.Size(this.size.width - w, this.size.height - w)
            drawArc(trackColor, 0f, 360f, false, Offset(inset, inset), box, style = Stroke(w))
            if (progress > 0f) drawArc(arc, -90f, 360f * progress, false, Offset(inset, inset), box, style = Stroke(w, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(ist, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            Text(if (t.sollMinutes > 0) stringResource(Res.string.ring_of, soll) else stringResource(Res.string.ring_no_soll),
                color = colors.ink2, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** „Woche“: Ist / Soll, difference up to today, bars Mo–So with a dashed Soll line; today's bar lighter while work runs. */
@Composable
fun WeekBarsTile(ui: UiState, compact: Boolean, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val f = ui.settings.hourFormat
    val w = ui.week
    val bars = weekBars(w, ui.today.date)
    val scale = barScale(bars)
    val sollLine = bars.maxOfOrNull { it.soll } ?: 0
    val line = colors.lineStrong
    val green = colors.positive
    val running = ui.running != null
    val weekSoll = w.days.sumOf { it.sollMinutes }
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.week_short), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(Res.string.ist_soll, Format.duration(w.istMinutes, f), Format.duration(weekSoll, f)), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(Res.string.tile_diff_to_date, Format.diff(w.diffToDateMinutes, f)), color = diffColor(w.diffToDateMinutes), style = MaterialTheme.typography.bodySmall)
            if (!compact) { Box(Modifier.weight(1f)); TextButton(onClick = onOpen) { Text(stringResource(Res.string.week_open)) } }
        }
        val runningText = stringResource(Res.string.month_running)
        val barsDesc = stringResource(Res.string.week_bars_desc, bars.joinToString(", ") { b ->
            Format.weekdayShort(b.date) + " " + (if (b.future) "–" else Format.duration(b.ist, f)) + if (b.today && running) " ($runningText)" else ""
        })
        Row(
            Modifier.fillMaxWidth().height(if (compact) 56.dp else 130.dp).padding(top = 8.dp).clearAndSetSemantics { contentDescription = barsDesc }.drawBehind {
                if (sollLine > 0) {
                    val y = size.height * (1f - 0.85f * sollLine.toFloat() / scale)   // bars use 85 % of the height
                    drawLine(line, Offset(0f, y), Offset(size.width, y), 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)))
                }
            },
            horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 14.dp), verticalAlignment = Alignment.Bottom,
        ) {
            for (b in bars) {
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                    val frac = (b.ist.toFloat() / scale).coerceIn(0f, 1f)
                    val barH = if (frac > 0f) maxHeight * frac * 0.85f else 3.dp
                    val hatch = b.today && running && frac > 0f
                    val stripe = colors.surface.copy(alpha = 0.35f)
                    Box(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(barH)
                            .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 2.dp, bottomEnd = 2.dp))
                            .background(if (frac > 0f) green else colors.track)
                            .drawBehind {
                                if (!hatch) return@drawBehind
                                // Running today: diagonal stripes, so „läuft“ is not told by colour alone.
                                var x = -size.height
                                while (x < size.width) { drawLine(stripe, Offset(x, size.height), Offset(x + size.height, 0f), 3.dp.toPx()); x += 9.dp.toPx() }
                            },
                    )
                    if (!compact && !b.future) Text(Format.duration(b.ist, f), Modifier.align(Alignment.BottomCenter).padding(bottom = barH + 2.dp),
                        color = colors.ink2, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        if (!compact) Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            for (b in bars) Text(Format.weekdayShort(b.date), Modifier.weight(1f), color = if (b.today) colors.ink1 else colors.ink2,
                fontWeight = if (b.today) FontWeight.SemiBold else FontWeight.Normal, style = MaterialTheme.typography.labelSmall,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}
