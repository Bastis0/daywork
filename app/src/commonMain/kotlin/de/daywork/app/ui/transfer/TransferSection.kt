package de.daywork.app.ui.transfer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import de.daywork.app.generated.resources.*
import de.daywork.app.ui.settings.SettingsGroup
import de.daywork.app.ui.theme.colors
import org.jetbrains.compose.resources.stringResource

/** Settings → "Import und Export". */
@Composable
fun TransferSection(onImport: () -> Unit, onExportCsv: () -> Unit, onExportPdf: () -> Unit) {
    SettingsGroup(stringResource(Res.string.settings_transfer)) {
        Text(stringResource(Res.string.settings_transfer_text), color = colors.ink2)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onImport) { Text(stringResource(Res.string.import_open)) }
            OutlinedButton(onClick = onExportCsv) { Text(stringResource(Res.string.export_csv_open)) }
            OutlinedButton(onClick = onExportPdf) { Text(stringResource(Res.string.export_pdf_open)) }
        }
    }
}
