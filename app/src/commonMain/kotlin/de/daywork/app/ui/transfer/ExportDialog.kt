package de.daywork.app.ui.transfer

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import de.daywork.app.format.Format
import de.daywork.app.format.Language
import de.daywork.app.generated.resources.*
import de.daywork.app.platform.FilePort
import de.daywork.app.state.AppState
import de.daywork.app.state.UiState
import de.daywork.app.ui.dialogs.FormDialog
import de.daywork.app.ui.dialogs.InputField
import de.daywork.app.ui.dialogs.parseDateInput
import de.daywork.app.ui.settings.MIN_PASSWORD
import de.daywork.app.ui.settings.PasswordInput
import de.daywork.app.ui.settings.SwitchRow
import de.daywork.app.ui.theme.colors
import de.daywork.core.export.CsvExport
import de.daywork.core.export.CsvLabels
import de.daywork.core.export.protectedZip
import de.daywork.core.model.AbsenceKind
import de.daywork.core.model.Place
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.stringResource

/** Work time and absences of a period as CSV. */
@Composable
fun CsvExportDialog(ui: UiState, state: AppState, files: FilePort?, initialFrom: LocalDate, initialTo: LocalDate, onDismiss: () -> Unit) {
    var from by remember { mutableStateOf(Format.date(initialFrom)) }
    var to by remember { mutableStateOf(Format.date(initialTo)) }
    var notes by remember { mutableStateOf(ui.settings.exportNotes) }
    var tried by remember { mutableStateOf(false) }
    // Only in memory while the dialog is open: asked every time, independent of the sync password.
    var protect by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    val passwordAscii = password.all { it in ' '..'~' }
    val passwordValid = !protect || (passwordAscii && password.length >= MIN_PASSWORD && password == repeat)
    val f = parseDateInput(from, initialFrom.year)
    val t = parseDateInput(to, initialTo.year)
    val dateMsg = stringResource(Res.string.date_invalid)
    val orderMsg = stringResource(Res.string.absence_to_before_from)
    val labels = csvLabels()
    val separator = if (Format.language == Language.EN) ',' else ';'
    val confirm = {
        tried = true
        if (files != null && f != null && t != null && t >= f && passwordValid) {
            if (notes != ui.settings.exportNotes) state.updateSettings { it.copy(exportNotes = notes) }
            val p = ui.projection
            val now = ui.now
            val name = "DayWork-${f}_$t.csv"
            val csv = { CsvExport.write(p, f, t, ui.zone, now, labels, separator, notes) }
            if (protect) {
                // The export outlives the dialog, so it gets its own copy and wipes it.
                val key = password.toCharArray()
                state.export(files, "$name.zip", "application/zip") {
                    try {
                        protectedZip(name, csv(), key)
                    } finally {
                        key.fill('\u0000')
                    }
                }
            } else {
                state.export(files, name, "text/csv") { csv() }
            }
            onDismiss()
        }
    }
    FormDialog(
        stringResource(Res.string.export_csv_title), onDismiss, confirm, confirmText = stringResource(Res.string.export_save),
        // With password fields Enter must not confirm from "Abbrechen" or the eye; the last field confirms itself.
        confirmEnabled = passwordValid, enterConfirms = !protect,
    ) {
        InputField(stringResource(Res.string.absence_from), from, { from = it }, if (tried && f == null) dateMsg else null)
        InputField(stringResource(Res.string.absence_to), to, { to = it }, if (tried && t == null) dateMsg else if (tried && f != null && t != null && t < f) orderMsg else null)
        SwitchRow(stringResource(Res.string.export_notes), stringResource(Res.string.export_notes_note), notes) { notes = it }
        SwitchRow(stringResource(Res.string.export_protect), null, protect) {
            protect = it
            password = ""
            repeat = ""
        }
        if (protect) {
            PasswordInput(stringResource(Res.string.export_password), password, { password = it }, error = if (passwordAscii) null else stringResource(Res.string.export_password_ascii))
            PasswordInput(
                stringResource(Res.string.protect_password_repeat), repeat, { repeat = it },
                error = if (repeat.length >= password.length && repeat.isNotEmpty() && repeat != password) stringResource(Res.string.protect_password_mismatch) else null,
                onDone = confirm,
            )
            Text(stringResource(Res.string.protect_password_rule), color = colors.ink2, style = MaterialTheme.typography.bodySmall)
            Text(stringResource(Res.string.export_protect_hint), color = colors.ink2, style = MaterialTheme.typography.bodySmall)
        }
        Text(stringResource(Res.string.export_csv_hint), color = colors.ink2, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun csvLabels() = CsvLabels(
    header = listOf(
        stringResource(Res.string.csv_kind), stringResource(Res.string.csv_start_date), stringResource(Res.string.csv_start_time),
        stringResource(Res.string.csv_end_date), stringResource(Res.string.csv_end_time), stringResource(Res.string.csv_duration),
        stringResource(Res.string.csv_place), stringResource(Res.string.csv_credited), stringResource(Res.string.csv_edited),
        stringResource(Res.string.csv_note), stringResource(Res.string.csv_hint),
    ),
    work = stringResource(Res.string.import_target_work),
    kinds = AbsenceKind.entries.associateWith { Format.absenceKind(it) },
    places = Place.entries.associateWith { Format.place(it) },
    yes = stringResource(Res.string.csv_yes), no = stringResource(Res.string.csv_no),
    overlap = stringResource(Res.string.csv_overlap), running = stringResource(Res.string.running),
)
