package de.daywork.core.export

import de.daywork.core.command.TestLog
import de.daywork.core.event.AbsenceSet
import de.daywork.core.event.FullDay
import de.daywork.core.event.WorkStarted
import de.daywork.core.event.WorkStopped
import de.daywork.core.model.AbsenceKind
import de.daywork.core.model.EntityId
import de.daywork.core.model.Place
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

class MonthReportPdfTest {
    private val now = Instant.parse("2026-11-01T10:00:00Z")
    private val zone = TimeZone.of("Europe/Berlin")
    private val texts = ReportTexts(
        "de", "Arbeitszeit Oktober 2026", "Soll 176:00 · Arbeit 124:00 · Differenz −52:00",
        listOf("Datum", "Ort", "Beginn", "Ende", "Pausen", "Arbeit", "Soll", "Diff", "Bemerkung"), "läuft", "24:00", "Summe Monat", { "Woche ab $it" },
        { "$it" }, { "$it" }, { "${it / 60}:${(it % 60).toString().padStart(2, '0')}" }, { "$it" }, { if (it == Place.OFFICE) "Büro" else "Homeoffice" },
        { if (it is ReportRemark.Absence) "Krank · ${it.note}" else "$it" }, { a, b -> "Seite $a von $b" }, "Erstellt am 01.11.2026",
    )

    private fun pdf(note: String): ByteArray {
        val log = TestLog()
        repeat(31) { i ->
            val s = Instant.parse("2026-10-01T06:00:00Z") + i.days
            log.add(listOf(WorkStarted(EntityId("w$i"), s, Place.OFFICE), WorkStopped(EntityId("w$i"), s + 4.hours),
                WorkStarted(EntityId("h$i"), s + 5.hours, Place.HOME), WorkStopped(EntityId("h$i"), s + 6.hours)), now)
            val d = LocalDate(2026, 10, i + 1)
            log.add(AbsenceSet(EntityId("a$i"), AbsenceKind.SICK, d, d, FullDay, false, note), now)
        }
        return MonthReportPdf.render(MonthReport.of(log.projection, LocalDate(2026, 10, 1), zone, now, false, true), "Max Mustermann", texts, TestFonts.regular, TestFonts.bold)
    }

    private fun withFile(bytes: ByteArray, block: (String) -> Unit) {
        val f = File.createTempFile("daywork", ".pdf")
        try { f.writeBytes(bytes); block(f.path) } finally { f.delete() }
    }

    private fun insideMargins(f: String) = tool("pdftotext", "-bbox", f, "-")?.let { out ->
        for (m in Regex("xMin=\"([\\d.]+)\" yMin=\"([\\d.]+)\" xMax=\"([\\d.]+)\" yMax=\"([\\d.]+)\"").findAll(out)) {
            val (x1, y1, x2, y2) = m.destructured.toList().map { it.toDouble() }
            assertTrue(x1 >= 38 && x2 <= 558 && y1 >= 20 && y2 <= 825, m.value)
        }
    }

    @Test
    fun ordinaryMonthFitsOnOnePage() = withFile(pdf("Attest")) { f ->
        insideMargins(f)
        tool("pdftotext", "-layout", f, "-")?.let {
            assertTrue("Seite 1 von 1" in it, it)
            assertTrue("Max Mustermann" in it && "Summe Monat" in it && "Krank · Attest" in it)
            assertEquals(5, Regex("Woche ab").findAll(it).count())
            assertTrue(Regex("2026-10-05 +Büro, +08:00 +14:00 +1:00 +5:00 +8:00").containsMatchIn(it) || Regex("2026-10-05 +Büro, Homeoffice +08:00 +14:00 +1:00 +5:00 +8:00").containsMatchIn(it), it)
        }
    }

    @Test
    fun longRemarksWrapAndPageBreaks() = withFile(pdf("Bescheinigung liegt vor und wurde nachgereicht ".repeat(8) + "x".repeat(200))) { f ->
        insideMargins(f)
        tool("pdfinfo", f)?.let { assertTrue(Regex("Pages: +([2-9]|\\d\\d)").containsMatchIn(it), it) }
        tool("pdftotext", "-layout", f, "-")?.let { out ->
            assertEquals(31, Regex("2026-10-\\d\\d").findAll(out.replace(Regex("Woche ab \\S+"), "")).count())
            val pages = Regex("Seite (\\d+) von (\\d+)").findAll(out).toList()
            assertEquals(pages.size, pages.last().groupValues[2].toInt())
        }
    }

    @Test
    fun remarkLongerThanAPageIsComplete() = withFile(pdf("wort ".repeat(2_500))) { f ->
        insideMargins(f)
        tool("pdftotext", f, "-")?.let { assertEquals(31 * 2_500, Regex("wort").findAll(it).count()) }
    }

    @Test
    fun wrapKeepsEveryCharacter() {
        val long = "a".repeat(300)
        assertEquals(long, MonthReportPdf.wrap(long, 100.0, TestFonts.regular, 8.0).joinToString(""))
        assertTrue(MonthReportPdf.wrap(long, 100.0, TestFonts.regular, 8.0).all { TestFonts.regular.width(it, 8.0) <= 100 })
    }

    @Test
    fun emojiAreLeftOut() {
        val f = TestFonts.regular
        fun lines(s: String) = MonthReportPdf.wrap(s, 500.0, f, 8.0)
        fun shown(s: String) = f.glyphs(s).map { it.second.toChar() }.joinToString("")
        assertEquals(listOf("Party am Abend"), lines("Party \uD83C\uDF89 am Abend"))
        assertEquals(listOf("Krank"), lines("Krank · \uD83E\uDD12"))
        assertEquals("Ab", shown("A\uD83D\uDC68\u200D\uD83D\uDCBBb\uD83D\uDC4D\uD83C\uDFFD"))
        assertEquals("?", shown("\u4E2D"))   // other unknown letters stay visible as missing
    }
}
