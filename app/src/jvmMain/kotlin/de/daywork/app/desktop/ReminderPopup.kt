package de.daywork.app.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberDialogState
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.platform.ProvideLanguage
import de.daywork.app.state.UiState
import de.daywork.app.ui.tasks.ReminderRow
import de.daywork.app.ui.theme.DayWorkTheme
import de.daywork.app.ui.theme.colors
import de.daywork.core.command.DueReminder
import kotlin.time.Instant

private const val W = 400
private const val ROW = 118
private const val MAX = 4

/** Top right: the mini window and the tray sit at the bottom. */
fun reminderPosition(w: Int, screen: java.awt.Rectangle) = java.awt.Point(screen.x + screen.width - w - 24, screen.y + 24)

/**
 * Own small window instead of a system notification: it takes no focus while typing and also appears during "do not
 * disturb" (Bastian, 25.11.2026).
 */
@Composable
fun ReminderPopup(list: List<DueReminder>, ui: UiState, now: Instant, dark: Boolean, onOpen: (DueReminder) -> Unit, onClose: (DueReminder) -> Unit, onFocus: (DueReminder) -> Unit) {
    val shown = list.take(MAX)
    val state = rememberDialogState(
        position = remember { (usableScreens().firstOrNull() ?: java.awt.Rectangle(0, 0, 1280, 800)).let { s -> reminderPosition(W, s).let { WindowPosition(it.x.dp, it.y.dp) } } },
        size = DpSize(W.dp, (ROW * shown.size).dp),
    )
    LaunchedEffect(shown.size) { state.size = DpSize(W.dp, (ROW * shown.size).dp) }
    DialogWindow(
        onCloseRequest = { shown.forEach(onClose) }, state = state, title = "DayWork", undecorated = true, resizable = false, alwaysOnTop = true, focusable = false,
    ) {
        LaunchedEffect(window) { roundCorners(window) }
        ProvideLanguage(Format.language) {
            DayWorkTheme(dark = dark) {
                Column(Modifier.fillMaxSize().background(colors.surface).border(1.dp, colors.lineStrong)) {
                    for (r in shown) ReminderRow(r, ui, now, Modifier.weight(1f), { onOpen(r) }, { onClose(r) }, { onFocus(r) })
                }
            }
        }
    }
}
