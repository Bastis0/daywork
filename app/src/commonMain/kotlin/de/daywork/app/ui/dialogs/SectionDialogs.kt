package de.daywork.app.ui.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.state.UiState
import de.daywork.app.ui.theme.colors
import de.daywork.core.event.WorkCorrected
import de.daywork.core.event.WorkStarted
import de.daywork.core.event.WorkStopped
import de.daywork.core.event.WorkVoided
import de.daywork.core.model.Place
import de.daywork.core.projection.Section
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource

/** Shared state of the date/start/end/place form. */
private class TimesForm(date: LocalDate, start: LocalTime?, end: LocalTime?, place: Place?) {
    var date by mutableStateOf(Format.date(date))
    var start by mutableStateOf(start?.let { Format.time(it, true) } ?: "")
    var end by mutableStateOf(end?.let { Format.time(it, true) } ?: "")
    var place by mutableStateOf(place)
    val initialDate = this.date
    val initialStart = this.start
    val initialEnd = this.end
    val dateChanged get() = date.trim() != initialDate
    val startChanged get() = dateChanged || start.trim() != initialStart
    val endChanged get() = dateChanged || end.trim() != initialEnd
    var dateError by mutableStateOf<String?>(null)
    var startError by mutableStateOf<String?>(null)
    var endError by mutableStateOf<String?>(null)
}

@Composable
private fun TimesFields(f: TimesForm, endOptional: Boolean) {
    InputField(stringResource(Res.string.date), f.date, { f.date = it; f.dateError = null }, f.dateError)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        InputField(stringResource(Res.string.start), f.start, { f.start = it; f.startError = null }, f.startError, numeric = true, modifier = Modifier.weight(1f))
        InputField(
            if (endOptional) "${stringResource(Res.string.end)} (${stringResource(Res.string.running_no_end)})" else stringResource(Res.string.end),
            f.end, { f.end = it; f.endError = null }, f.endError, numeric = true, modifier = Modifier.weight(1f),
        )
    }
    Text(stringResource(Res.string.place), style = MaterialTheme.typography.labelMedium, color = colors.ink2)
    RadioGroup(
        listOf(Place.OFFICE to Format.place(Place.OFFICE), Place.HOME to Format.place(Place.HOME), null to stringResource(Res.string.place_none)),
        f.place, { f.place = it },
    )
}

/** Validates the form; returns (start, end) or sets the field errors. */
@Composable
private fun validator(f: TimesForm, ui: UiState, endOptional: Boolean): () -> Pair<Instant, Instant?>? {
    val timeErr = stringResource(Res.string.time_invalid)
    val dateErr = stringResource(Res.string.date_invalid)
    val futureErr = stringResource(Res.string.msg_end_in_future)
    return {
        val date = parseDateInput(f.date, ui.today.date.year)
        val st = parseTimeInput(f.start)
        val en = if (endOptional && f.end.isBlank()) null else parseTimeInput(f.end)
        f.dateError = if (date == null) dateErr else null
        f.startError = if (st == null) timeErr else null
        f.endError = if (en == null && !(endOptional && f.end.isBlank())) timeErr else null
        if (date == null || st == null || f.endError != null) null
        else {
            val start = combine(date, st, ui.zone)
            val end = en?.let { endInstant(date, st, it, ui.zone) }
            when {
                start > ui.now -> { f.startError = futureErr; null }
                end != null && end > ui.now -> { f.endError = futureErr; null }
                else -> start to end
            }
        }
    }
}

