package de.daywork.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.daywork.app.generated.resources.*
import de.daywork.app.settings.SecretStoreKind
import de.daywork.app.settings.SyncCredentials
import de.daywork.app.settings.SyncInterval
import de.daywork.app.settings.SyncTarget
import de.daywork.app.state.AppState
import de.daywork.app.state.MoveResult
import de.daywork.app.state.TargetChange
import de.daywork.app.state.UiState
import de.daywork.app.ui.dialogs.InputField
import de.daywork.app.ui.dialogs.RadioGroup
import de.daywork.app.ui.settings.sync.TargetEntry
import de.daywork.app.ui.settings.sync.TargetFields
import de.daywork.app.ui.settings.sync.targetEntries
import de.daywork.app.ui.syncLabel
import de.daywork.app.ui.theme.colors
import de.daywork.app.ui.transfer.Select
import de.daywork.core.sync.ConnectionResult
import de.daywork.core.sync.SyncProblem
import de.daywork.app.ui.settings.sync.LocalGoogleSignIn
import androidx.compose.runtime.CompositionLocalProvider
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** A move waiting for the user's word; [oldNotSynced]: the old target could not be synced first. */
private data class Move(val draft: (SyncCredentials?) -> SyncCredentials?, val oldNotSynced: Boolean = false)

/** Sync target (drop-down, its fields), folder, interval, sync on action. */
@Composable
fun SyncSection(ui: UiState, state: AppState, entries: List<TargetEntry> = targetEntries) {
    val sync = ui.sync
    var target by remember(sync.saved?.target) { mutableStateOf(entries.firstOrNull { it.target == sync.saved?.target } ?: entries.first()) }
    var result by remember { mutableStateOf<ConnectionResult?>(null) }
    // Typed values survive a look at another target; saved ones replace them.
    val cache = remember(sync.saved) { mutableMapOf<SyncTarget, TargetFields>() }
    val fields = cache.getOrPut(target.target) { target.create(sync) { result = null } }
    var folder by remember(ui.settings.syncFolder) { mutableStateOf(ui.settings.syncFolder) }
    var confirmFolder by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var move by remember { mutableStateOf<Move?>(null) }
    var moving by remember { mutableStateOf(false) }
    val newFolder = folder.trim().trim('/').ifEmpty { "DayWork" }
    fun save() {
        state.saveSyncTarget(fields.draft())
        fields.saved()
    }
    fun runMove(m: Move, force: Boolean) {
        moving = true
        scope.launch {
            val r = state.moveSyncTarget(m.draft, newFolder, force)
            moving = false
            move = if (r == MoveResult.OLD_NOT_SYNCED) m.copy(oldNotSynced = true) else null
            if (r == MoveResult.MOVED) fields.saved()
        }
    }

    SettingsGroup(stringResource(Res.string.settings_sync)) {
        Select(stringResource(Res.string.sync_target), entries.map { it to stringResource(it.label) }, target, { target = it; result = null })
        if (sync.saved is SyncCredentials.GoogleDrive && sync.status?.problems.orEmpty().any { it is SyncProblem.Failed && it.status == 401 }) {
            Text(stringResource(Res.string.sync_google_again_text), color = colors.negative)
        }
        CompositionLocalProvider(LocalGoogleSignIn provides state.googleSignIn) { fields.Content() }
        InputField(stringResource(Res.string.sync_folder), folder, { folder = it }, null)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = !testing, onClick = {
                testing = true; result = null
                val draft = fields.draft()
                scope.launch { result = state.testConnection(draft); testing = false }
            }) { Text(stringResource(if (testing) Res.string.sync_testing else Res.string.sync_test)) }
            Button(enabled = !moving, onClick = {
                val draft = fields.draft()
                scope.launch {
                    val change = state.checkSyncTarget(draft)
                    when {
                        change == TargetChange.MOVE -> move = Move(draft)
                        change == TargetChange.INCOMPLETE -> save()   // only says so; the folder stays too
                        newFolder != ui.settings.syncFolder -> confirmFolder = true
                        else -> save()
                    }
                }
            }) { Text(stringResource(Res.string.save)) }
        }
        move?.let { m ->
            AlertDialog(
                onDismissRequest = { if (!moving) move = null },
                title = { Text(stringResource(if (m.oldNotSynced) Res.string.sync_move_old_failed_title else Res.string.sync_move_title)) },
                text = { Text(stringResource(if (m.oldNotSynced) Res.string.sync_move_old_failed_text else Res.string.sync_move_text, stringResource(target.label))) },
                confirmButton = {
                    Button(enabled = !moving, onClick = { runMove(m, force = m.oldNotSynced) }) {
                        Text(stringResource(if (moving) Res.string.sync_moving else if (m.oldNotSynced) Res.string.sync_move_force else Res.string.sync_move_confirm))
                    }
                },
                dismissButton = { TextButton(enabled = !moving, onClick = { move = null }) { Text(stringResource(Res.string.cancel)) } },
            )
        }
        if (confirmFolder) AlertDialog(
            onDismissRequest = { confirmFolder = false },
            title = { Text(stringResource(Res.string.sync_folder_switch_title)) },
            text = { Text(stringResource(Res.string.sync_folder_switch_text, folder.trim().trim('/'))) },
            confirmButton = {
                Button(onClick = {
                    confirmFolder = false
                    state.updateSettings { it.copy(syncFolder = folder) }
                    save()
                }) { Text(stringResource(Res.string.sync_folder_switch_confirm)) }
            },
            dismissButton = { TextButton(onClick = { confirmFolder = false }) { Text(stringResource(Res.string.cancel)) } },
        )
        result?.let {
            Text(
                stringResource(when (it) {
                    ConnectionResult.OK -> Res.string.sync_result_ok
                    ConnectionResult.AUTH_FAILED -> fields.authMessage
                    ConnectionResult.NOT_FOUND -> fields.notFoundMessage
                    ConnectionResult.OFFLINE -> Res.string.sync_result_offline
                    ConnectionResult.ERROR -> Res.string.sync_result_error
                }),
                color = if (it == ConnectionResult.OK) colors.positive else colors.negative,
            )
        }
        Text(
            stringResource(when (sync.secretKind) {
                SecretStoreKind.ANDROID_KEYSTORE -> Res.string.sync_store_keystore
                SecretStoreKind.LINUX_SECRET_SERVICE -> Res.string.sync_store_secret_service
                SecretStoreKind.WINDOWS_DPAPI -> Res.string.sync_store_dpapi
                SecretStoreKind.FALLBACK_FILE -> Res.string.sync_store_fallback
            }),
            color = if (sync.secretKind == SecretStoreKind.FALLBACK_FILE) colors.negative else colors.ink2,
            style = MaterialTheme.typography.bodySmall,
        )
        sync.secretProblem?.let { Text(it, color = colors.negative, style = MaterialTheme.typography.bodySmall) }
        if (sync.configured) TextButton(onClick = { confirmRemove = true }) { Text(stringResource(Res.string.sync_remove), color = colors.negative) }

        Label(stringResource(Res.string.sync_interval))
        IntervalPicker(ui.settings.syncInterval) { i -> state.updateSettings { it.copy(syncInterval = i) } }
        SwitchRow(stringResource(Res.string.sync_on_action), stringResource(Res.string.sync_on_action_note), ui.settings.syncOnAction) { v ->
            state.updateSettings { it.copy(syncOnAction = v) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(enabled = sync.configured, onClick = state::syncNow) { Text(stringResource(Res.string.menu_sync_now)) }
            Text(syncLabel(sync, ui.zone, ui.now, ui.settings.clock24h).first, color = colors.ink2, style = MaterialTheme.typography.bodySmall)
        }
        ProtectionSection(ui, state)
    }
    if (confirmRemove) AlertDialog(
        onDismissRequest = { confirmRemove = false },
        title = { Text(stringResource(Res.string.sync_remove_title)) },
        text = { Text(stringResource(Res.string.sync_remove_text)) },
        confirmButton = { Button(onClick = { confirmRemove = false; state.clearCredentials() }) { Text(stringResource(Res.string.sync_remove)) } },
        dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text(stringResource(Res.string.cancel)) } },
    )
}

