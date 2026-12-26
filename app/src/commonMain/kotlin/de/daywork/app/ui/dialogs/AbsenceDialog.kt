package de.daywork.app.ui.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.ui.theme.colors
import de.daywork.core.command.AbsenceCommands
import de.daywork.core.event.FullDay
import de.daywork.core.event.Scope
import de.daywork.core.event.TimeRange
import de.daywork.core.model.AbsenceKind
import de.daywork.core.model.EntityId
import de.daywork.core.projection.Absence
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.stringResource

data class AbsenceInput(
    val id: EntityId?, val kind: AbsenceKind, val from: LocalDate, val to: LocalDate,
    val scope: Scope, val credited: Boolean, val note: String,
)

/** Urlaub, Krank, Kind krank, Überstunden-Ausgleich (spec 5.1, 7.1). */
@Composable
fun AbsenceDialog(existing: Absence?, today: LocalDate, initialKind: AbsenceKind? = null, onSave: (AbsenceInput) -> Unit, onVoid: () -> Unit, onDismiss: () -> Unit) {
    var kind by remember { mutableStateOf(existing?.kind ?: initialKind ?: AbsenceKind.VACATION) }
    var from by remember { mutableStateOf(Format.date(existing?.fromDate ?: today)) }
    var to by remember { mutableStateOf(Format.date(existing?.toDate ?: today)) }
    val range = existing?.scope as? TimeRange
    var fullDay by remember { mutableStateOf(existing == null || existing.scope == FullDay) }
    var start by remember { mutableStateOf(range?.let { Format.time(it.from, true) } ?: "") }
    var end by remember { mutableStateOf(range?.let { Format.time(it.to, true) } ?: "") }
    var credited by remember { mutableStateOf(existing?.credited ?: true) }
    var creditedTouched by remember { mutableStateOf(existing != null) }
    var note by remember { mutableStateOf(existing?.note ?: "") }
    var fromErr by remember { mutableStateOf<String?>(null) }
    var toErr by remember { mutableStateOf<String?>(null) }
    var startErr by remember { mutableStateOf<String?>(null) }
    var endErr by remember { mutableStateOf<String?>(null) }
    var confirmVoid by remember { mutableStateOf(false) }

    fun follow() {
        if (!creditedTouched) credited = AbsenceCommands.defaultCredited(kind, if (fullDay) FullDay else TimeRange(kotlinx.datetime.LocalTime(0, 0), kotlinx.datetime.LocalTime(0, 1)))
    }

    val dateErr = stringResource(Res.string.date_invalid)
    val timeErr = stringResource(Res.string.time_invalid)
    val orderErr = stringResource(Res.string.absence_to_before_from)
    val endBeforeErr = stringResource(Res.string.msg_end_before_start)

    FormDialog(
        title = stringResource(Res.string.absence_title),
        onDismiss = onDismiss,
        onConfirm = {
            val f = parseDateInput(from, today.year)
            val t = parseDateInput(to, today.year)
            fromErr = if (f == null) dateErr else null
            toErr = if (t == null) dateErr else if (f != null && t < f) orderErr else null
            var scope: Scope? = FullDay
            if (!fullDay) {
                val s = parseTimeInput(start)
                val e = parseTimeInput(end)
                startErr = if (s == null) timeErr else null
                endErr = if (e == null) timeErr else if (s != null && e <= s) endBeforeErr else null
                scope = if (s != null && e != null && e > s) TimeRange(s, e) else null
            } else { startErr = null; endErr = null }
            if (f != null && t != null && fromErr == null && toErr == null && scope != null) {
                onSave(AbsenceInput(existing?.id, kind, f, t, scope, credited, note.trim()))
                onDismiss()
            }
        },
        extraAction = if (existing != null) ({ TextButton(onClick = { confirmVoid = true }) { Text(stringResource(Res.string.absence_void), color = colors.negative) } }) else null,
    ) {
        Text(stringResource(Res.string.absence_kind), style = MaterialTheme.typography.labelMedium, color = colors.ink2)
        RadioGroup(AbsenceKind.entries.map { it to Format.absenceKind(it) }, kind, { kind = it; follow() })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            InputField(stringResource(Res.string.absence_from), from, { from = it; fromErr = null }, fromErr, modifier = Modifier.weight(1f))
            InputField(stringResource(Res.string.absence_to), to, { to = it; toErr = null }, toErr, modifier = Modifier.weight(1f))
        }
        RadioGroup(
            listOf(true to stringResource(Res.string.absence_full_day), false to stringResource(Res.string.absence_time_range)),
            fullDay, { fullDay = it; follow() },
        )
        if (!fullDay) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            InputField(stringResource(Res.string.start), start, { start = it; startErr = null }, startErr, numeric = true, modifier = Modifier.weight(1f))
            InputField(stringResource(Res.string.end), end, { end = it; endErr = null }, endErr, numeric = true, modifier = Modifier.weight(1f))
        } else Text(stringResource(Res.string.absence_half_day_hint), color = colors.ink2, style = MaterialTheme.typography.bodySmall)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .toggleable(value = credited, role = Role.Switch, onValueChange = { credited = it; creditedTouched = true }),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(Res.string.absence_credited))
                Text(stringResource(Res.string.absence_credited_desc), color = colors.ink2, style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = credited, onCheckedChange = null)
        }
        InputField(stringResource(Res.string.absence_note), note, { note = it }, null)
    }
    if (confirmVoid) AlertDialog(
        onDismissRequest = { confirmVoid = false },
        title = { Text(stringResource(Res.string.absence_void_title)) },
        text = { Text(stringResource(Res.string.absence_void_text)) },
        confirmButton = { Button(onClick = { confirmVoid = false; onVoid(); onDismiss() }) { Text(stringResource(Res.string.void_confirm)) } },
        dismissButton = { TextButton(onClick = { confirmVoid = false }) { Text(stringResource(Res.string.cancel)) } },
    )
}
