package de.daywork.app.secrets

import de.daywork.app.format.Texts
import com.sun.jna.platform.win32.Crypt32Util
import de.daywork.app.settings.SecretResult
import de.daywork.app.settings.SecretStore
import de.daywork.app.settings.SecretStoreException
import de.daywork.app.settings.SecretStoreKind
import de.daywork.app.settings.SyncCredentials
import de.daywork.app.settings.decodeProtection
import de.daywork.app.settings.encode
import de.daywork.core.sync.crypto.StoredProtection
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/** Windows: DPAPI bound to the current Windows user; blob in `<root>/credentials.dpapi`. */
class WindowsDpapiStore(private val dir: Path) : SecretStore {
    override val kind = SecretStoreKind.WINDOWS_DPAPI
    private val blob = dir.resolve("credentials.dpapi")
    private val protection = dir.resolve("protection.bin")

    override fun load(): SecretResult {
        if (!Files.exists(blob)) return SecretResult.Empty
        return try {
            val plain = Crypt32Util.cryptUnprotectData(Files.readAllBytes(blob))
            SyncCredentials.decode(plain).secretResult() ?: error("invalid content")
        } catch (e: Throwable) {
            runCatching { Files.copy(blob, dir.resolve("credentials.dpapi.bad"), StandardCopyOption.REPLACE_EXISTING) }
            SecretResult.Unavailable(Texts.credentialsUnreadableWindows)
        }
    }

    override fun save(c: SyncCredentials) {
        try {
            Files.createDirectories(dir)
            writePrivate(blob, Crypt32Util.cryptProtectData(c.encode()))
        } catch (e: Throwable) {
            throw SecretStoreException(Texts.credentialsNotEncrypted, e)
        }
    }

    override fun clear() {
        Files.deleteIfExists(blob)
    }

    override fun loadProtection(): StoredProtection? = try {
        if (Files.exists(protection)) decodeProtection(Crypt32Util.cryptUnprotectData(Files.readAllBytes(protection))) else null
    } catch (e: Throwable) {
        null
    }

    override fun saveProtection(p: StoredProtection) {
        try {
            Files.createDirectories(dir)
            writePrivate(protection, Crypt32Util.cryptProtectData(p.encode()))
        } catch (e: Throwable) {
            throw SecretStoreException(Texts.credentialsNotEncrypted, e)
        }
    }

    override fun clearProtection() {
        try {
            Files.deleteIfExists(protection)
        } catch (e: java.io.IOException) {
            throw SecretStoreException(Texts.credentialsNotSaved, e)
        }
    }
}