@Composable
fun SectionDialog(
    section: Section, ui: UiState,
    onSave: (start: Instant?, end: Instant?, place: Place?, clearPlace: Boolean) -> Unit,
    onVoid: (reason: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val local = section.start.toLocalDateTime(ui.zone)
    val form = remember(section.id) { TimesForm(local.date, local.time, section.end?.toLocalDateTime(ui.zone)?.time, section.place) }
    val running = section.end == null
    val validate = validator(form, ui, endOptional = running)
    var confirmVoid by remember { mutableStateOf(false) }
    FormDialog(
        title = stringResource(Res.string.section_title) + if (section.edited) " · ${stringResource(Res.string.edited)}" else "",
        onDismiss = onDismiss,
        onConfirm = {
            validate()?.let { (start, end) ->
                // Only fields the user touched are recomputed: the form shows one date, so an untouched end of a
                // section longer than a day must keep its original instant (review finding 2).
                val newStart = start.takeIf { form.startChanged && it != section.start }
                val newEnd = end.takeIf { form.endChanged && it != section.end }
                val newPlace = form.place.takeIf { it != section.place && it != null }
                val clear = form.place == null && section.place != null
                if (newStart != null || newEnd != null || newPlace != null || clear) onSave(newStart, newEnd, newPlace, clear)
                onDismiss()
            }
        },
        extraAction = { TextButton(onClick = { confirmVoid = true }) { Text(stringResource(Res.string.void_section), color = colors.negative) } },
    ) {
        TimesFields(form, endOptional = running)
        HistoryList(section, ui)
    }
    if (confirmVoid) VoidConfirm(onConfirm = { onVoid(it); confirmVoid = false; onDismiss() }, onDismiss = { confirmVoid = false })
}

@Composable
private fun VoidConfirm(onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var reason by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.void_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.void_text))
                InputField(stringResource(Res.string.void_reason), reason, { reason = it }, null)
            }
        },
        confirmButton = { Button(onClick = { onConfirm(reason.trim()) }) { Text(stringResource(Res.string.void_confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
fun HistoryList(section: Section, ui: UiState) {
    if (section.history.isEmpty()) return
    Text(stringResource(Res.string.history), style = MaterialTheme.typography.labelMedium, color = colors.ink2)
    for (e in section.history) {
        fun t(i: Instant) = i.toLocalDateTime(ui.zone).let { "${Format.dayShort(it.date)} ${Format.time(it.time, ui.settings.clock24h)}" }
        val what = when (val p = e.payload) {
            is WorkStarted -> stringResource(Res.string.history_started, t(p.start))
            is WorkStopped -> stringResource(Res.string.history_stopped, t(p.end))
            is WorkCorrected -> stringResource(Res.string.history_corrected) +
                listOfNotNull(p.start?.let { " ${stringResource(Res.string.start)} ${t(it)}" }, p.end?.let { " ${stringResource(Res.string.end)} ${t(it)}" }, p.place?.let { " ${Format.place(it)}" }).joinToString(",")
            is WorkVoided -> stringResource(Res.string.history_voided) + if (p.reason.isNotBlank()) ": ${p.reason}" else ""
            else -> e.payload::class.simpleName ?: ""
        }
        Text(stringResource(Res.string.history_line, what, t(e.at), e.device.value), style = MaterialTheme.typography.bodySmall, color = colors.ink2)
    }
}

@Composable
fun AddWorkDialog(ui: UiState, date: LocalDate?, onSave: (Instant, Instant, Place?) -> Unit, onDismiss: () -> Unit) {
    val form = remember { TimesForm(date ?: ui.today.date, null, null, ui.settings.lastPlace) }
    val validate = validator(form, ui, endOptional = false)
    FormDialog(stringResource(Res.string.add_work_title), onDismiss, onConfirm = {
        validate()?.let { (s, e) -> onSave(s, e!!, form.place); onDismiss() }
    }) { TimesFields(form, endOptional = false) }
}

/** "Seit gestern 16:30 läuft die Arbeitszeit. Wann hast du aufgehört?" (spec 5.4). */
@Composable
fun ForgottenStopDialog(start: Instant, ui: UiState, onSet: (Instant) -> Unit, onKeep: () -> Unit) {
    val s = start.toLocalDateTime(ui.zone)
    val proposed = (start + 8.hours).toLocalDateTime(ui.zone).let { if (it.date != s.date) LocalTime(23, 59) else it.time }
    var date by remember { mutableStateOf(Format.date(s.date)) }
    var time by remember { mutableStateOf(Format.time(proposed, true)) }
    var dateError by remember { mutableStateOf<String?>(null) }
    var timeError by remember { mutableStateOf<String?>(null) }
    val since = "${Format.dayShort(s.date)} ${Format.time(s.time, ui.settings.clock24h)}"
    val timeErr = stringResource(Res.string.time_invalid)
    val dateErr = stringResource(Res.string.date_invalid)
    val futureErr = stringResource(Res.string.msg_end_in_future)
    val beforeErr = stringResource(Res.string.msg_end_before_start)
    FormDialog(
        title = stringResource(Res.string.forgotten_title, since),
        onDismiss = onKeep,
        confirmText = stringResource(Res.string.forgotten_set),
        onConfirm = {
            val d = parseDateInput(date, s.date.year)
            val t = parseTimeInput(time)
            dateError = if (d == null) dateErr else null
            timeError = if (t == null) timeErr else null
            if (d != null && t != null) {
                val end = combine(d, t, ui.zone)
                when {
                    end > ui.now -> timeError = futureErr
                    end <= start -> timeError = beforeErr
                    else -> onSet(end)
                }
            }
        },
        extraAction = { TextButton(onClick = onKeep) { Text(stringResource(Res.string.forgotten_keep)) } },
    ) {
        Text(stringResource(Res.string.forgotten_text, since))
        InputField(stringResource(Res.string.date), date, { date = it; dateError = null }, dateError)
        InputField(stringResource(Res.string.end), time, { time = it; timeError = null }, timeError, numeric = true)
    }
}
