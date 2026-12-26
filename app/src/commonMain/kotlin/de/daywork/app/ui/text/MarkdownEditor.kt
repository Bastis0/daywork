package de.daywork.app.ui.text

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import de.daywork.app.generated.resources.*
import de.daywork.app.ui.theme.colors
import de.daywork.app.ui.typingField
import org.jetbrains.compose.resources.stringResource

/** Read view of a description; checkboxes can be ticked directly ([onChange] gets the new text). */
@Composable
fun MarkdownView(text: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val blocks = Markdown.parse(text)
    Column(modifier) {
        if (blocks.isEmpty()) Text(stringResource(Res.string.md_empty), color = colors.ink3)
        for (b in blocks) when (b) {
            is Block.Heading -> Text(Markdown.inline(b.text), style = when (b.level) {
                1 -> MaterialTheme.typography.titleLarge; 2 -> MaterialTheme.typography.titleMedium; else -> MaterialTheme.typography.titleSmall
            }, modifier = Modifier.padding(top = 6.dp))
            is Block.Bullet -> Row(Modifier.padding(start = 4.dp, top = 2.dp)) {
                Box(Modifier.padding(top = 8.dp, end = 8.dp).size(4.dp).background(colors.ink2, CircleShape))
                Text(Markdown.inline(b.text))
            }
            is Block.Check -> Row(Modifier.heightIn(min = 40.dp).clickable { onChange(Markdown.toggleCheck(text, b.line)) }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = b.done, onCheckedChange = null)
                Text(Markdown.inline(b.text), color = if (b.done) colors.ink2 else colors.ink1, modifier = Modifier.padding(start = 6.dp))
            }
            is Block.Quote -> Row(Modifier.padding(vertical = 2.dp)) {
                Box(Modifier.width(3.dp).heightIn(min = 20.dp).background(colors.lineStrong))
                Text(Markdown.inline(b.text), color = colors.ink2, modifier = Modifier.padding(start = 8.dp))
            }
            Block.Rule -> HorizontalDivider(Modifier.padding(vertical = 6.dp), color = colors.lineStrong)
            is Block.Paragraph -> Text(Markdown.inline(b.text), modifier = Modifier.padding(top = 2.dp))
        }
    }
}

/** Description editor: toolbar (Text/Überschrift, B, I, S, Code, Liste, Checkliste, Zitat, Trennlinie) + view switch. */
@Composable
fun MarkdownEditor(text: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    var editing by remember { mutableStateOf(text.isEmpty()) }
    var value by remember { mutableStateOf(TextFieldValue(text)) }
    if (!editing && value.text != text) value = TextFieldValue(text)
    fun set(v: TextFieldValue) { value = v; onChange(v.text) }
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = colors.ink2, modifier = Modifier.weight(1f))
            TextButton(onClick = { editing = !editing }) { Text(stringResource(if (editing) Res.string.md_view else Res.string.md_edit)) }
        }
        if (editing) {
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                @Composable fun tool(name: org.jetbrains.compose.resources.StringResource, short: String, apply: () -> Unit) {
                    val desc = stringResource(name)
                    TextButton(onClick = apply, modifier = Modifier.semantics { contentDescription = desc }) {
                        Text(short, fontWeight = FontWeight.SemiBold)
                    }
                }
                tool(Res.string.md_heading, "H") { set(Markdown.toggleLinePrefix(value, "## ")) }
                tool(Res.string.md_bold, "B") { set(Markdown.toggleWrap(value, "**")) }
                tool(Res.string.md_italic, "I") { set(Markdown.toggleWrap(value, "*")) }
                tool(Res.string.md_strike, "S") { set(Markdown.toggleWrap(value, "~~")) }
                tool(Res.string.md_code, "</>") { set(Markdown.toggleWrap(value, "`")) }
                tool(Res.string.md_list, "•") { set(Markdown.toggleLinePrefix(value, "- ")) }
                tool(Res.string.md_check, "☐") { set(Markdown.toggleLinePrefix(value, "- [ ] ")) }
                tool(Res.string.md_quote, "❝") { set(Markdown.toggleLinePrefix(value, "> ")) }
                tool(Res.string.md_rule, "—") { set(TextFieldValue(value.text + (if (value.text.isEmpty() || value.text.endsWith("\n")) "" else "\n") + "---\n")) }
            }
            OutlinedTextField(value, { set(it) }, Modifier.fillMaxWidth().heightIn(min = 120.dp).typingField(), label = { Text(label) })
        } else {
            MarkdownView(text, onChange, Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(Res.string.md_edit)) { editing = true }.padding(vertical = 4.dp))
        }
    }
}
