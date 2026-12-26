package de.daywork.app.ui.review

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.ui.theme.colors
import de.daywork.core.event.TimeRange
import de.daywork.core.projection.Absence
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.stringResource

/** Absences overlapping [from]..[to], newest first; a tap edits. */
@Composable
fun AbsenceList(absences: List<Absence>, from: LocalDate, to: LocalDate, clock24h: Boolean, onEdit: (Absence) -> Unit) {
    val shown = absences.filter { it.toDate >= from && it.fromDate <= to }.sortedByDescending { it.fromDate }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(stringResource(Res.string.absences_title), style = MaterialTheme.typography.titleSmall)
        if (shown.isEmpty()) Text(stringResource(Res.string.absences_empty), color = colors.ink2, style = MaterialTheme.typography.bodySmall)
        for (a in shown) {
            val dates = if (a.fromDate == a.toDate) Format.date(a.fromDate) else "${Format.date(a.fromDate)} – ${Format.date(a.toDate)}"
            val scope = (a.scope as? TimeRange)?.let { " · ${Format.time(it.from, clock24h)}–${Format.time(it.to, clock24h)}" } ?: ""
            val credit = stringResource(if (a.credited) Res.string.credited_short else Res.string.not_credited_short)
            Text(
                "$dates · ${Format.absenceKind(a.kind)}$scope · $credit" + if (a.note.isNotBlank()) " · ${a.note}" else "",
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onEdit(a) }.padding(vertical = 14.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
