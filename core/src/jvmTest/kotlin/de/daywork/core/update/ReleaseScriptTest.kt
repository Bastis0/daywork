package de.daywork.core.update

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** packaging/release/manifest.py writes and signs latest.json; the app must read and accept exactly that. */
class ReleaseScriptTest {
    @Test
    fun manifestFromTheScriptIsAccepted() {
        val script = File("../packaging/release/manifest.py").absoluteFile
        val dir = Files.createTempDirectory("dw-rel").toFile()
        fun run(vararg cmd: String, env: Map<String, String> = emptyMap()): Int = runCatching {
            ProcessBuilder(*cmd).directory(dir).redirectErrorStream(true).also { it.environment().putAll(env) }.start()
                .also { it.inputStream.readBytes() }.waitFor()
        }.getOrDefault(-1)
        try {
            if (run("openssl", "version") != 0 || run("python3", "--version") != 0) { println("openssl/python3 missing: skipped"); return }
            assertEquals(0, run("openssl", "genpkey", "-algorithm", "ed25519", "-aes256", "-pass", "pass:testtest", "-out", "k.pem"))
            val files = listOf("a.AppImage", "b.zip", "c.apk").map { n -> File(dir, n).apply { writeBytes(n.repeat(1000).encodeToByteArray()) } }
            File(dir, "de.md").writeText("**Neu**\n- auf `Deutsch`")
            File(dir, "en.md").writeText("New in English")
            val code = run("python3", script.path, "--version", "9.9.9", "--date", "2026-12-28",
                "--linux", "a.AppImage", "--windows", "b.zip", "--android", "c.apk",
                "--notes-de", "de.md", "--notes-en", "en.md", "--notes-cs", "fehlt.md",
                "--key", "k.pem", "--out", "out", env = mapOf("DAYWORK_UPDATE_KEY_PASS" to "testtest"))
            assertEquals(0, code, "manifest.py failed")
            val json = File(dir, "out/latest.json").readBytes()
            val m = assertNotNull(parseManifest(json))
            assertEquals("9.9.9", m.version)
            assertEquals("New in English", m.notesFor("en"))
            assertEquals("Neu\n• auf Deutsch", m.notesFor("cs"), "missing cs falls back to German, as plain text")
            val b = files[1].readBytes()
            assertEquals(UpdateFile("b.zip", b.size.toLong(), MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }), m.file(UpdatePlatform.WINDOWS))
            val der = ProcessBuilder("openssl", "pkey", "-in", "k.pem", "-passin", "pass:testtest", "-pubout", "-outform", "DER").directory(dir).start().inputStream.readBytes()
            val pub = Base64.getEncoder().encodeToString(der.copyOfRange(der.size - 32, der.size))
            assertTrue(UpdateSignature.verify(json, File(dir, "out/latest.json.sig").readText(), pub))
        } finally {
            dir.deleteRecursively()
        }
    }
}
