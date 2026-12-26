package de.daywork.core.export

/** The parts of a TrueType font a PDF needs: character → glyph, glyph widths, metrics. */
class TrueTypeFont(val bytes: ByteArray) {
    private val tables: Map<String, Int> = (0 until u16(4)).associate { i ->
        val o = 12 + 16 * i
        bytes.decodeToString(o, o + 4) to i32(o + 8)
    }
    private fun table(name: String) = requireNotNull(tables[name]) { "Font table $name missing" }

    private val unitsPerEm = u16(table("head") + 18)
    /** xMin, yMin, xMax, yMax in 1/1000 em. */
    val bbox: List<Int> = (0..3).map { scale(s16(table("head") + 36 + 2 * it)) }
    val ascent = scale(s16(table("hhea") + 4))
    val descent = scale(s16(table("hhea") + 6))
    private val metrics = u16(table("hhea") + 34)
    private val glyphCount = u16(table("maxp") + 4)
    private val cmap: Int = cmapOffset()

    private fun u8(o: Int) = bytes[o].toInt() and 0xFF
    private fun u16(o: Int) = (u8(o) shl 8) or u8(o + 1)
    private fun s16(o: Int) = u16(o).toShort().toInt()
    private fun i32(o: Int) = (u16(o) shl 16) or u16(o + 2)
    private fun scale(v: Int) = v * 1000 / unitsPerEm

    /** Unicode subtable: format 12 preferred, else 4. */
    private fun cmapOffset(): Int {
        val base = table("cmap")
        val subtables = (0 until u16(base + 2)).map { base + i32(base + 4 + 8 * it + 4) }
        return subtables.firstOrNull { u16(it) == 12 } ?: subtables.firstOrNull { u16(it) == 4 } ?: error("No Unicode cmap")
    }

    /** Glyph id, 0 if the font lacks the character. */
    fun glyph(codePoint: Int): Int = if (u16(cmap) == 12) glyph12(codePoint) else glyph4(codePoint)

    private fun glyph12(c: Int): Int {
        for (i in 0 until i32(cmap + 12)) {
            val g = cmap + 16 + 12 * i
            if (c >= i32(g) && c <= i32(g + 4)) return i32(g + 8) + c - i32(g)
        }
        return 0
    }

    private fun glyph4(c: Int): Int {
        if (c > 0xFFFF) return 0
        val seg2 = u16(cmap + 6)
        val ends = cmap + 14
        val starts = ends + seg2 + 2
        val deltas = starts + seg2
        val offsets = deltas + seg2
        for (i in 0 until seg2 step 2) {
            if (c > u16(ends + i)) continue
            if (c < u16(starts + i)) return 0
            val offset = u16(offsets + i)
            if (offset == 0) return (c + u16(deltas + i)) and 0xFFFF
            val g = u16(offsets + i + offset + 2 * (c - u16(starts + i)))
            return if (g == 0) 0 else (g + u16(deltas + i)) and 0xFFFF
        }
        return 0
    }

    /** Advance width of a glyph in font units per em × 1000. */
    fun advance(glyph: Int): Int = scale(u16(table("hmtx") + 4 * minOf(glyph, metrics - 1, glyphCount - 1)))

    /** The glyphs of [text] with their code points; line breaks and tabs become spaces, emoji the font lacks are left out, other unknown characters "?". */
    fun glyphs(text: String): List<Pair<Int, Int>> = buildList {
        var i = 0
        while (i < text.length) {
            val c = text[i]
            val pair = c.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()
            val raw = if (pair) 0x10000 + ((c.code - 0xD800) shl 10) + (text[i + 1].code - 0xDC00) else c.code
            i += if (pair) 2 else 1
            val cp = if (raw < 0x20) 0x20 else raw
            val g = glyph(cp)
            if (raw == 0xFE0F || raw == 0x200D || (g == 0 && isEmoji(cp))) continue
            add(if (g != 0) g to cp else glyph('?'.code) to '?'.code)
        }
    }

    private fun isEmoji(c: Int) = c in 0x1F000..0x1FAFF || c in 0x2300..0x23FF || c in 0x2600..0x27BF || c in 0x2B00..0x2BFF ||
        c == 0x20E3 || c in 0xE0020..0xE007F

    fun width(text: String, size: Double): Double = glyphs(text).sumOf { advance(it.first) } * size / 1000
}
