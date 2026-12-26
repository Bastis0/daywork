package de.daywork.app.ui.plan

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.state.UiState
import de.daywork.app.ui.quests.QuestColors
import de.daywork.app.ui.theme.colors
import de.daywork.core.projection.Recurrence
import org.jetbrains.compose.resources.stringResource

/** List of recurring task rules; tap edits a rule. */
@Composable
fun RecurringDialog(ui: UiState, state: de.daywork.app.state.AppState, onEdit: (Recurrence) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.plan_recurring)) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
        text = {
            Column {
                val rules = ui.quests.activeRecurrences
                val ids = ui.quests.recurrences.keys
                for (h in ui.quests.hints.filter { it.entity in ids && it.event.value !in ui.settings.seenHints }) {
                    Text(ui.quests.recurrences[h.entity]?.title ?: "", style = MaterialTheme.typography.labelMedium)
                    de.daywork.app.ui.tasks.HintRow(h, ui, state)
                }
                if (rules.isEmpty()) {
                    Text(stringResource(Res.string.recurring_empty))
                    Text(stringResource(Res.string.recurring_hint), color = colors.ink2, style = MaterialTheme.typography.bodySmall)
                }
                for (r in rules) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onEdit(r) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    val q = ui.quests.quest(r.quest)
                    androidx.compose.foundation.layout.Box(Modifier.size(8.dp).background(q?.let { QuestColors.color(it.color, colors.dark, colors.ink3) } ?: colors.ink4, CircleShape))
                    Column(Modifier.padding(start = 10.dp)) {
                        Text(r.title)
                        val time = r.time?.let { " · " + Format.timeRange(it.start, it.end, ui.settings.clock24h) }.orEmpty()
                        Text(ruleText(r) + time, color = colors.ink2, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
    )
}
