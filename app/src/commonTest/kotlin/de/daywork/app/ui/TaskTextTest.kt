package de.daywork.app.ui

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import de.daywork.app.ui.tasks.HashQuery
import de.daywork.app.ui.tasks.parseHash
import de.daywork.app.ui.text.Block
import de.daywork.app.ui.text.Markdown
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TaskTextTest {
    @Test
    fun hashQueryParsing() {
        assertEquals(HashQuery("Mail", "ca"), parseHash("Mail #ca"))
        assertNull(parseHash("C# lernen"))
        assertEquals(HashQuery("Mail", ""), parseHash("Mail #"))
        assertEquals(HashQuery("a #b c", "de"), parseHash("a #b c #de"))
        assertEquals(HashQuery("", "Cast NG"), parseHash("#Cast NG"))
        assertNull(parseHash("Mail"))
    }

    @Test
    fun toggleBold() {
        val v = TextFieldValue("x abc y", TextRange(2, 5))
        val bold = Markdown.toggleWrap(v, "**")
        assertEquals("x **abc** y", bold.text)
        assertEquals(TextRange(4, 7), bold.selection)
        assertEquals("x abc y", Markdown.toggleWrap(bold, "**").text)
    }

    @Test
    fun toggleChecklistLine() {
        val v = TextFieldValue("eins\nzwei", TextRange(6))
        val c = Markdown.toggleLinePrefix(v, "- [ ] ")
        assertEquals("eins\n- [ ] zwei", c.text)
        assertEquals("eins\nzwei", Markdown.toggleLinePrefix(c, "- [ ] ").text)
    }

    @Test
    fun toggleCheckbox() {
        assertEquals("- [x] a\n- [ ] b", Markdown.toggleCheck("- [ ] a\n- [ ] b", 0))
        assertEquals("- [ ] a\n- [ ] b", Markdown.toggleCheck("- [x] a\n- [ ] b", 0))
    }

    @Test
    fun parseBlocks() {
        val blocks = Markdown.parse("# Titel\n- Punkt\n- [x] erledigt\n> Zitat\n---\nText **fett**")
        assertEquals(
            listOf(Block.Heading(1, "Titel"), Block.Bullet("Punkt"), Block.Check(true, "erledigt", 2), Block.Quote("Zitat"), Block.Rule, Block.Paragraph("Text **fett**")),
            blocks,
        )
    }

    @Test
    fun inlineStyles() {
        val a = Markdown.inline("a **b** *c* ~~d~~ `e`")
        assertEquals("a b c d e", a.text)
        assertEquals(4, a.spanStyles.size)
    }
}
