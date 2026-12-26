package de.daywork.app.ui.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.daywork.app.generated.resources.*
import de.daywork.app.ui.theme.colors
import de.daywork.app.ui.typingField
import org.jetbrains.compose.resources.stringResource

/** Dialog with title, scrollable content and save/cancel. Enter saves, Esc cancels (spec 9). */
@Composable
fun FormDialog(
    title: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    confirmText: String = stringResource(Res.string.save),
    extraAction: (@Composable () -> Unit)? = null,
    /** false: the confirm button is disabled and Enter does nothing. */
    confirmEnabled: Boolean = true,
    /** false: Enter is left to the focused element (on "Abbrechen" it must not confirm); a field may confirm itself. */
    enterConfirms: Boolean = true,
    content: @Composable () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.onPreviewKeyEvent {
            if (enterConfirms && it.type == KeyEventType.KeyDown && (it.key == Key.Enter || it.key == Key.NumPadEnter)) { if (confirmEnabled) onConfirm(); true }
            else if (it.type == KeyEventType.KeyDown && it.key == Key.Escape) { onDismiss(); true } else false
        },
        title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() } },
        confirmButton = { Button(onClick = onConfirm, enabled = confirmEnabled) { Text(confirmText) } },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                extraAction?.invoke()
                TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
            }
        },
    )
}

/** Text field with an error line below it (announced by screen readers). */
@Composable
fun InputField(label: String, value: String, onChange: (String) -> Unit, error: String?, numeric: Boolean = false, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true, isError = error != null,
        supportingText = error?.let { { Text(it, color = colors.negative) } },
        keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
        modifier = modifier.fillMaxWidth().typingField().semantics { if (error != null) error(error) },
    )
}

/** Accessible radio group: each row is one selectable target ≥ 48 dp. */
@Composable
fun <T> RadioGroup(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, descriptions: Map<T, String> = emptyMap()) {
    Column(Modifier.selectableGroup()) {
        for ((value, text) in options) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .selectable(selected = value == selected, role = Role.RadioButton, onClick = { onSelect(value) })
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = value == selected, onClick = null)
                Column(Modifier.padding(start = 8.dp)) {
                    Text(text)
                    descriptions[value]?.let { Text(it, color = colors.ink2, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }
}
