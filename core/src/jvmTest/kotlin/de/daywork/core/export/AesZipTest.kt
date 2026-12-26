package de.daywork.core.export

import java.io.File
import java.nio.file.Files
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import org.junit.Assume.assumeTrue

/** Checked against 7-Zip as an independent implementation; skipped without it. */
class AesZipTest {
    private val sevenZip = File("/usr/bin/7z")

    /** Exit code and, if the entry was written, its bytes. */
    private fun extract(zip: ByteArray, password: String, entry: String): Pair<Int, ByteArray?> {
        assumeTrue(sevenZip.canExecute())
        val dir = Files.createTempDirectory("aeszip").toFile()
        try {
            val file = dir.resolve("a.zip").apply { writeBytes(zip) }
            val out = dir.resolve("out")
            val process = ProcessBuilder(sevenZip.path, "x", "-y", "-p$password", "-o${out.path}", file.path)
                .redirectErrorStream(true).start()
            process.inputStream.readBytes()
            val code = process.waitFor()
            return code to out.resolve(entry).takeIf { it.isFile }?.readBytes()
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun roundTrip(content: ByteArray, password: String) {
        val (code, bytes) = extract(AesZip.write("a.csv", content, password.toCharArray()), password, "a.csv")
        assertEquals(0, code)
        assertContentEquals(content, bytes)
    }

    @Test
    fun sevenZipExtractsWithPassword() = roundTrip(Random(1).nextBytes(100_003), "geheim 123")

    @Test
    fun emptyContent() = roundTrip(ByteArray(0), "geheim 123")

    /** Archivers on Windows read ZIP passwords in the local code page, so such a ZIP might never open again. */
    @Test
    fun nonAsciiPasswordIsRejected() {
        for (password in listOf("Schlüssel1", "heslo-čř1", "geheim\t123", "geheim\u007F12")) {
            assertFailsWith<IllegalArgumentException> { AesZip.write("a.csv", ByteArray(1), password.toCharArray()) }
        }
    }

    @Test
    fun wholePrintableAsciiRangeWorks() = roundTrip("Art;Büro\n".encodeToByteArray(), " ~Aa0!#\$%&'()*+,./:;<=>?@[]^_`{|}")

    @Test
    fun wrongPasswordFails() {
        val (code, _) = extract(AesZip.write("a.csv", "x".repeat(100).encodeToByteArray(), "geheim 123".toCharArray()), "geheim 124", "a.csv")
        assertNotEquals(0, code)
    }

    @Test
    fun saltIsFreshEveryTime() {
        val pw = "geheim 123".toCharArray()
        val content = "content".encodeToByteArray()
        assertNotEquals(AesZip.write("a.csv", content, pw).toList(), AesZip.write("a.csv", content, pw).toList())
        assertEquals("geheim 123", pw.concatToString())   // the caller owns and wipes it
    }
}
