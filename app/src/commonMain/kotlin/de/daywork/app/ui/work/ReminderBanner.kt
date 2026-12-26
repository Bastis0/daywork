package de.daywork.app.ui.work

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.state.UiState
import de.daywork.app.ui.theme.colors
import de.daywork.core.command.Reminder
import org.jetbrains.compose.resources.stringResource

/** "Arbeitest du noch?" inside the app (notifications follow with plan 4b). */
@Composable
fun ReminderBanner(ui: UiState, onContinue: () -> Unit, onStop: () -> Unit) {
    val r = ui.banner ?: return
    val shape = RoundedCornerShape(10.dp)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).background(colors.elevated, shape)
            .border(1.dp, colors.accent.copy(alpha = 0.4f), shape).padding(12.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Text(stringResource(Res.string.still_working), style = MaterialTheme.typography.titleMedium)
        Text(
            when (r) {
                Reminder.StillWorkingLate -> stringResource(Res.string.still_working_late, ui.settings.lateHour)
                else -> stringResource(Res.string.still_working_long, Format.duration(ui.settings.maxContinuousMinutes, ui.settings.hourFormat))
            },
            color = colors.ink2, style = MaterialTheme.typography.bodyMedium,
        )
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onContinue) { Text(stringResource(Res.string.still_working_yes)) }
            TextButton(onClick = onStop) { Text(stringResource(Res.string.still_working_stop)) }
        }
    }
}
