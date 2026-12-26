package de.daywork.app.ui.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.state.UiState
import de.daywork.app.ui.quests.QuestColors
import de.daywork.app.ui.theme.colors
import de.daywork.core.command.DueReminder
import kotlin.time.Instant
import org.jetbrains.compose.resources.stringResource

/** Whole minutes until [start], rounded up; 0 when it has begun. */
fun minutesUntil(start: Instant, now: Instant): Int = ((start - now).inWholeSeconds.coerceAtLeast(0) + 59).toInt() / 60

/** One reminder: topic dot, title, time and how long until it starts; Schließen, Fokus starten, Öffnen (desktop popup, phone lock screen). */
@Composable
fun ReminderRow(r: DueReminder, ui: UiState, now: Instant, modifier: Modifier, onOpen: () -> Unit, onClose: () -> Unit, onFocus: () -> Unit) {
    val q = ui.quests.quest(r.task.task.quest)
    val range = Format.timeRange(r.time.start, r.time.end, ui.settings.clock24h)
    val left = minutesUntil(r.start, now)
    val rest = if (left > 0) stringResource(Res.string.planned_in, reminderText(left)) else stringResource(Res.string.planned_now)
    Column(modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.padding(end = 8.dp).size(8.dp).background(q?.let { QuestColors.color(it.color, colors.dark, colors.ink3) } ?: colors.ink3, CircleShape))
            Column {
                Text(r.task.task.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("$range, $rest", color = colors.ink2, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            TextButton(onClick = onClose) { Text(stringResource(Res.string.close)) }
            OutlinedButton(onClick = onFocus) { Text(stringResource(Res.string.planned_focus), maxLines = 1) }
            Button(onClick = onOpen) { Text(stringResource(Res.string.planned_open)) }
        }
    }
}
