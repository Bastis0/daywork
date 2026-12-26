package de.daywork.core.export

import de.daywork.core.model.Place
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

/** Texts and formats of the report in the app's language. */
class ReportTexts(
    val language: String,
    /** "Arbeitszeit November 2026" */
    val title: String,
    /** "Soll", "Arbeit" and "Differenz" of the summary line, already formatted. */
    val summary: String,
    /** 9 column heads: date, place, start, end, pauses, work, target, difference, remark. */
    val columns: List<String>,
    val running: String,
    /** Midnight at the end of a day ("24:00"). */
    val midnight: String,
    val monthSum: String,
    val weekSum: (LocalDate) -> String,
    val date: (LocalDate) -> String,
    val time: (LocalTime) -> String,
    val duration: (Int) -> String,
    val diff: (Int) -> String,
    val place: (Place) -> String,
    val remark: (ReportRemark) -> String,
    val page: (Int, Int) -> String,
    /** "Erstellt am …" */
    val created: String,
)

/** Lays the month out on A4 pages. */
object MonthReportPdf {
    private const val LEFT = 40.0
    private const val RIGHT = PdfWriter.WIDTH - 40.0
    private const val TOP = 50.0
    private const val BOTTOM = PdfWriter.HEIGHT - 48.0
    private const val SIZE = 8.0
    private const val LINE = 10.0
    private const val PAD = 2.0

    /** Left edge of a column, or its right edge for numbers. */
    private class Column(val x: Double, val right: Boolean, val width: Double)

    private val columns = listOf(
        Column(LEFT, false, 58.0), Column(LEFT + 60, false, 68.0),
        Column(LEFT + 160, true, 30.0), Column(LEFT + 196, true, 34.0), Column(LEFT + 236, true, 38.0), Column(LEFT + 276, true, 38.0),
        Column(LEFT + 316, true, 38.0), Column(LEFT + 360, true, 42.0), Column(LEFT + 370, false, RIGHT - LEFT - 370),
    )

    fun render(r: MonthReport, name: String, t: ReportTexts, regular: TrueTypeFont, bold: TrueTypeFont): ByteArray {
        // Two passes: the first only counts the pages for "page 1 of n".
        val count = Layout(r, name, t, regular, bold, total = 1).also { it.run() }.pages
        return Layout(r, name, t, regular, bold, total = count).run()
    }

    /** Lines of [text] no wider than [width]; words longer than a line are cut. */
    internal fun wrap(text: String, width: Double, font: TrueTypeFont, size: Double): List<String> {
        val lines = mutableListOf<String>()
        var line = ""
        // Words of emoji only vanish, with the separator before them if nothing follows.
        val words = text.split(Regex("\\s+")).filter { font.glyphs(it).isNotEmpty() }.dropLastWhile { it == "·" }
        for (word in words) {
            val joined = if (line.isEmpty()) word else "$line $word"
            if (font.width(joined, size) <= width) {
                line = joined
                continue
            }
            if (line.isNotEmpty()) lines += line
            var rest = word
            while (font.width(rest, size) > width && rest.length > 1) {
                var n = rest.length - 1
                while (n > 1 && font.width(rest.take(n), size) > width) n--
                lines += rest.take(n)
                rest = rest.drop(n)
            }
            line = rest
        }
        if (line.isNotEmpty()) lines += line
        return lines
    }

