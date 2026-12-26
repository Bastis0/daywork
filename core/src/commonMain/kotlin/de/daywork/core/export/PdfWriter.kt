package de.daywork.core.export

import kotlin.math.roundToLong

/**
 * Small PDF writer: A4 portrait, text in two embedded TrueType fonts (so every letter of the app's languages works and
 * can be copied), lines and filled rectangles. Coordinates in points from the top left; text sits on its baseline.
 */
class PdfWriter(regular: TrueTypeFont, bold: TrueTypeFont, private val title: String, private val language: String) {
    private class Used(val font: TrueTypeFont, val name: String) {
        /** glyph → code point */
        val glyphs = mutableMapOf<Int, Int>()
    }

    private val fonts = listOf(Used(regular, "F1"), Used(bold, "F2"))
    private val pages = mutableListOf<StringBuilder>()

    fun page() { pages += StringBuilder() }

    private fun content() = pages.lastOrNull() ?: run { page(); pages.last() }

    fun text(x: Double, y: Double, s: String, size: Double, bold: Boolean = false, gray: Double = 0.0, alignRight: Boolean = false) {
        if (s.isEmpty()) return
        val used = fonts[if (bold) 1 else 0]
        val glyphs = used.font.glyphs(s)
        glyphs.forEach { (g, cp) -> used.glyphs.getOrPut(g) { cp } }
        val left = if (alignRight) x - used.font.width(s, size) else x
        content().append("BT /${used.name} ${num(size)} Tf ${num(gray)} g 1 0 0 1 ${num(left)} ${num(HEIGHT - y)} Tm <")
            .append(glyphs.joinToString("") { hex4(it.first) }).append("> Tj ET\n")
    }

    fun line(x1: Double, y1: Double, x2: Double, y2: Double, gray: Double = 0.8) {
        content().append("0.5 w ${num(gray)} G ${num(x1)} ${num(HEIGHT - y1)} m ${num(x2)} ${num(HEIGHT - y2)} l S\n")
    }

    fun rect(x: Double, y: Double, w: Double, h: Double, gray: Double) {
        content().append("${num(gray)} g ${num(x)} ${num(HEIGHT - y - h)} ${num(w)} ${num(h)} re f\n")
    }

    fun bytes(): ByteArray {
        content()
        val out = Output()
        out.raw("%PDF-1.7\n%".encodeToByteArray() + ByteArray(4) { 0xE2.toByte() } + "\n".encodeToByteArray())
        // Fixed numbers: 1 catalog, 2 page tree, 3 info, then 5 objects per font, then 2 per page.
        val firstFont = 4
        val firstPage = firstFont + 5 * fonts.size
        out.obj(1, "<< /Type /Catalog /Pages 2 0 R /Lang (${language}) /ViewerPreferences << /DisplayDocTitle true >> >>")
        out.obj(2, "<< /Type /Pages /Count ${pages.size} /Kids [${pages.indices.joinToString(" ") { "${firstPage + 2 * it} 0 R" }}] >>")
        out.obj(3, "<< /Title <FEFF${title.map { hex4(it.code) }.joinToString("")}> /Creator (DayWork) >>")
        fonts.forEachIndexed { i, f -> font(out, firstFont + 5 * i, f) }
        val resources = "<< /Font << ${fonts.mapIndexed { i, f -> "/${f.name} ${firstFont + 5 * i} 0 R" }.joinToString(" ")} >> >>"
        pages.forEachIndexed { i, c ->
            val n = firstPage + 2 * i
            out.obj(n, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${num(WIDTH)} ${num(HEIGHT)}] /Resources $resources /Contents ${n + 1} 0 R >>")
            out.stream(n + 1, "", c.toString().encodeToByteArray())
        }
        return out.finish()
    }

