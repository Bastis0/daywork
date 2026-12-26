package de.daywork.app.ui.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.daywork.app.format.Format
import de.daywork.app.platform.ProvideLanguage
import de.daywork.app.settings.ThemeMode
import de.daywork.app.state.AppState
import de.daywork.app.ui.theme.DayWorkTheme
import de.daywork.app.ui.theme.colors
import de.daywork.core.command.DueReminder
import de.daywork.core.command.TaskReminders
import de.daywork.core.model.EntityId
import kotlinx.datetime.LocalDate

/**
 * The phone's reminder over the lock screen: the reminder of task [id] on [date], live from the app state. [onGone] when
 * the task was done, deleted or moved meanwhile (e.g. by another device).
 */
@Composable
fun ReminderScreen(
    state: AppState, id: EntityId, date: LocalDate,
    onGone: () -> Unit, onOpen: (DueReminder) -> Unit, onClose: (DueReminder) -> Unit, onFocus: (DueReminder) -> Unit,
) {
    val ui by state.ui.collectAsState()
    val r = TaskReminders.of(ui.projection, id, date, ui.zone)
    LaunchedEffect(r == null) { if (r == null) onGone() }
    val dark = when (ui.settings.themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    ProvideLanguage(Format.language) {
        DayWorkTheme(dark = dark) {
            Box(Modifier.fillMaxSize().background(colors.bg).padding(16.dp), contentAlignment = Alignment.Center) {
                if (r != null) Column(Modifier.widthIn(max = 440.dp).fillMaxWidth()) {
                    Text("DayWork", Modifier.padding(start = 14.dp, bottom = 8.dp), color = colors.ink2, style = MaterialTheme.typography.labelMedium)
                    ReminderRow(
                        r, ui, ui.now, Modifier.background(colors.surface, RoundedCornerShape(12.dp)),
                        onOpen = { onOpen(r) }, onClose = { onClose(r) }, onFocus = { onFocus(r) },
                    )
                }
            }
        }
    }
}