    private class Layout(
        private val r: MonthReport, private val name: String, private val t: ReportTexts,
        private val regular: TrueTypeFont, private val bold: TrueTypeFont, private val total: Int,
    ) {
        private val w = PdfWriter(regular, bold, t.title, t.language)
        var pages = 0
            private set
        private var y = 0.0

        fun run(): ByteArray {
            newPage()
            for (week in r.weeks) {
                week.rows.forEach { row(it) }
                sum(t.weekSum(week.from), week.ist, week.soll, week.diff, 0.95)
            }
            sum(t.monthSum, r.ist, r.soll, r.diff, 0.88)
            return w.bytes()
        }

        private fun newPage() {
            w.page()
            pages++
            y = TOP
            if (pages == 1) {
                for (line in wrap(t.title, RIGHT - LEFT, bold, 16.0)) { w.text(LEFT, y, line, 16.0, bold = true); y += 20 }
                if (name.isNotBlank()) for (line in wrap(name, RIGHT - LEFT, regular, 11.0)) { w.text(LEFT, y, line, 11.0); y += 15 }
                for (line in wrap(t.summary, RIGHT - LEFT, regular, 10.0)) { w.text(LEFT, y, line, 10.0); y += 14 }
                y += 8
            } else {
                w.text(LEFT, y, t.title, 9.0, gray = 0.35)
                y += 16
            }
            w.text(LEFT, PdfWriter.HEIGHT - 28, t.created, 7.5, gray = 0.35)
            w.text(RIGHT, PdfWriter.HEIGHT - 28, t.page(pages, total), 7.5, gray = 0.35, alignRight = true)
            cells(t.columns.map { listOf(it) }, isBold = true)
            w.line(LEFT, y - LINE, RIGHT, y - LINE, 0.5)
            y += 4
        }

        /** Cells of one row; every cell is a list of lines. Moves [y] below the row. */
        private fun cells(content: List<List<String>>, isBold: Boolean = false, gray: Double = 0.0, fill: Double? = null) {
            val height = maxOf(1, content.maxOf { it.size }) * LINE + 2 * PAD
            if (fill != null) w.rect(LEFT - 2, y - LINE + PAD, RIGHT - LEFT + 4, height - PAD, fill)
            content.forEachIndexed { i, lines ->
                lines.forEachIndexed { n, s -> w.text(columns[i].x, y + n * LINE, s, SIZE, isBold, gray, columns[i].right) }
            }
            y += height
        }

        private fun ensure(lines: Int) {
            if (y + lines * LINE + 2 * PAD > BOTTOM) newPage()
        }

        private fun row(d: ReportRow) {
            val work = d.start != null
            val end = when {
                d.running -> t.running
                d.endsAtMidnight -> t.midnight
                else -> d.end?.let(t.time).orEmpty()
            }
            val place = wrap(d.places.sortedBy { it.ordinal }.joinToString(", ") { t.place(it) }, columns[1].width, regular, SIZE)
            val remark = d.remarks.flatMap { wrap(t.remark(it), columns[8].width, regular, SIZE) }
            val line = listOf(
                listOf(t.date(d.date)), place, listOf(d.start?.let(t.time).orEmpty()), listOf(end),
                listOf(if (work && d.pause > 0) t.duration(d.pause) else ""), listOf(if (d.future || (d.ist == 0 && d.soll == 0)) "" else t.duration(d.ist)),
                listOf(if (d.soll > 0) t.duration(d.soll) else ""), listOf(if (d.future || (d.ist == 0 && d.soll == 0)) "" else t.diff(d.diff)), remark,
            )
            // A remark longer than a page continues on the next one.
            val perPage = ((BOTTOM - TOP - 40) / LINE).toInt()
            ensure(minOf(perPage, maxOf(place.size, remark.size, 1)))
            val gray = if (d.soll == 0 && d.ist == 0 || d.future) 0.45 else 0.0
            cells(line.map { it.take(perPage) }, gray = gray)
            var rest = remark.drop(perPage)
            while (rest.isNotEmpty()) {
                newPage()
                cells(List(8) { emptyList<String>() } + listOf(rest.take(perPage)), gray = gray)
                rest = rest.drop(perPage)
            }
        }

        private fun sum(label: String, ist: Int, soll: Int, diff: Int, fill: Double) {
            ensure(1)
            cells(
                listOf(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), listOf(t.duration(ist)), listOf(t.duration(soll)), listOf(t.diff(diff)), emptyList()),
                isBold = true, fill = fill,
            )
            w.text(LEFT, y - LINE - 2 * PAD, label, SIZE, bold = true)
        }
    }
}