    private fun font(out: Output, n: Int, f: Used) {
        val name = if (f.name == "F1") "Inter-Regular" else "Inter-Bold"   // embedded whole: no subset tag
        val used = f.glyphs.entries.sortedBy { it.key }
        out.obj(n, "<< /Type /Font /Subtype /Type0 /BaseFont /$name /Encoding /Identity-H /DescendantFonts [${n + 1} 0 R] /ToUnicode ${n + 4} 0 R >>")
        out.obj(n + 1, "<< /Type /Font /Subtype /CIDFontType2 /BaseFont /$name /CIDSystemInfo << /Registry (Adobe) /Ordering (Identity) /Supplement 0 >> " +
            "/FontDescriptor ${n + 2} 0 R /CIDToGIDMap /Identity /DW 600 /W [${used.joinToString(" ") { "${it.key} [${f.font.advance(it.key)}]" }}] >>")
        out.obj(n + 2, "<< /Type /FontDescriptor /FontName /$name /Flags 32 /FontBBox [${f.font.bbox.joinToString(" ")}] /ItalicAngle 0 " +
            "/Ascent ${f.font.ascent} /Descent ${f.font.descent} /CapHeight 730 /StemV 80 /FontFile2 ${n + 3} 0 R >>")
        out.stream(n + 3, "/Length1 ${f.font.bytes.size}", f.font.bytes)
        val map = buildString {
            append("/CIDInit /ProcSet findresource begin\n12 dict begin\nbegincmap\n/CMapName /Adobe-Identity-UCS def\n/CMapType 2 def\n")
            append("1 begincodespacerange\n<0000> <FFFF>\nendcodespacerange\n")
            for (chunk in used.chunked(100)) {
                append("${chunk.size} beginbfchar\n")
                chunk.forEach { (g, cp) -> append("<${hex4(g)}> <${utf16(cp)}>\n") }
                append("endbfchar\n")
            }
            append("endcmap\nCMapName currentdict /CMap defineresource pop\nend\nend\n")
        }
        out.stream(n + 4, "", map.encodeToByteArray())
    }

    /** Collects objects (written in number order) and their offsets. */
    private class Output {
        private val parts = mutableListOf<ByteArray>()
        private var size = 0
        private val offsets = mutableListOf<Int>()

        fun raw(b: ByteArray) {
            parts += b
            size += b.size
        }

        private fun begin(n: Int) {
            check(n == offsets.size + 1) { "object $n out of order" }
            offsets += size
            raw("$n 0 obj\n".encodeToByteArray())
        }

        fun obj(n: Int, body: String) {
            begin(n)
            raw("$body\nendobj\n".encodeToByteArray())
        }

        fun stream(n: Int, extra: String, data: ByteArray) {
            val z = deflate(data)
            begin(n)
            raw("<< /Length ${z.size} /Filter /FlateDecode $extra >>\nstream\n".encodeToByteArray())
            raw(z)
            raw("\nendstream\nendobj\n".encodeToByteArray())
        }

        fun finish(): ByteArray {
            val xref = size
            raw(buildString {
                append("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
                offsets.forEach { append("${it.toString().padStart(10, '0')} 00000 n \n") }
                append("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R /Info 3 0 R >>\nstartxref\n$xref\n%%EOF\n")
            }.encodeToByteArray())
            val result = ByteArray(size)
            var o = 0
            for (p in parts) {
                p.copyInto(result, o)
                o += p.size
            }
            return result
        }
    }

    companion object {
        const val WIDTH = 595.28
        const val HEIGHT = 841.89

        private fun hex4(v: Int) = v.toString(16).uppercase().padStart(4, '0')

        private fun utf16(cp: Int) = if (cp < 0x10000) hex4(cp) else (cp - 0x10000).let { hex4(0xD800 + (it shr 10)) + hex4(0xDC00 + (it and 0x3FF)) }

        /** Two decimals, never scientific notation. */
        private fun num(v: Double): String {
            val c = (v * 100).roundToLong()
            val a = if (c < 0) -c else c
            return (if (c < 0) "-" else "") + "${a / 100}.${(a % 100).toString().padStart(2, '0')}"
        }
    }
}
