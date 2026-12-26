package de.daywork.app.ui.work

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.state.UiState
import de.daywork.app.ui.Icons
import de.daywork.app.ui.theme.appearance
import de.daywork.app.ui.theme.bigNumberStyle
import de.daywork.app.ui.theme.cardRadiusDp
import de.daywork.app.ui.theme.colors
import de.daywork.app.ui.theme.styledCard
import de.daywork.app.ui.theme.track
import de.daywork.core.model.Place
import de.daywork.core.report.PauseHint
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource

@Composable
fun diffColor(minutes: Int): Color = when {
    minutes > 0 -> colors.positive
    minutes < 0 -> colors.negative
    else -> colors.ink2
}

/** Today's work time with start/stop (spec 7.1/7.2). [collapsed] = one line (phone, other areas). */
@Composable
fun WorkCard(ui: UiState, collapsed: Boolean, onStart: (Place?) -> Unit, onStop: () -> Unit, onOpenDay: () -> Unit, onAddWork: (() -> Unit)?, startStop: Boolean = true) {
    val f = ui.settings.hourFormat
    val t = ui.today
    val ist = Format.duration(t.istMinutes, f)
    val soll = Format.duration(t.sollMinutes, f)
    val diff = Format.diff(t.diffMinutes, f)
    val cardDesc = stringResource(Res.string.work_card_desc, ist, soll, diff)
    val a = appearance
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            .styledCard(a, cardRadiusDp(a), colors.surface, colors.line)
            .padding(horizontal = if (collapsed) 12.dp else 16.dp, vertical = if (collapsed) 4.dp else 12.dp),
    ) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.semantics(mergeDescendants = true) { contentDescription = cardDesc }
                    .clickable(onClickLabel = cardDesc, onClick = onOpenDay),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (ui.running != null) Box(Modifier.size(7.dp).background(colors.positive, CircleShape))
                Text(
                    stringResource(Res.string.ist_soll, ist, soll),
                    style = if (collapsed) MaterialTheme.typography.titleMedium else bigNumberStyle(a),
                )
                Text(diff, color = diffColor(t.diffMinutes), style = MaterialTheme.typography.titleMedium)
            }
            if (startStop) StartStop(ui, collapsed, onStart, onStop)
        }
        if (collapsed) return@Column
        val running = ui.running
        val status = if (running != null) {
            val since = Format.time(running.start.toLocalDateTime(ui.zone).time, ui.settings.clock24h)
            if (running.place != null) stringResource(Res.string.running_since, since, Format.place(running.place))
            else stringResource(Res.string.running_since_no_place, since)
        } else stringResource(Res.string.stopped)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
            Text(status, color = colors.ink2, style = MaterialTheme.typography.bodyMedium)
            if (onAddWork != null) TextButton(onClick = onAddWork, modifier = Modifier.heightIn(min = 48.dp)) { Text("+ " + stringResource(Res.string.menu_add_work)) }
        }
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((label, p) in listOf(stringResource(Res.string.week_short) to ui.week, stringResource(Res.string.month_tile) to ui.month))
                PeriodTile(label, p.istMinutes, p.days.sumOf { it.sollMinutes }, p.diffToDateMinutes, f)
        }
        Markers(ui, onOpenDay)
    }
}

/** Share of the period's Soll already worked, 0..1; 0 when there is no Soll (holiday week, part-time rule). */
fun tileProgress(istMinutes: Int, sollMinutes: Int): Float =
    if (sollMinutes <= 0) 0f else (istMinutes.toFloat() / sollMinutes).coerceIn(0f, 1f)

