package de.daywork.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.daywork.app.generated.resources.*
import de.daywork.app.platform.LocalLanguage
import de.daywork.app.ui.settings.SwitchRow
import de.daywork.app.ui.theme.colors
import de.daywork.app.update.UpdateController
import de.daywork.app.update.UpdateUi
import org.jetbrains.compose.resources.stringResource

/** Dialog for a found, loading, installed or rolled-back update; shows nothing otherwise. Lies above every layout. */
@Composable
fun UpdateDialog(updates: UpdateController) {
    val ui by updates.ui.collectAsState()
    val uri = LocalUriHandler.current
    when (val s = ui) {
        is UpdateUi.Available -> if (s.showDialog) {
            val lang = LocalLanguage.current.tag
            AlertDialog(
                onDismissRequest = updates::later,
                title = { Text(stringResource(Res.string.update_title, s.manifest.version)) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val notes = s.manifest.notesFor(lang)
                        if (notes.isNotBlank()) Text(notes)
                        if (s.downloadFailed) Text(stringResource(Res.string.update_download_failed), color = colors.negative,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    }
                },
                confirmButton = {
                    if (updates.canInstall(s)) Button(onClick = updates::install) { Text(stringResource(Res.string.update_install)) }
                    else Button(onClick = { updates.downloadUrl()?.let { runCatching { uri.openUri(it) } }; updates.later() }) {
                        Text(stringResource(Res.string.update_download))
                    }
                },
                dismissButton = { TextButton(onClick = updates::later) { Text(stringResource(Res.string.update_later)) } },
            )
        }
        is UpdateUi.Downloading -> AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(Res.string.update_title, s.manifest.version)) },
            text = {
                val pct = if (s.total > 0) (s.done * 100 / s.total).toInt() else 0
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(Res.string.update_downloading, "$pct %"), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = { TextButton(onClick = updates::cancel) { Text(stringResource(Res.string.cancel)) } },
        )
        is UpdateUi.Ready -> if (s.showDialog) AlertDialog(
            onDismissRequest = updates::later,
            title = { Text(stringResource(Res.string.update_title, s.version)) },
            text = { Text(stringResource(Res.string.update_ready)) },
            confirmButton = { Button(onClick = updates::restart) { Text(stringResource(Res.string.update_restart)) } },
            dismissButton = { TextButton(onClick = updates::later) { Text(stringResource(Res.string.update_later)) } },
        )
        is UpdateUi.Failed -> AlertDialog(
            onDismissRequest = updates::later,
            title = { Text(stringResource(Res.string.update_failed_title)) },
            text = { Text(stringResource(Res.string.update_failed, s.version)) },
            confirmButton = { TextButton(onClick = updates::later) { Text(stringResource(Res.string.ok)) } },
        )
        else -> Unit
    }
}

/** Rows under Einstellungen → Über: automatic check, check button and the last result. */
@Composable
fun UpdateAboutRows(updates: UpdateController, auto: Boolean, onAuto: (Boolean) -> Unit) {
    val ui by updates.ui.collectAsState()
    SwitchRow(stringResource(Res.string.update_auto), stringResource(Res.string.update_privacy), auto, onAuto)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton(onClick = updates::checkNow, enabled = ui != UpdateUi.Checking && ui !is UpdateUi.Downloading,
            modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(Res.string.update_check)) }
        val s = ui
        if (s is UpdateUi.Available && !s.showDialog) OutlinedButton(onClick = updates::show, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(Res.string.update_show))
        }
        if (s is UpdateUi.Ready && !s.showDialog) Button(onClick = updates::restart, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(Res.string.update_restart))
        }
    }
    val line = when (val s = ui) {
        UpdateUi.Checking -> stringResource(Res.string.update_checking)
        UpdateUi.UpToDate -> stringResource(Res.string.update_status_current)
        UpdateUi.Offline -> stringResource(Res.string.update_status_offline)
        UpdateUi.Invalid -> stringResource(Res.string.update_status_invalid)
        is UpdateUi.Available -> stringResource(Res.string.update_status_available, s.manifest.version)
        is UpdateUi.Ready -> stringResource(Res.string.update_status_ready, s.version)
        else -> null
    }
    if (line != null) Text(line, color = colors.ink2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}
