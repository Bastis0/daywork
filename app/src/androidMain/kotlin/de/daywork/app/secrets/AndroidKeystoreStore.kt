package de.daywork.app.secrets

import de.daywork.app.format.Texts
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import de.daywork.app.settings.SecretResult
import de.daywork.app.settings.SecretStore
import de.daywork.app.settings.SecretStoreException
import de.daywork.app.settings.SecretStoreKind
import de.daywork.app.settings.SyncCredentials
import de.daywork.app.settings.decodeProtection
import de.daywork.app.settings.encode
import de.daywork.core.sync.crypto.StoredProtection
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** AES-GCM key in the Android Keystore (never leaves it); blob = IV + ciphertext in `credentials.bin` and `protection.bin`. */
class AndroidKeystoreStore(private val dir: File) : SecretStore {
    override val kind = SecretStoreKind.ANDROID_KEYSTORE
    private val blob = File(dir, "credentials.bin")
    private val protection = File(dir, "protection.bin")
    private val alias = "daywork-sync"

    private fun key(create: Boolean): SecretKey? {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        if (!create) return null
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    override fun load(): SecretResult {
        if (!blob.exists()) return SecretResult.Empty
        return try {
            SyncCredentials.decode(decrypt(blob)).secretResult() ?: error("invalid content")
        } catch (e: Exception) {
            runCatching { blob.copyTo(File(dir, "credentials.bin.bad"), overwrite = true) }
            SecretResult.Unavailable(Texts.credentialsUnreadableAndroid)
        }
    }

    private fun decrypt(file: File): ByteArray {
        val data = file.readBytes()
        require(data.size > 12 + 16)
        val k = key(create = false) ?: error("key lost")
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, data, 0, 12))
        return c.doFinal(data, 12, data.size - 12)
    }

    override fun save(c: SyncCredentials) = write(blob, c.encode())

    private fun write(target: File, plain: ByteArray) {
        try {
            dir.mkdirs()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key(create = true))
            val out = cipher.iv + cipher.doFinal(plain)
            val tmp = File(dir, "${target.name}.tmp")
            tmp.writeBytes(out)
            if (!tmp.renameTo(target)) error("rename failed")
        } catch (e: Exception) {
            throw SecretStoreException(Texts.credentialsNotEncrypted, e)
        }
    }

    override fun clear() {
        blob.delete()
    }

    override fun loadProtection(): StoredProtection? =
        if (protection.exists()) runCatching { decodeProtection(decrypt(protection)) }.getOrNull() else null

    override fun saveProtection(p: StoredProtection) = write(protection, p.encode())

    override fun clearProtection() {
        if (!protection.delete() && protection.exists()) throw SecretStoreException(Texts.credentialsNotSaved)
    }
}
