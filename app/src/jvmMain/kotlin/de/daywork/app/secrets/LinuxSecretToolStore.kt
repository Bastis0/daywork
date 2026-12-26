package de.daywork.app.secrets

import de.daywork.app.format.Texts
import de.daywork.app.settings.SecretResult
import de.daywork.app.settings.SecretStore
import de.daywork.app.settings.SecretStoreException
import de.daywork.app.settings.SecretStoreKind
import de.daywork.app.settings.SyncCredentials
import de.daywork.app.settings.decodeProtection
import de.daywork.app.settings.encode
import de.daywork.core.sync.crypto.StoredProtection
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

data class ProcessResult(val exitCode: Int, val stdout: String)

/**
 * Runs a program; [stdin] is written to its input (secrets never go into the arguments). A program that does not
 * finish within [timeoutMillis] (e.g. a hanging keyring) is killed and reported with exit code -1.
 */
fun runProcess(args: List<String>, stdin: ByteArray?, timeoutMillis: Long = 15_000): ProcessResult {
    val p = ProcessBuilder(args).redirectError(ProcessBuilder.Redirect.DISCARD).start()
    val output = CompletableFuture.supplyAsync { p.inputStream.readBytes() }
    try {
        p.outputStream.use { out -> if (stdin != null) out.write(stdin) }
    } catch (e: java.io.IOException) {
        // the program closed its input early; its exit code tells the rest
    }
    if (!p.waitFor(timeoutMillis, TimeUnit.MILLISECONDS)) {
        p.destroyForcibly()
        return ProcessResult(-1, "")
    }
    val out = runCatching { output.get(2, TimeUnit.SECONDS).decodeToString() }.getOrDefault("")
    return ProcessResult(p.exitValue(), out)
}

fun hasSecretTool(): Boolean =
    System.getenv("PATH").orEmpty().split(File.pathSeparator).any { File(it, "secret-tool").canExecute() }

/** Linux Secret Service (KWallet, GNOME Keyring) through `secret-tool` from libsecret. */
class LinuxSecretToolStore(
    private val runner: (List<String>, ByteArray?) -> ProcessResult = ::runProcess,
    private val entry: String = "sync",
) : SecretStore {
    override val kind: SecretStoreKind get() = SecretStoreKind.LINUX_SECRET_SERVICE
    private val attributes get() = listOf("app", "daywork", "kind", entry)
    /** Per data folder like [entry]: a test folder must never see the real password. */
    private val protectionAttributes get() = listOf("app", "daywork", "kind", entry.replaceFirst("sync", "protection"))

    override fun load(): SecretResult {
        val r = try {
            runner(listOf("secret-tool", "lookup") + attributes, null)
        } catch (e: Exception) {
            return SecretResult.Unavailable(Texts.secretToolMissing)
        }
        if (r.exitCode == 1 && r.stdout.isBlank()) return SecretResult.Empty
        if (r.exitCode == -1) return SecretResult.Unavailable(Texts.keyringSilent(null))
        if (r.exitCode != 0) return SecretResult.Unavailable(Texts.keyringSilent(r.exitCode))
        return SyncCredentials.decode(r.stdout.encodeToByteArray()).secretResult()
            ?: SecretResult.Unavailable(Texts.keyringDamaged)
    }

    override fun save(c: SyncCredentials) = store("DayWork Nextcloud", attributes, c.encode())

    private fun store(label: String, attributes: List<String>, secret: ByteArray) {
        val r = try {
            runner(listOf("secret-tool", "store", "--label=$label") + attributes, secret)
        } catch (e: Exception) {
            throw SecretStoreException(Texts.secretToolMissing, e)
        }
        if (r.exitCode != 0) throw SecretStoreException(Texts.keyringSaveFailed(r.exitCode))
    }

    override fun clear() = remove(attributes)

    override fun loadProtection(): StoredProtection? {
        val r = runCatching { runner(listOf("secret-tool", "lookup") + protectionAttributes, null) }.getOrNull() ?: return null
        return if (r.exitCode == 0) decodeProtection(r.stdout.encodeToByteArray()) else null
    }

    override fun saveProtection(p: StoredProtection) = store(Texts.keyringProtectionLabel, protectionAttributes, p.encode())

    override fun clearProtection() = remove(protectionAttributes)

    private fun remove(attributes: List<String>) {
        try {
            runner(listOf("secret-tool", "clear") + attributes, null)
        } catch (e: Exception) {
            throw SecretStoreException(Texts.secretToolMissing, e)
        }
    }
}
