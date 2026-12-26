package de.daywork.app.ui.plan

import org.jetbrains.compose.resources.pluralStringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.ui.dialogs.FormDialog
import de.daywork.app.ui.dialogs.InputField
import de.daywork.app.ui.dialogs.RadioGroup
import de.daywork.app.ui.dialogs.parseDateInput
import de.daywork.app.ui.theme.colors
import de.daywork.core.model.Pin
import de.daywork.core.model.RepeatUnit
import de.daywork.app.ui.tasks.PlannedTimeForm
import de.daywork.app.state.TimeEdit
import de.daywork.core.projection.PlannedTime
import de.daywork.core.projection.Recurrence
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

data class RepeatInput(val every: Int, val unit: RepeatUnit, val start: LocalDate, val end: LocalDate?, val pin: Pin, /** null: not changed. */ val time: TimeEdit?)

fun unitLabel(u: RepeatUnit): StringResource = when (u) {
    RepeatUnit.DAY -> Res.string.repeat_day; RepeatUnit.WEEK -> Res.string.repeat_week
    RepeatUnit.MONTH -> Res.string.repeat_month; RepeatUnit.YEAR -> Res.string.repeat_year
}

/** "alle 2 Tage ab 24.11.2026" */
@Composable
fun ruleText(r: Recurrence): String = pluralStringResource(
    when (r.unit) {
        RepeatUnit.DAY -> Res.plurals.repeat_rule_day; RepeatUnit.WEEK -> Res.plurals.repeat_rule_week
        RepeatUnit.MONTH -> Res.plurals.repeat_rule_month; RepeatUnit.YEAR -> Res.plurals.repeat_rule_year
    },
    r.every, r.every, Format.date(r.start),
)

/** Repetition of a task (Quest §3.7): every n × unit, start, end never/date, pin. */
@Composable
fun RepeatEditor(initial: Recurrence?, startDate: LocalDate, initialTime: PlannedTime?, onSave: (RepeatInput) -> Unit, onRemove: (() -> Unit)?, onDismiss: () -> Unit) {
    var every by remember { mutableStateOf((initial?.every ?: 1).toString()) }
    var unit by remember { mutableStateOf(initial?.unit ?: RepeatUnit.WEEK) }
    var start by remember { mutableStateOf(Format.date(initial?.start ?: startDate)) }
    var endsNever by remember { mutableStateOf(initial?.end == null) }
    var end by remember { mutableStateOf(initial?.end?.let { Format.date(it) } ?: "") }
    var pin by remember { mutableStateOf(initial?.pin ?: Pin.NONE) }
    // As shown at opening: a change from elsewhere meanwhile is neither overwritten nor hidden.
    val shownTime = remember { initialTime }
    val shownEvent = remember { initial?.timeEvent }
    val time = remember { PlannedTimeForm(initialTime) }
    var tried by remember { mutableStateOf(false) }
    val n = every.trim().toIntOrNull()?.takeIf { it in 1..999 }
    val s = parseDateInput(start, startDate.year)
    val e = if (endsNever) null else parseDateInput(end, startDate.year)
    val endBad = !endsNever && (e == null || (s != null && e < s))
    FormDialog(
        title = stringResource(Res.string.repeat_title),
        onDismiss = onDismiss,
        onConfirm = {
            tried = true
            val t = time.value
            if (n != null && s != null && !endBad && t is PlannedTimeForm.Value.Ok) { onSave(RepeatInput(n, unit, s, e, pin, if (t.time == shownTime) null else TimeEdit(t.time, shownEvent))); onDismiss() }
        },
        extraAction = onRemove?.let { { TextButton(onClick = { it(); onDismiss() }) { Text(stringResource(Res.string.repeat_remove), color = colors.negative) } } },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.repeat_every))
            InputField(stringResource(Res.string.repeat_every), every, { every = it }, if (tried && n == null) stringResource(Res.string.repeat_every_invalid) else null, numeric = true, modifier = Modifier.width(96.dp))
        }
        RadioGroup(RepeatUnit.entries.map { it to stringResource(unitLabel(it)) }, unit, { unit = it })
        InputField(stringResource(Res.string.repeat_start), start, { start = it }, if (tried && s == null) stringResource(Res.string.date_invalid) else null)
        time.Content()
        Text(stringResource(Res.string.repeat_end), style = MaterialTheme.typography.labelMedium, color = colors.ink2)
        RadioGroup(listOf(true to stringResource(Res.string.repeat_end_never), false to stringResource(Res.string.repeat_end_date)), endsNever, { endsNever = it })
        if (!endsNever) InputField(stringResource(Res.string.repeat_end), end, { end = it }, if (tried && endBad) stringResource(Res.string.date_invalid) else null)
        Text(stringResource(Res.string.repeat_pin), style = MaterialTheme.typography.labelMedium, color = colors.ink2)
        RadioGroup(listOf(Pin.NONE to stringResource(Res.string.pin_none), Pin.TOP to stringResource(Res.string.pin_top), Pin.BOTTOM to stringResource(Res.string.pin_bottom)), pin, { pin = it })
    }
}
