package de.daywork.app.ui.command

import de.daywork.app.format.Texts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import de.daywork.app.generated.resources.*
import de.daywork.app.ui.Terms
import de.daywork.app.ui.res
import de.daywork.app.ui.theme.colors
import org.jetbrains.compose.resources.stringResource

/** "?" – the shortcuts (desktop) and the gestures (phone). */
@Composable
fun ShortcutHelp(onDismiss: () -> Unit) {
    val rows = listOf(
        "N" to Res.string.sc_new_task, "F" to Res.string.sc_focus, "H P C Q R" to Terms.scGo.res,
        "${Texts.ctrl}+K" to Res.string.sc_palette, "V" to Res.string.sc_other, "${Texts.ctrl}+Z" to Res.string.sc_undo,
        "${Texts.ctrl}+," to Res.string.sc_settings, "?" to Res.string.sc_help,
        "${Texts.space} X T D W ${Texts.ctrl}+⌫" to Res.string.sc_task, "Esc" to Res.string.sc_escape,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.shortcuts_title)) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((k, d) in rows) Row(Modifier.fillMaxWidth()) {
                    Text(k, Modifier.width(150.dp), fontFamily = FontFamily.Monospace, color = colors.ink2)
                    Text(stringResource(d), Modifier.weight(1f))
                }
                Text(stringResource(Res.string.gestures_title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(Res.string.gesture_right))
                Text(stringResource(Res.string.gesture_left))
                Text(stringResource(Res.string.gesture_double))
                Text(stringResource(Res.string.gesture_long))
            }
        },
    )
}
