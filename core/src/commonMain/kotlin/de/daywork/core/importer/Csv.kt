package de.daywork.core.importer

/** A data record; [line] is the line of the file where it starts (1-based). */
data class CsvRow(val file: String, val line: Int, val cells: List<String>)

data class CsvTable(val header: List<String>, val rows: List<CsvRow>)

enum class CsvProblem { EMPTY, TOO_LARGE, UNCLOSED_QUOTE }

class CsvException(val file: String, val problem: CsvProblem) : Exception("$file: $problem")

/** CSV as written by Toggl, Excel & co.: comma, semicolon or tab; UTF-8 (with or without BOM), UTF-16 with BOM, Windows-1252 or (Czech) Windows-1250. */
object Csv {
    const val MAX_BYTES = 20 * 1024 * 1024

    /** @throws CsvException if the file has no header, is too large or a quoted field never ends. */
    fun read(file: String, bytes: ByteArray): CsvTable {
        if (bytes.size > MAX_BYTES) throw CsvException(file, CsvProblem.TOO_LARGE)
        val text = decode(bytes).removePrefix("﻿")
        val records = records(file, text, separator(text)).filter { r -> r.cells.any { it.isNotBlank() } }
            // Excel's separator line; it only names what is counted or given below anyway.
            .let { r -> if (SEP_LINE.containsMatchIn(text)) r.drop(1) else r }
        val header = records.firstOrNull()?.cells?.map { it.trim() } ?: throw CsvException(file, CsvProblem.EMPTY)
        return CsvTable(header, records.drop(1).map { r ->
            if (r.cells.size >= header.size) r else r.copy(cells = r.cells + List(header.size - r.cells.size) { "" })
        })
    }

    private val SEP_LINE = Regex("""^\s*"?sep=([,;\t])"?\r?(?:\n|$)""", RegexOption.IGNORE_CASE)

    private fun decode(bytes: ByteArray): String {
        fun u8(i: Int) = bytes[i].toInt() and 0xFF
        if (bytes.size >= 2) {
            val first = u8(0) shl 8 or u8(1)
            if (first == 0xFFFE || first == 0xFEFF) {
                val little = first == 0xFFFE
                return buildString(bytes.size / 2) {
                    for (i in 2 until bytes.size - 1 step 2) append((if (little) u8(i + 1) shl 8 or u8(i) else u8(i) shl 8 or u8(i + 1)).toChar())
                }
            }
        }
        return try {
            bytes.decodeToString(throwOnInvalidSequence = true)
        } catch (e: CharacterCodingException) {
            val czech = isWindows1250(bytes)
            buildString(bytes.size) {
                for (b in bytes) {
                    val c = b.toInt() and 0xFF
                    append(if (c < 0x80) c.toChar() else if (czech) WINDOWS_1250[c - 0x80] else if (c < 0xA0) WINDOWS_1252[c - 0x80] else c.toChar())
                }
            }
        }
    }

    /**
     * German letters are the same in both code pages. Czech if there are letters that Western texts hardly use (ě ř ů ň ď ť)
     * and none that Czech ones never use (à æ ê ñ å ã õ û).
     */
    private fun isWindows1250(bytes: ByteArray): Boolean {
        val used = bytes.map { it.toInt() and 0xFF }.toSet()
        return used.any { it in CZECH_1250 } && used.none { it in WESTERN_1252 }
    }

    private val CZECH_1250 = setOf(0xEC, 0xF8, 0xF9, 0xF2, 0xEF, 0x9D, 0x8D, 0xCC, 0xD8, 0xD9, 0xD2, 0xCF)
    private val WESTERN_1252 = setOf(0xE0, 0xE6, 0xEA, 0xF1, 0xE5, 0xE3, 0xF5, 0xFB, 0xC5, 0xC6, 0xD1)

    /** The most frequent candidate outside quotes in the first non-blank line. */
    private fun separator(text: String): Char {
        SEP_LINE.find(text)?.let { return it.groupValues[1].single() }
        val count = mutableMapOf(',' to 0, ';' to 0, '\t' to 0)
        var quoted = false
        for (c in text.trimStart('\r', '\n', ' ')) {
            if (c == '"') quoted = !quoted
            if (!quoted) {
                if (c == '\n' || c == '\r') break
                count[c]?.let { count[c] = it + 1 }
            }
        }
        return count.maxBy { it.value }.key
    }

    private fun records(file: String, text: String, separator: Char): List<CsvRow> {
        val result = mutableListOf<CsvRow>()
        var cells = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var line = 1
        var startLine = 1
        var i = 0
        fun endCell() {
            cells += cell.toString()
            cell.clear()
        }
        fun endRecord() {
            endCell()
            result += CsvRow(file, startLine, cells)
            cells = mutableListOf()
        }
        while (i < text.length) {
            val c = text[i]
            val lineBreak = c == '\n' || (c == '\r' && text.getOrNull(i + 1) != '\n')
            if (lineBreak) line++
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> { cell.append('"'); i++ }
                quoted && c == '"' -> quoted = false
                quoted -> cell.append(c)
                // Only at the start of a field; a quote inside an unquoted field is an ordinary character.
                c == '"' && cell.isEmpty() -> quoted = true
                c == separator -> endCell()
                lineBreak -> { endRecord(); startLine = line }
                c == '\r' -> Unit
                else -> cell.append(c)
            }
            i++
        }
        if (quoted) throw CsvException(file, CsvProblem.UNCLOSED_QUOTE)
        if (cell.isNotEmpty() || cells.isNotEmpty()) endRecord()
        return result
    }

    /** 0x80–0xFF; unassigned bytes become U+FFFD. */
    private const val WINDOWS_1250 =
        "€�‚�„…†‡�‰Š‹ŚŤŽŹ�‘’“”•–—�™š›śťžź" +
            "\u00A0ˇ˘Ł¤Ą¦§¨©Ş«¬\u00AD®Ż°±˛ł´µ¶·¸ąş»Ľ˝ľżŔÁÂĂÄĹĆÇČÉĘËĚÍÎĎĐŃŇÓÔŐÖ×ŘŮÚŰÜÝŢßŕáâăäĺćçčéęëěíîďđńňóôőö÷řůúűüýţ˙"

    /** 0x80–0x9F; unassigned bytes become U+FFFD. */
    private const val WINDOWS_1252 =
        "€�‚ƒ„…†‡ˆ‰Š‹Œ�Ž�" +
            "�‘’“”•–—˜™š›œ�žŸ"
}
