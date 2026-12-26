package de.daywork.core.export

import java.awt.Font
import java.awt.font.FontRenderContext
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** The app's own fonts. */
internal object TestFonts {
    private val dir = File("../app/src/commonMain/composeResources/font")
    val regularFile = File(dir, "inter_regular.ttf")
    val regular = TrueTypeFont(regularFile.readBytes())
    val bold = TrueTypeFont(File(dir, "inter_semibold.ttf").readBytes())
}

internal fun tool(vararg cmd: String): String? = runCatching {
    val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
    val out = p.inputStream.readBytes().decodeToString()
    check(p.waitFor(20, TimeUnit.SECONDS))
    "${p.exitValue()}\n$out"
}.getOrNull()

class PdfWriterTest {
    private fun writer() = PdfWriter(TestFonts.regular, TestFonts.bold, "Bericht – Příklad", "de")

    private fun sample() = writer().apply {
        page()
        text(40.0, 60.0, "Přehled – Überstunden ±0:00", 12.0)
        text(555.0, 80.0, "rechts −1:30", 10.0, bold = true, gray = 0.4, alignRight = true)
        rect(40.0, 100.0, 200.0, 20.0, 0.9)
        line(40.0, 130.0, 555.0, 130.0)
        page()
        text(40.0, 60.0, "Seite zwei", 12.0)
    }.bytes()

    private fun withFile(bytes: ByteArray, block: (String) -> Unit) {
        val f = File.createTempFile("daywork", ".pdf")
        try { f.writeBytes(bytes); block(f.path) } finally { f.delete() }
    }

    @Test
    fun startsWithPdfHeaderAndEof() {
        val s = sample().toString(Charsets.ISO_8859_1)
        assertTrue(s.startsWith("%PDF-1.7\n"))
        assertTrue(s.trimEnd().endsWith("%%EOF"))
        assertEquals(2, Regex("/Type ?/Page\\b").findAll(s).count())
    }

    @Test
    fun xrefOffsetsPointToObjects() {
        val s = sample().toString(Charsets.ISO_8859_1)
        val xref = s.substringAfterLast("startxref\n").substringBefore("\n").toInt()
        assertTrue(s.startsWith("xref\n", xref))
        val entries = Regex("(\\d{10}) 00000 n \n").findAll(s.substring(xref)).map { it.groupValues[1].toInt() }.toList()
        assertTrue(entries.size > 5)
        entries.forEachIndexed { i, o -> assertTrue(s.startsWith("${i + 1} 0 obj\n", o), "object ${i + 1}") }
    }

    @Test
    fun czechAndGermanGlyphsExist() {
        for (f in listOf(TestFonts.regular, TestFonts.bold)) for (c in "ěščřžýáíéúůťďňĚŠČŘŽÝÁÍÉÚŮŤĎŇÄÖÜäöüß−±–·„“✎…")
            if (c != '✎') assertNotEquals(0, f.glyph(c.code), "$c")
    }

    @Test
    fun widthMatchesAwt() {
        val awt = Font.createFont(Font.TRUETYPE_FONT, TestFonts.regularFile).deriveFont(100f)
        val frc = FontRenderContext(null, true, true)
        for (t in listOf("Arbeit", "Überstunden-Ausgleich 08:00", "úterý 24. listopadu")) {
            val expected = t.sumOf { c -> awt.createGlyphVector(frc, charArrayOf(c)).getGlyphMetrics(0).advanceX.toDouble() }
            assertTrue(abs(TestFonts.regular.width(t, 100.0) - expected) < expected * 0.005, "$t: ${TestFonts.regular.width(t, 100.0)} / $expected")
        }
    }

    @Test
    fun missingGlyphBecomesQuestionMark() {
        val w = writer()
        w.page()
        w.text(40.0, 40.0, "Arzt 中 ok\nzwei\tdrei", 10.0)
        withFile(w.bytes()) { f -> tool("pdftotext", f, "-")?.let { assertTrue("Arzt ? ok zwei drei" in it, it) } }
    }

    @Test
    fun textSurvivesPdftotext() = withFile(sample()) { f ->
        tool("pdftotext", "-layout", f, "-")?.let {
            assertTrue("Přehled – Überstunden ±0:00" in it, it)
            assertTrue("rechts −1:30" in it && "Seite zwei" in it)
        }
        tool("pdfinfo", f)?.let { assertTrue("Bericht – Příklad" in it && "A4" in it, it) }
        tool("pdffonts", f)?.let { assertTrue(Regex("yes +(yes|no) +yes").containsMatchIn(it), it) }
        tool("qpdf", "--check", f)?.let { assertTrue(it.startsWith("0\n"), it) }
    }

    @Test
    fun emptyDocumentHasAPage() = assertEquals(1, Regex("/Type ?/Page\\b").findAll(writer().bytes().toString(Charsets.ISO_8859_1)).count())
}
