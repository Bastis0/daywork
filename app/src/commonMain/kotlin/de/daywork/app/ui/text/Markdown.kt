package de.daywork.app.ui.text

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration

sealed interface Block {
    data class Heading(val level: Int, val text: String) : Block
    data class Bullet(val text: String) : Block
    /** [line] = index of the source line, for toggling. */
    data class Check(val done: Boolean, val text: String, val line: Int) : Block
    data class Quote(val text: String) : Block
    data object Rule : Block
    data class Paragraph(val text: String) : Block
}

/**
 * The small Markdown subset of task and quest descriptions ("Rich Text" in Quest): headings, bold, italic,
 * strike-through, code, lists, checklists, quotes, rules. Stored as plain text, so it syncs and diffs as text.
 */
object Markdown {
    fun parse(text: String): List<Block> = text.lines().mapIndexedNotNull { i, raw ->
        val l = raw.trimEnd()
        when {
            l.isBlank() -> null
            l == "---" -> Block.Rule
            l.startsWith("### ") -> Block.Heading(3, l.drop(4))
            l.startsWith("## ") -> Block.Heading(2, l.drop(3))
            l.startsWith("# ") -> Block.Heading(1, l.drop(2))
            l.startsWith("- [ ] ") -> Block.Check(false, l.drop(6), i)
            l.startsWith("- [x] ") || l.startsWith("- [X] ") -> Block.Check(true, l.drop(6), i)
            l.startsWith("- ") -> Block.Bullet(l.drop(2))
            l.startsWith("> ") -> Block.Quote(l.drop(2))
            else -> Block.Paragraph(l)
        }
    }

    private val markers = listOf("**", "~~", "*", "`")

    fun inline(text: String): AnnotatedString = buildAnnotatedString {
        var i = 0
        while (i < text.length) {
            val m = markers.firstOrNull { text.startsWith(it, i) }
            val close = m?.let { text.indexOf(it, i + it.length) }?.takeIf { it > i + m.length }
            if (m != null && close != null) {
                val style = when (m) {
                    "**" -> SpanStyle(fontWeight = FontWeight.SemiBold)
                    "*" -> SpanStyle(fontStyle = FontStyle.Italic)
                    "~~" -> SpanStyle(textDecoration = TextDecoration.LineThrough)
                    else -> SpanStyle(fontFamily = FontFamily.Monospace)
                }
                val start = length
                append(text.substring(i + m.length, close))
                addStyle(style, start, length)
                i = close + m.length
            } else {
                append(text[i]); i++
            }
        }
    }

    /** Wraps the selection in [marker] or removes it if it is already wrapped. */
    fun toggleWrap(v: TextFieldValue, marker: String): TextFieldValue {
        val s = v.selection.min
        val e = v.selection.max
        val t = v.text
        val wrapped = s >= marker.length && t.startsWith(marker, s - marker.length) && t.startsWith(marker, e)
        return if (wrapped) {
            val text = t.substring(0, s - marker.length) + t.substring(s, e) + t.substring(e + marker.length)
            TextFieldValue(text, TextRange(s - marker.length, e - marker.length))
        } else {
            val text = t.substring(0, s) + marker + t.substring(s, e) + marker + t.substring(e)
            TextFieldValue(text, TextRange(s + marker.length, e + marker.length))
        }
    }

    /** Adds [prefix] to the line of the cursor or removes it. */
    fun toggleLinePrefix(v: TextFieldValue, prefix: String): TextFieldValue {
        val t = v.text
        val lineStart = t.lastIndexOf('\n', (v.selection.min - 1).coerceAtLeast(0)).let { if (v.selection.min == 0) 0 else it + 1 }
        return if (t.startsWith(prefix, lineStart)) {
            TextFieldValue(t.removeRange(lineStart, lineStart + prefix.length), TextRange((v.selection.min - prefix.length).coerceAtLeast(lineStart)))
        } else {
            TextFieldValue(t.substring(0, lineStart) + prefix + t.substring(lineStart), TextRange(v.selection.min + prefix.length))
        }
    }

    /** Toggles the checkbox on source line [line]. */
    fun toggleCheck(text: String, line: Int): String = text.lines().mapIndexed { i, l ->
        when {
            i != line -> l
            l.startsWith("- [ ] ") -> "- [x] " + l.drop(6)
            l.startsWith("- [x] ") || l.startsWith("- [X] ") -> "- [ ] " + l.drop(6)
            else -> l
        }
    }.joinToString("\n")
}