private sealed interface Choice {
    data class Preset(val minutes: Int) : Choice
    data object Custom : Choice
    data object Off : Choice
}

/** 15 min, 30 min (Standard), 1 h, 2 h, 4 h, Benutzerdefiniert, Aus – in this order. */
@Composable
fun IntervalPicker(current: SyncInterval, onChange: (SyncInterval) -> Unit) {
    val selected: Choice = when (current) {
        is SyncInterval.Preset -> Choice.Preset(current.minutes)
        is SyncInterval.Custom -> Choice.Custom
        SyncInterval.Off -> Choice.Off
    }
    var customOpen by remember { mutableStateOf(current is SyncInterval.Custom) }
    var hours by remember { mutableStateOf(((current as? SyncInterval.Custom)?.minutes ?: 0).let { "${it / 60}" }) }
    var minutes by remember { mutableStateOf(((current as? SyncInterval.Custom)?.minutes ?: 0).let { "${it % 60}" }) }
    var error by remember { mutableStateOf(false) }
    val presetLabels = mapOf(
        15 to stringResource(Res.string.interval_15), 30 to stringResource(Res.string.interval_30), 60 to stringResource(Res.string.interval_60),
        120 to stringResource(Res.string.interval_120), 240 to stringResource(Res.string.interval_240),
    )
    val options: List<Pair<Choice, String>> = SyncInterval.PRESETS.map { Choice.Preset(it) to presetLabels.getValue(it) } +
        listOf(Choice.Custom to stringResource(Res.string.interval_custom), Choice.Off to stringResource(Res.string.interval_off))
    val shown = if (customOpen) Choice.Custom else selected
    RadioGroup(options, shown, { c ->
        when (c) {
            is Choice.Preset -> { customOpen = false; onChange(SyncInterval.Preset(c.minutes)) }
            Choice.Custom -> customOpen = true
            Choice.Off -> { customOpen = false; onChange(SyncInterval.Off) }
        }
    }, mapOf(Choice.Off to stringResource(Res.string.interval_off_note)))
    if (customOpen) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            InputField(stringResource(Res.string.interval_hours), hours, { hours = it; error = false }, null, numeric = true, modifier = Modifier.weight(1f))
            InputField(stringResource(Res.string.interval_minutes), minutes, { minutes = it; error = false }, null, numeric = true, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = {
                val v = SyncInterval.custom(hours.trim().toIntOrNull() ?: -1, minutes.trim().ifEmpty { "0" }.toIntOrNull() ?: -1)
                if (v == null) error = true else onChange(v)
            }) { Text(stringResource(Res.string.sync_apply)) }
        }
        if (error) Text(stringResource(Res.string.interval_custom_invalid), color = colors.negative, style = MaterialTheme.typography.bodySmall)
    }
    val min = de.daywork.app.platform.backgroundSyncMinimumMinutes
    val minutesNow = (current as? SyncInterval.Custom)?.minutes
    if (min != null && minutesNow != null && minutesNow < min) {
        Text(stringResource(Res.string.interval_android_min, min), color = colors.ink2, style = MaterialTheme.typography.bodySmall)
    }
}
