package de.daywork.app.ui.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.ui.dialogs.InputField
import de.daywork.app.ui.dialogs.parseTimeInput
import de.daywork.app.ui.theme.colors
import de.daywork.app.ui.transfer.Select
import de.daywork.core.command.TaskCommands
import de.daywork.core.projection.PlannedTime
import kotlinx.datetime.LocalTime
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** "von", "bis" and the reminder of a task or rule. */
class PlannedTimeForm(initial: PlannedTime?) {
    private var from by mutableStateOf(initial?.let { Format.time(it.start, true) }.orEmpty())
    private var to by mutableStateOf(initial?.let { Format.time(it.end, true) }.orEmpty())

    /** "bis" is our proposal (an hour later) until the user changes it. */
    private var proposed by mutableStateOf(initial == null)
    private var reminder by mutableStateOf(if (initial == null) TaskCommands.DEFAULT_REMINDER else initial.reminderMinutes)

    /** The last chosen minutes, for switching on again. */
    private var minutes by mutableStateOf(initial?.reminderMinutes ?: TaskCommands.DEFAULT_REMINDER)

    sealed interface Value {
        data class Ok(val time: PlannedTime?) : Value
        data object BadStart : Value
        data object BadEnd : Value
        data object EndBeforeStart : Value
    }

    val value: Value get() {
        if (from.isBlank() && to.isBlank()) return Value.Ok(null)
        val s = parseTimeInput(from) ?: return Value.BadStart
        val e = parseTimeInput(to) ?: return Value.BadEnd
        return if (e <= s) Value.EndBeforeStart else Value.Ok(PlannedTime(s, e, reminder))
    }

    private fun changeFrom(text: String) {
        from = text
        if (!proposed) return
        val s = parseTimeInput(text)
        to = if (s == null) "" else Format.time(if (s.hour < 23) LocalTime(s.hour + 1, s.minute) else LocalTime(23, 59), true)
    }

    private fun changeTo(text: String) {
        to = text
        proposed = text.isBlank()
    }

    /** Back to "no time"; a new time starts with the standard reminder again. */
    private fun clear() {
        from = ""; to = ""; proposed = true
        reminder = TaskCommands.DEFAULT_REMINDER; minutes = TaskCommands.DEFAULT_REMINDER
    }

    @Composable
    fun Content() {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(Res.string.planned_time), style = MaterialTheme.typography.labelMedium, color = colors.ink2)
            val v = value
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                InputField(stringResource(Res.string.planned_from), from, ::changeFrom, if (v == Value.BadStart) stringResource(Res.string.time_invalid) else null,
                    numeric = true, modifier = Modifier.weight(1f))
                InputField(
                    stringResource(Res.string.planned_to), to, ::changeTo,
                    when (v) {
                        Value.BadEnd -> stringResource(Res.string.time_invalid)
                        Value.EndBeforeStart -> stringResource(Res.string.msg_end_before_start)
                        else -> null
                    },
                    numeric = true, modifier = Modifier.weight(1f),
                )
            }
            if (from.isNotBlank() || to.isNotBlank()) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(reminder != null, role = Role.Switch) { on -> reminder = if (on) minutes else null },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(Res.string.planned_remind), Modifier.weight(1f))
                    Switch(checked = reminder != null, onCheckedChange = null)
                }
                val r = reminder
                if (r != null) Select(
                    stringResource(Res.string.planned_before), (TaskCommands.REMINDERS + r).distinct().sorted().map { it to reminderText(it) }, r,
                    { reminder = it; minutes = it },
                )
                TextButton(onClick = ::clear) { Text(stringResource(Res.string.planned_clear)) }
            }
        }
    }
}

/** "10 Minuten", "1 Stunde" */
@Composable
fun reminderText(minutes: Int): String =
    if (minutes % 60 == 0) pluralStringResource(Res.plurals.planned_hours, minutes / 60, minutes / 60) else pluralStringResource(Res.plurals.planned_minutes, minutes, minutes)
