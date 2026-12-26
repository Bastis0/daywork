package de.daywork.app.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.ui.theme.colors
import de.daywork.core.model.AbsenceKind
import org.jetbrains.compose.resources.stringResource

/** Everything that can be entered afterwards, in two groups: work time, and each kind of absence (design refresh 1.3.0). */
@Composable
fun NachtragenMenu(expanded: Boolean, onDismiss: () -> Unit, today: kotlinx.datetime.LocalDate, open: (DialogRequest) -> Unit) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        GroupLabel(stringResource(Res.string.nachtragen_group_work))
        DropdownMenuItem(text = { Text(stringResource(Res.string.nachtragen_work_time)) }, onClick = { onDismiss(); open(DialogRequest.AddWork()) })
        GroupLabel(stringResource(Res.string.nachtragen_group_focus))
        DropdownMenuItem(text = { Text(stringResource(Res.string.nachtragen_focus_time)) }, onClick = { onDismiss(); open(DialogRequest.LogTime(today)) })
        GroupLabel(stringResource(Res.string.nachtragen_group_absence))
        for (kind in AbsenceKind.entries) {
            DropdownMenuItem(text = { Text(Format.absenceKind(kind)) }, onClick = { onDismiss(); open(DialogRequest.Absence(initialKind = kind)) })
        }
    }
}

@Composable
private fun GroupLabel(text: String) = Text(
    text, color = colors.ink2, style = MaterialTheme.typography.labelSmall,
    modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 2.dp).semantics { heading() },
)
