package de.daywork.app.ui

import de.daywork.app.settings.SyncCredentials
import org.jetbrains.compose.resources.pluralStringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.state.SyncUi
import de.daywork.app.state.UiState
import de.daywork.app.ui.theme.colors
import de.daywork.app.platform.protectionProblem
import de.daywork.core.sync.StopReason
import de.daywork.core.sync.crypto.ProtectionState
import de.daywork.core.sync.SyncProblem
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource

/** Short status text and dot color of the sync. */
@Composable
fun syncLabel(sync: SyncUi, zone: TimeZone, now: Instant, clock24h: Boolean): Pair<String, Color> {
    val s = sync.status
    return when {
        !sync.configured -> stringResource(Res.string.sync_not_configured) to colors.ink3
        sync.running -> stringResource(Res.string.sync_running) to colors.accent
        s == null -> stringResource(Res.string.sync_never) to colors.ink3
        s.offline -> stringResource(Res.string.sync_offline) to colors.negative
        s.conflicts > 0 -> pluralStringResource(Res.plurals.sync_conflicts, s.conflicts, s.conflicts) to colors.negative
        s.problems.any { it is SyncProblem.Protection } ->
            protectionProblem(when (s.problems.filterIsInstance<SyncProblem.Protection>().first().reason) {
                StopReason.PASSWORD_NEEDED -> ProtectionState.PASSWORD_NEEDED
                StopReason.MARKER_TAMPERED -> ProtectionState.TAMPERED
                StopReason.OFF_ELSEWHERE -> ProtectionState.OFF_ELSEWHERE
            })!! to colors.negative
        s.problems.any { it is SyncProblem.Failed && it.status == 401 } && sync.saved is SyncCredentials.GoogleDrive ->
            stringResource(Res.string.sync_google_again) to colors.negative
        s.problems.any { it is SyncProblem.Failed && it.status == 507 } -> stringResource(Res.string.sync_storage_full) to colors.negative
        s.problems.isNotEmpty() -> stringResource(Res.string.sync_problem) to colors.negative
        else -> s.lastSuccess?.let { stringResource(Res.string.sync_done, shortStamp(it, zone, now, clock24h)) to colors.positive }
            ?: (stringResource(Res.string.sync_never) to colors.ink3)
    }
}

fun shortStamp(at: Instant, zone: TimeZone, now: Instant, clock24h: Boolean): String {
    val t = at.toLocalDateTime(zone)
    val time = Format.time(t.time, clock24h)
    return if (t.date == now.toLocalDateTime(zone).date) time else "${Format.dateNoYear(t.date)} $time"
}

@Composable
/** Click syncs right away (Bastian 28.11.2026); without a configured sync it opens the details, where it is set up. */
fun SyncIndicator(ui: UiState, compact: Boolean = false, onSyncNow: () -> Unit, onDetails: () -> Unit) {
    val (text, dot) = syncLabel(ui.sync, ui.zone, ui.now, ui.settings.clock24h)
    val configured = ui.sync.configured
    Row(
        Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp)
            .clickable(onClickLabel = stringResource(if (configured) Res.string.menu_sync_now else Res.string.sync_details_title), onClick = if (configured) onSyncNow else onDetails)
            .semantics { role = Role.Button; if (compact) contentDescription = text }.padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(if (compact) 10.dp else 7.dp).background(dot, CircleShape))
        if (!compact) Text(text, style = MaterialTheme.typography.bodySmall, color = colors.ink2)
    }
}

@Composable
fun SyncDetailsDialog(ui: UiState, onSyncNow: () -> Unit, onDismiss: () -> Unit) {
    val s = ui.sync.status
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.sync_details_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(syncLabel(ui.sync, ui.zone, ui.now, ui.settings.clock24h).first)
                if (!ui.sync.configured) Text(stringResource(Res.string.sync_setup_hint), color = colors.ink2)
                if (ui.sync.secretProblem != null) Text(ui.sync.secretProblem, color = colors.negative)
                if (s != null) {
                    Text(
                        s.lastSuccess?.let { stringResource(Res.string.sync_last_success, shortStamp(it, ui.zone, ui.now, ui.settings.clock24h)) }
                            ?: stringResource(Res.string.sync_last_never),
                        color = colors.ink2,
                    )
                    if (s.offline) Text(stringResource(Res.string.sync_offline_long), color = colors.ink2)
                    if (s.conflicts > 0) Text(pluralStringResource(Res.plurals.sync_conflicts_long, s.conflicts, s.conflicts))
                    for (p in s.problems) Text(problemText(p))
                }
                if (ui.loadProblems > 0) Text(pluralStringResource(Res.plurals.sync_load_problems, ui.loadProblems, ui.loadProblems))
            }
        },
        confirmButton = {
            if (ui.sync.configured) Button(onClick = onSyncNow) { Text(stringResource(Res.string.menu_sync_now)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
    )
}

@Composable
fun problemText(p: SyncProblem): String = when (p) {
    is SyncProblem.OwnFileChangedRemotely -> stringResource(Res.string.sync_problem_own_changed, p.path)
    is SyncProblem.RemoteLostLines -> pluralStringResource(Res.plurals.sync_problem_lost_lines, p.missing, p.missing, p.path)
    is SyncProblem.DamagedRemoteLines -> pluralStringResource(Res.plurals.sync_problem_damaged, p.count, p.count, p.path)
    is SyncProblem.Failed -> stringResource(Res.string.sync_problem_failed, p.path.ifEmpty { "–" }, p.message)
    is SyncProblem.Protection -> when (p.reason) {
        StopReason.PASSWORD_NEEDED -> stringResource(Res.string.sync_problem_password_needed)
        StopReason.MARKER_TAMPERED -> stringResource(Res.string.sync_problem_marker_tampered)
        StopReason.OFF_ELSEWHERE -> stringResource(Res.string.sync_problem_off_elsewhere)
    }
    is SyncProblem.PlainDevice -> stringResource(Res.string.sync_problem_plain_device, p.deviceId)
    is SyncProblem.Unreadable -> stringResource(Res.string.sync_problem_unreadable, p.path)
    is SyncProblem.NotRewritten -> stringResource(Res.string.sync_problem_not_rewritten, p.path)
}