/** Woche/Monat tile: Ist / Soll of the whole period, the difference up to today, and a thin progress bar. */
@Composable
fun PeriodTile(label: String, istMinutes: Int, sollMinutes: Int, diffToDateMinutes: Int, f: de.daywork.app.settings.HourFormat) {
    val progress = tileProgress(istMinutes, sollMinutes)
    val ist = Format.duration(istMinutes, f)
    val soll = Format.duration(sollMinutes, f)
    val diff = Format.diff(diffToDateMinutes, f)
    val desc = stringResource(Res.string.tile_desc, label, ist, soll, diff, (progress * 100).toInt())
    Column(
        Modifier.width(IntrinsicSize.Max).widthIn(min = 150.dp).background(colors.elevated, RoundedCornerShape(12.dp))
            .clearAndSetSemantics { contentDescription = desc; progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f) }.padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Text(label, color = colors.ink2, style = MaterialTheme.typography.labelSmall)
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(Res.string.ist_soll, ist, soll), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(Res.string.tile_diff_to_date, diff), color = diffColor(diffToDateMinutes), style = MaterialTheme.typography.bodySmall)
        }
        Box(
            Modifier.padding(top = 6.dp).fillMaxWidth().height(4.dp).background(colors.track, RoundedCornerShape(2.dp)),
        ) { Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(colors.positive, RoundedCornerShape(2.dp))) }
    }
}

/** Holiday, absences, pause hints and the conflict link of today (shared with the Cockpit ring tile). */
@Composable
internal fun Markers(ui: UiState, onOpenDay: () -> Unit) {
    val t = ui.today
    val lines = buildList {
        t.holiday?.let { add(stringResource(Res.string.holiday, Format.holiday(it)) to colors.ink2) }
        t.absences.forEach { a ->
            add("${Format.absenceKind(a.kind)} · ${stringResource(if (a.credited) Res.string.credited_short else Res.string.not_credited_short)}" to colors.ink2)
        }
        when (t.pauseHint) {
            PauseHint.BELOW_30_AFTER_6H -> add(stringResource(Res.string.pause_hint_30) to colors.accent)
            PauseHint.BELOW_45_AFTER_9H -> add(stringResource(Res.string.pause_hint_45) to colors.accent)
            PauseHint.NONE -> Unit
        }
    }
    for ((text, color) in lines) Text(text, color = color, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
    if (t.needsAttention) {
        Text(
            stringResource(Res.string.attention), color = colors.negative, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 4.dp).heightIn(min = 48.dp).clickable(onClick = onOpenDay).padding(vertical = 14.dp),
        )
    }
}

@Composable
private fun StartStop(ui: UiState, collapsed: Boolean, onStart: (Place?) -> Unit, onStop: () -> Unit) {
    val enabled = !ui.pending
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (ui.pending) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.accent)
        if (ui.running != null) {
            val desc = stringResource(Res.string.stop_desc)
            OutlinedButton(
                onClick = onStop, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = desc },
                colors = ButtonDefaults.outlinedButtonColors(containerColor = colors.overlay, contentColor = colors.ink1),
            ) {
                Icon(Icons.Stop, null, Modifier.size(14.dp))
                if (!collapsed) Text(stringResource(Res.string.stop), Modifier.padding(start = 6.dp))
            }
        } else {
            for ((place, text, desc) in listOf(
                Triple(Place.OFFICE, Res.string.start_office, Res.string.start_office_desc),
                Triple(Place.HOME, Res.string.start_home, Res.string.start_home_desc),
            )) {
                val d = stringResource(desc)
                val primary = place == (ui.settings.lastPlace ?: Place.OFFICE)
                val mod = Modifier.heightIn(min = 48.dp).semantics { contentDescription = d }
                if (primary) Button(onClick = { onStart(place) }, enabled = enabled, modifier = mod) {
                    Icon(Icons.Play, null, Modifier.size(14.dp)); Text(stringResource(text), Modifier.padding(start = 6.dp))
                } else OutlinedButton(onClick = { onStart(place) }, enabled = enabled, modifier = mod) {
                    Icon(Icons.Play, null, Modifier.size(14.dp)); Text(stringResource(text), Modifier.padding(start = 6.dp))
                }
                if (collapsed) break
            }
        }
    }
}
