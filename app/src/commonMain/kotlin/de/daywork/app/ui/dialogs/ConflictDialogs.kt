package de.daywork.app.ui.dialogs

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.state.UiState
import de.daywork.app.ui.theme.colors
import de.daywork.core.event.Resolution
import de.daywork.core.model.EntityId
import de.daywork.core.projection.Conflict
import de.daywork.core.projection.Section
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource

@Composable
private fun sectionLine(s: Section, ui: UiState): String {
    fun t(i: kotlin.time.Instant) = i.toLocalDateTime(ui.zone).let { "${Format.dayShort(it.date)} ${Format.time(it.time, ui.settings.clock24h)}" }
    return stringResource(Res.string.conflict_section, t(s.start), s.end?.let { t(it) } ?: stringResource(Res.string.running), Format.place(s.place), s.device.value)
}

/** Overlapping sections: the user chooses merge / keep one / keep as is (spec 6.2). */
@Composable
fun ConflictDialog(conflict: Conflict, ui: UiState, onResolve: (Resolution, EntityId?) -> Unit, onDismiss: () -> Unit) {
    val sections = ui.projection.sections.filter { it.id in conflict.sections }.sortedBy { it.start }
    var choice by remember { mutableStateOf(Resolution.MERGE) }
    var keep by remember { mutableStateOf(sections.firstOrNull()?.id) }
    FormDialog(stringResource(Res.string.conflict_title), onDismiss, onConfirm = {
        onResolve(choice, if (choice == Resolution.KEEP_FIRST) keep else null); onDismiss()
    }) {
        Text(stringResource(Res.string.conflict_text))
        RadioGroup(
            listOf(
                Resolution.MERGE to stringResource(Res.string.conflict_merge),
                Resolution.KEEP_FIRST to stringResource(Res.string.conflict_keep_first),
                Resolution.KEEP_AS_IS to stringResource(Res.string.conflict_keep_as_is),
            ),
            choice, { choice = it },
            mapOf(
                Resolution.MERGE to stringResource(Res.string.conflict_merge_desc),
                Resolution.KEEP_FIRST to stringResource(Res.string.conflict_keep_first_desc),
                Resolution.KEEP_AS_IS to stringResource(Res.string.conflict_keep_as_is_desc),
            ),
        )
        if (choice == Resolution.KEEP_FIRST) RadioGroup(sections.map { it.id to sectionLine(it, ui) }, keep, { keep = it })
        else for (s in sections) Text(sectionLine(s, ui), style = MaterialTheme.typography.bodySmall, color = colors.ink2)
    }
}

/** Two devices corrected the same section differently: correct once more with both known. */
@Composable
fun CorrectionConflictDialog(section: Section, ui: UiState, onEdit: () -> Unit, onDismiss: () -> Unit) {
    FormDialog(stringResource(Res.string.correction_conflict_title), onDismiss, onConfirm = onEdit,
        confirmText = stringResource(Res.string.correction_conflict_edit)) {
        Text(stringResource(Res.string.correction_conflict_text))
        Text(sectionLine(section, ui), style = MaterialTheme.typography.bodySmall, color = colors.ink2)
        HistoryList(section, ui)
    }
}
