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
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Last resort without a system keyring: AES-256-GCM with a random key in a file next to the blob, both readable
 * only by the owner. This only keeps the password out of plain sight; the UI says so.
 */
class FallbackFileStore(private val dir: Path) : SecretStore {
    override val kind = SecretStoreKind.FALLBACK_FILE
    private val blob = dir.resolve("credentials.bin")
    private val keyFile = dir.resolve("credentials.key")
    private val protection = dir.resolve("protection.json")

    override fun load(): SecretResult {
        if (!Files.exists(blob)) return SecretResult.Empty
        return try {
            val key = Files.readAllBytes(keyFile)
            val data = Files.readAllBytes(blob)
            val plain = Gcm.decrypt(key, data)
            SyncCredentials.decode(plain).secretResult() ?: error("invalid content")
        } catch (e: Exception) {
            runCatching { Files.copy(blob, dir.resolve("credentials.bin.bad"), StandardCopyOption.REPLACE_EXISTING) }
            SecretResult.Unavailable(Texts.credentialsUnreadable)
        }
    }

    override fun save(c: SyncCredentials) {
        try {
            Files.createDirectories(dir)
            val key = if (Files.exists(keyFile)) Files.readAllBytes(keyFile) else ByteArray(32).also { SecureRandom().nextBytes(it) }
            writePrivate(keyFile, key)
            writePrivate(blob, Gcm.encrypt(key, c.encode()))
        } catch (e: Exception) {
            throw SecretStoreException(Texts.credentialsNotSaved, e)
        }
    }

    override fun clear() {
        Files.deleteIfExists(blob)
        Files.deleteIfExists(keyFile)
    }

    // Plain, owner-only: a key file next to it would add nothing, and the UI warns for this store.
    override fun loadProtection(): StoredProtection? = runCatching { decodeProtection(Files.readAllBytes(protection)) }.getOrNull()

    override fun saveProtection(p: StoredProtection) {
        try {
            Files.createDirectories(dir)
            writePrivate(protection, p.encode())
        } catch (e: Exception) {
            throw SecretStoreException(Texts.credentialsNotSaved, e)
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

/** Writes [bytes] atomically to a file that only the owner may read (POSIX); on Windows the ACL of the folder applies. */
internal fun writePrivate(target: Path, bytes: ByteArray) {
    val tmp = target.resolveSibling(target.fileName.toString() + ".tmp")
    Files.deleteIfExists(tmp)
    val posix = runCatching { Files.getFileStore(target.parent).supportsFileAttributeView("posix") }.getOrDefault(false)
    if (posix) Files.createFile(tmp, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
    else Files.createFile(tmp)
    Files.write(tmp, bytes)
    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
}

/** AES-GCM with a random 12-byte IV in front of the ciphertext. */
internal object Gcm {
    fun encrypt(key: ByteArray, plain: ByteArray): ByteArray {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        return iv + c.doFinal(plain)
    }

    fun decrypt(key: ByteArray, data: ByteArray): ByteArray {
        require(data.size > 12 + 16) { "too short" }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, data, 0, 12))
        return c.doFinal(data, 12, data.size - 12)
    }
}
