package de.daywork.app.ui.transfer

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.platform.FilePort
import de.daywork.app.settings.HourFormat
import de.daywork.app.state.AppState
import de.daywork.app.state.UiState
import de.daywork.app.ui.Icons
import de.daywork.app.ui.dialogs.FormDialog
import de.daywork.app.ui.dialogs.InputField
import de.daywork.app.ui.settings.SwitchRow
import de.daywork.core.event.TimeRange
import de.daywork.core.export.MonthReport
import de.daywork.core.export.MonthReportPdf
import de.daywork.core.export.ReportRemark
import de.daywork.core.export.ReportTexts
import de.daywork.core.export.TrueTypeFont
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.number
import kotlinx.datetime.plus
import org.jetbrains.compose.resources.stringResource
import kotlinx.datetime.LocalTime

/** PDF monthly report (spec 8): month, name, private entries in gaps on request. */
@Composable
fun PdfExportDialog(ui: UiState, state: AppState, files: FilePort?, initialMonth: LocalDate, onDismiss: () -> Unit) {
    var month by remember { mutableStateOf(LocalDate(initialMonth.year, initialMonth.month, 1)) }
    var name by remember { mutableStateOf(ui.settings.reportName) }
    var notes by remember { mutableStateOf(ui.settings.exportNotes) }
    var gapNotes by remember { mutableStateOf(false) }
    val monthTitle = Format.monthTitle(month.year, month.month.number)
    val report = remember(ui.projection, ui.now, month, gapNotes, notes, ui.zone) { MonthReport.of(ui.projection, month, ui.zone, ui.now, gapNotes, notes) }
    val texts = reportTexts(ui, report, monthTitle)
    FormDialog(stringResource(Res.string.export_pdf_title), onDismiss, confirmText = stringResource(Res.string.export_save), onConfirm = {
        if (files != null) {
            if (name.trim() != ui.settings.reportName || notes != ui.settings.exportNotes) state.updateSettings { it.copy(reportName = name.trim(), exportNotes = notes) }
            val n = name.trim()
            state.export(files, "DayWork-${month.year}-${month.month.number.toString().padStart(2, '0')}.pdf", "application/pdf") {
                MonthReportPdf.render(report, n, texts, TrueTypeFont(Res.readBytes("font/inter_regular.ttf")), TrueTypeFont(Res.readBytes("font/inter_semibold.ttf")))
            }
            onDismiss()
        }
    }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { month = month.plus(-1, DateTimeUnit.MONTH) }) { Icon(Icons.Back, stringResource(Res.string.period_prev)) }
            Text(monthTitle, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = { month = month.plus(1, DateTimeUnit.MONTH) }) { Icon(Icons.Forward, stringResource(Res.string.period_next)) }
        }
        InputField(stringResource(Res.string.export_pdf_name), name, { name = it }, null)
        SwitchRow(stringResource(Res.string.export_notes), stringResource(Res.string.export_notes_note), notes) { notes = it }
        SwitchRow(stringResource(Res.string.export_pdf_gaps), stringResource(Res.string.export_pdf_gaps_note), gapNotes) { gapNotes = it }
    }
}

@Composable
private fun reportTexts(ui: UiState, r: MonthReport, monthTitle: String): ReportTexts {
    val c24 = ui.settings.clock24h
    fun hm(min: Int) = Format.duration(min, HourFormat.CLOCK)
    val credited = stringResource(Res.string.credited_short)
    val notCredited = stringResource(Res.string.not_credited_short)
    val holiday = stringResource(Res.string.holiday, "%s")
    val page = stringResource(Res.string.pdf_page, "%a", "%b")
    val week = stringResource(Res.string.pdf_week_sum, "%s")
    return ReportTexts(
        language = Format.language.documentTag,
        title = stringResource(Res.string.pdf_title, monthTitle),
        summary = stringResource(Res.string.pdf_summary, hm(r.soll), hm(r.ist), Format.diff(r.diff, HourFormat.CLOCK)),
        columns = listOf(
            stringResource(Res.string.col_date), stringResource(Res.string.col_place), stringResource(Res.string.col_start),
            stringResource(Res.string.col_end), stringResource(Res.string.col_pause), stringResource(Res.string.col_work),
            stringResource(Res.string.col_soll), stringResource(Res.string.col_diff), stringResource(Res.string.col_remark),
        ),
        running = stringResource(Res.string.running),
        midnight = if (c24) "24:00" else Format.time(LocalTime(0, 0), false),
        monthSum = stringResource(Res.string.pdf_month_sum),
        weekSum = { week.replace("%s", Format.week(it)) },
        date = { "${Format.weekdayShort(it)} ${Format.date(it)}" },
        time = { Format.time(it, c24) },
        duration = { hm(it) },
        diff = { Format.diff(it, HourFormat.CLOCK) },
        place = { Format.place(it) },
        remark = { x ->
            when (x) {
                is ReportRemark.Holiday -> holiday.replace("%s", Format.holiday(x.name))
                is ReportRemark.Absence -> Format.absenceKind(x.kind) +
                    ((x.scope as? TimeRange)?.let { " ${Format.time(it.from, c24)}–${Format.time(it.to, c24)}" } ?: "") +
                    " · " + (if (x.credited) credited else notCredited) + if (x.note.isBlank()) "" else " · ${x.note}"
                is ReportRemark.GapNote -> "${Format.time(x.from, c24)}–${Format.time(x.to, c24)} ${x.text}"
            }
        },
        page = { a, b -> page.replace("%a", "$a").replace("%b", "$b") },
        created = stringResource(Res.string.pdf_created, Format.date(ui.today.date)),
    )
}
