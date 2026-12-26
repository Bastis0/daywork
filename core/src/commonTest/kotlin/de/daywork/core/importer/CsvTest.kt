package de.daywork.core.importer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CsvTest {
    private fun read(text: String) = Csv.read("a.csv", text.encodeToByteArray())

    @Test
    fun togglBomQuotedCommas() {
        val t = read("﻿\"User\",\"Tags\"\r\n\"Max, M.\",\"Krank, Arbeit\"\r\n")
        assertEquals(listOf("User", "Tags"), t.header)
        assertEquals(listOf(CsvRow("a.csv", 2, listOf("Max, M.", "Krank, Arbeit"))), t.rows)
    }

    @Test
    fun semicolonWindows1252() {
        // "Ort;Preis\nBüro;5 €\n" in Windows-1252
        val bytes = "Ort;Preis\nB".encodeToByteArray() + 0xFC.toByte() + "ro;5 ".encodeToByteArray() + 0x80.toByte() + "\n".encodeToByteArray()
        val t = Csv.read("x.csv", bytes)
        assertEquals(listOf("Ort", "Preis"), t.header)
        assertEquals(listOf("Büro", "5 €"), t.rows.single().cells)
    }

    @Test
    fun tabSeparated() = assertEquals(listOf("1", "a,b"), read("x\ty\n1\ta,b").rows.single().cells)

    @Test
    fun separatorInsideQuotedHeaderDoesNotCount() =
        assertEquals(listOf("a,b,c,d", "e"), read("\"a,b,c,d\";e\n1;2\n").header)

    @Test
    fun quotedLineBreakAndDoubledQuotes() {
        val t = read("a,b\n\"one\ntwo\",\"say \"\"hi\"\"\"\n3,4\n")
        assertEquals(listOf(CsvRow("a.csv", 2, listOf("one\ntwo", "say \"hi\"")), CsvRow("a.csv", 4, listOf("3", "4"))), t.rows)
    }

    @Test
    fun oldMacAndBlankLines() = assertEquals(listOf(2 to "1", 4 to "2"), read("a,b\r1,x\r\r2,y").rows.map { it.line to it.cells[0] })

    @Test
    fun shortRowsArePadded() {
        val t = read("a,b,c\n1\n1,2,3,4\n")
        assertEquals(listOf("1", "", ""), t.rows[0].cells)
        assertEquals(listOf("1", "2", "3", "4"), t.rows[1].cells)   // nothing cut off
    }

    @Test
    fun headerOnlyHasNoRows() = assertEquals(emptyList(), read("a,b\n").rows)

    @Test
    fun unclosedQuoteIsAnError() { assertFailsWith<CsvException> { read("a,b\n\"1,2\n3,4\n") } }

    @Test
    fun emptyFile() {
        assertFailsWith<CsvException> { read("") }
        assertFailsWith<CsvException> { read("﻿ \n\n") }
    }

    @Test
    fun oversized() { assertFailsWith<CsvException> { Csv.read("a.csv", ByteArray(20 * 1024 * 1024 + 1)) } }

    @Test
    fun utf16() {
        val text = "Ort;Preis\nBüro;5 €\n"
        val le = byteArrayOf(-1, -2) + text.flatMap { listOf(it.code.toByte(), (it.code shr 8).toByte()) }.toByteArray()
        val be = byteArrayOf(-2, -1) + text.flatMap { listOf((it.code shr 8).toByte(), it.code.toByte()) }.toByteArray()
        for (b in listOf(le, be)) assertEquals(listOf("Büro", "5 €"), Csv.read("x", b).rows.single().cells)
    }

    @Test
    fun excelSeparatorLine() {
        val t = read("sep=;\r\na,b,c;d\r\n1;2\r\n")
        assertEquals(listOf("a,b,c", "d"), t.header)
        assertEquals(listOf(CsvRow("a.csv", 3, listOf("1", "2"))), t.rows)
        assertEquals(listOf("sep=x", "b"), read("sep=x,b\n1,2").header)   // an ordinary header
    }

    @Test
    fun windows1250OnlyForCzech() {
        fun cells(vararg b: Int) = Csv.read("x", "a;b\n".encodeToByteArray() + b.map { it.toByte() }.toByteArray()).rows.single().cells
        assertEquals(listOf("Začátek", "ě"), cells('Z'.code, 'a'.code, 0xE8, 0xE1, 't'.code, 'e'.code, 'k'.code, ';'.code, 0xEC))
        assertEquals(listOf("è", "ü"), cells(0xE8, ';'.code, 0xFC))          // not enough to be Czech
        assertEquals(listOf("ø", "å"), cells(0xF8, ';'.code, 0xE5))
    }
}
