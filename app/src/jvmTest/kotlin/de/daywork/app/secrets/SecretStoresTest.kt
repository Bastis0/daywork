package de.daywork.app.secrets

import de.daywork.app.settings.SecretResult
import de.daywork.app.settings.SecretStoreException
import de.daywork.app.settings.SecretStoreKind
import de.daywork.app.settings.SyncCredentials
import de.daywork.core.sync.crypto.StoredProtection
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.exists
import kotlin.io.path.readBytes
import kotlin.io.path.writeBytes
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SecretStoresTest {
    private val dir: Path = Files.createTempDirectory("daywork-secrets")
    private val creds = SyncCredentials.WebDav("https://cloud.example.org/remote.php/dav/files/anna/", "anna-user", "pw-Xy7-secret")

    @AfterTest fun cleanup() = dir.toFile().deleteRecursively().let { }

    @Test
    fun credentialsToStringHidesPassword() {
        assertFalse("pw-Xy7-secret" in creds.toString())
        assertTrue("anna-user" in creds.toString())
    }

    @Test
    fun fallbackRoundTripAndClear() {
        val s = FallbackFileStore(dir)
        assertEquals(SecretStoreKind.FALLBACK_FILE, s.kind)
        assertEquals(SecretResult.Empty, s.load())
        s.save(creds)
        assertEquals(SecretResult.Found(creds), s.load())
        s.clear()
        assertEquals(SecretResult.Empty, s.load())
        assertFalse(dir.resolve("credentials.bin").exists())
        assertFalse(dir.resolve("credentials.key").exists())
    }

    @Test
    fun fallbackBlobHasNoPlainText() {
        FallbackFileStore(dir).save(creds)
        val blob = dir.resolve("credentials.bin").readBytes().decodeToString()
        assertFalse("pw-Xy7-secret" in blob)
        assertFalse("anna-user" in blob)
    }

    @Test
    fun fallbackCorruptBlobIsUnavailableAndKept() {
        val s = FallbackFileStore(dir)
        s.save(creds)
        dir.resolve("credentials.bin").writeBytes(ByteArray(40) { 7 })
        assertIs<SecretResult.Unavailable>(s.load())
        assertTrue(dir.resolve("credentials.bin.bad").exists())
    }

    @Test
    fun fallbackFilesOnlyReadableByOwner() {
        if (!Files.getFileStore(dir).supportsFileAttributeView("posix")) return   // Windows uses DPAPI, not this store
        FallbackFileStore(dir).save(creds)
        for (f in listOf("credentials.bin", "credentials.key")) {
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(dir.resolve(f))))
        }
    }

    private class FakeRunner(var result: ProcessResult = ProcessResult(0, ""), var fail: Boolean = false) : (List<String>, ByteArray?) -> ProcessResult {
        val calls = mutableListOf<Pair<List<String>, ByteArray?>>()
        override fun invoke(args: List<String>, stdin: ByteArray?): ProcessResult {
            calls += args to stdin
            if (fail) throw IOException("secret-tool not found")
            return result
        }
    }

    @Test
    fun secretToolGetsSecretOnlyViaStdin() {
        val r = FakeRunner()
        LinuxSecretToolStore(r).save(creds)
        val (args, stdin) = r.calls.single()
        assertEquals(listOf("secret-tool", "store", "--label=DayWork Nextcloud", "app", "daywork", "kind", "sync"), args)
        assertTrue(args.none { "pw-Xy7-secret" in it })
        assertTrue("pw-Xy7-secret" in stdin!!.decodeToString())
    }

    @Test
    fun secretToolLookupParses() {
        val r = FakeRunner()
        val s = LinuxSecretToolStore(r)
        s.save(creds)
        val stored = r.calls.single().second!!.decodeToString()
        r.result = ProcessResult(0, stored)
        assertEquals(SecretResult.Found(creds), s.load())
        assertEquals(listOf("secret-tool", "lookup", "app", "daywork", "kind", "sync"), r.calls.last().first)
    }

    @Test
    fun secretToolNotFoundIsEmpty() {
        assertEquals(SecretResult.Empty, LinuxSecretToolStore(FakeRunner(ProcessResult(1, ""))).load())
    }

    @Test
    fun secretToolMissingIsUnavailable() {
        assertIs<SecretResult.Unavailable>(LinuxSecretToolStore(FakeRunner(fail = true)).load())
    }

    @Test
    fun secretToolGarbageIsUnavailableWithoutLeakingContent() {
        val r = LinuxSecretToolStore(FakeRunner(ProcessResult(0, "not json pw-Xy7-secret"))).load()
        val u = assertIs<SecretResult.Unavailable>(r)
        assertFalse("pw-Xy7-secret" in u.reason)
    }

    @Test
    fun secretToolSaveFailureThrows() {
        val s = LinuxSecretToolStore(FakeRunner(ProcessResult(1, "")))
        kotlin.test.assertFailsWith<SecretStoreException> { s.save(creds) }
    }

    @Test
    fun onlyTheStandardFolderUsesThePlainKeyringEntry() {
        val standard = Files.createDirectory(dir.resolve("standard"))
        val other = Files.createDirectory(dir.resolve("other"))
        assertEquals("sync", keyringEntry(standard, standard))
        assertEquals("sync", keyringEntry(dir.resolve("other/../standard"), standard))
        val entry = keyringEntry(other, standard)
        assertTrue(Regex("sync-[0-9a-f]{16}").matches(entry), entry)
        assertEquals(entry, keyringEntry(other, standard))
        assertTrue(entry != keyringEntry(dir.resolve("third"), standard))
    }

    @Test
    fun desktopSelection() {
        assertEquals(SecretStoreKind.WINDOWS_DPAPI, desktopSecretStore(dir, "Windows 11", dir) { false }.kind)
        assertEquals(SecretStoreKind.LINUX_SECRET_SERVICE, desktopSecretStore(dir, "Linux", dir) { true }.kind)
        assertEquals(SecretStoreKind.FALLBACK_FILE, desktopSecretStore(dir, "Linux", dir) { false }.kind)
    }

    /** Only the Linux store runs processes; Windows has no `sh`. */
    private fun assumeShell() = org.junit.Assume.assumeFalse(System.getProperty("os.name").startsWith("Windows"))

    @Test
    fun hangingProcessTimesOut() {
        assumeShell()
        val started = System.nanoTime()
        val r = runProcess(listOf("sh", "-c", "sleep 30"), null, timeoutMillis = 500)
        val tookMs = (System.nanoTime() - started) / 1_000_000
        assertEquals(-1, r.exitCode)
        assertTrue(tookMs < 5_000, "took $tookMs ms")
    }

    @Test
    fun processOutputIsRead() {
        assumeShell()
        assertEquals(ProcessResult(0, "hello\n"), runProcess(listOf("sh", "-c", "cat"), "hello\n".encodeToByteArray()))
    }

    private val protection = StoredProtection("päss wörd \"1\"", "gen-1")

    @Test
    fun protectionSlotIsSeparate() {
        val s = FallbackFileStore(dir)
        assertNull(s.loadProtection())
        s.save(creds)
        s.saveProtection(protection)
        assertEquals(protection, s.loadProtection())
        s.clear()
        assertEquals(SecretResult.Empty, s.load())
        assertEquals(protection, s.loadProtection())
        s.save(creds)
        s.clearProtection()
        assertNull(s.loadProtection())
        assertEquals(SecretResult.Found(creds), s.load())
        assertFalse(dir.resolve("protection.json").exists())
    }

    @Test
    fun protectionSlotIsSeparateWithDpapi() {
        org.junit.Assume.assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        val s = WindowsDpapiStore(dir)
        s.save(creds)
        s.saveProtection(protection)
        s.clear()
        assertEquals(protection, s.loadProtection())
        assertFalse("wörd" in dir.resolve("protection.bin").readBytes().decodeToString())
        s.clearProtection()
        assertNull(s.loadProtection())
    }

    @Test
    fun fallbackProtectionOnlyReadableByOwnerAndDamagedIsNull() {
        val s = FallbackFileStore(dir)
        s.saveProtection(protection)
        if (Files.getFileStore(dir).supportsFileAttributeView("posix")) {
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(dir.resolve("protection.json"))))
        }
        dir.resolve("protection.json").writeBytes("{ not json".encodeToByteArray())
        assertNull(s.loadProtection())
    }

    /** The keyring is shared by all data folders: a test folder must never see the real password. */
    @Test
    fun secretToolProtectionHasItsOwnEntryPerDataFolder() {
        for ((entry, kind) in listOf("sync" to "protection", "sync-0123456789abcdef" to "protection-0123456789abcdef")) {
            val r = FakeRunner()
            val s = LinuxSecretToolStore(r, entry)
            s.saveProtection(protection)
            val (args, stdin) = r.calls.single()
            val attributes = listOf("app", "daywork", "kind", kind)
            assertEquals(listOf("secret-tool", "store", "--label=DayWork Verschlüsselung") + attributes, args)
            assertTrue(args.none { "wörd" in it })
            r.result = ProcessResult(0, stdin!!.decodeToString())
            assertEquals(protection, s.loadProtection())
            assertEquals(listOf("secret-tool", "lookup") + attributes, r.calls.last().first)
            s.clearProtection()
            assertEquals(listOf("secret-tool", "clear") + attributes, r.calls.last().first)
        }
    }

    @Test
    fun secretToolProtectionFailures() {
        assertNull(LinuxSecretToolStore(FakeRunner(ProcessResult(1, ""))).loadProtection())
        assertNull(LinuxSecretToolStore(FakeRunner(fail = true)).loadProtection())
        assertNull(LinuxSecretToolStore(FakeRunner(ProcessResult(0, "garbage"))).loadProtection())
        kotlin.test.assertFailsWith<SecretStoreException> { LinuxSecretToolStore(FakeRunner(ProcessResult(1, ""))).saveProtection(protection) }
        kotlin.test.assertFailsWith<SecretStoreException> { LinuxSecretToolStore(FakeRunner(fail = true)).clearProtection() }
    }
}
