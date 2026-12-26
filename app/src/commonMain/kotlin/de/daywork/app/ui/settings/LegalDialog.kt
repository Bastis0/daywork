package de.daywork.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.daywork.app.generated.resources.Res
import de.daywork.app.generated.resources.close
import de.daywork.app.generated.resources.legal_missing
import de.daywork.app.platform.rememberBundledText
import de.daywork.app.ui.theme.colors
import org.jetbrains.compose.resources.stringResource

/** The two bundled legal texts, shown from Einstellungen → Über. */
enum class LegalText(val file: String) { LICENSE("LICENSE.txt"), NOTICES("THIRD-PARTY-NOTICES.txt") }

/** Splits a text file into blocks at blank lines, so long files scroll lazily. */
internal fun legalBlocks(text: String): List<String> = text.replace("\r\n", "\n").split(Regex("\n\\s*\n")).map { it.trimEnd() }.filter { it.isNotBlank() }

/** Full-screen view of a bundled legal text in a fixed-width font (the lists are aligned in columns). */
@Composable
fun LegalDialog(kind: LegalText, title: String, onClose: () -> Unit) {
    val text = rememberBundledText(kind.file)
    val blocks = remember(text) { text?.let(::legalBlocks) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(colors.bg)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium, color = colors.ink1)
                TextButton(onClick = onClose) { Text(stringResource(Res.string.close)) }
            }
            when {
                blocks == null && text == null -> Unit
                blocks.isNullOrEmpty() -> Text(stringResource(Res.string.legal_missing), Modifier.padding(16.dp), color = colors.ink2)
                else -> SelectionContainer {
                    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                        items(blocks) { b ->
                            Text(b, Modifier.padding(vertical = 6.dp), fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 16.sp, color = colors.ink1)
                        }
                    }
                }
            }
        }
    }
}
