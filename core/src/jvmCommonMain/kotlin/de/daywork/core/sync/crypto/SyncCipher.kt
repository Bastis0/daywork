package de.daywork.core.sync.crypto

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.security.SecureRandom
import java.text.Normalizer
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.Serializable
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters

/** Argon2id cost; stored in the marker so that it can be raised later. */
@Serializable
data class KdfParams(val memoryKiB: Int = 65536, val iterations: Int = 3, val parallelism: Int = 1)

/**
 * AES-256-GCM encryption of one file on the sync target. Layout:
 *
 * | bytes | content                                  |
 * |-------|------------------------------------------|
 * | 6     | ASCII `DWENC1`                           |
 * | 1     | length n of the generation (1..255)      |
 * | n     | key generation, UTF-8                    |
 * | 12    | nonce, random for every write            |
 * | rest  | ciphertext followed by the 16-byte tag   |
 *
 * Authenticated additionally: the header as written (magic, length byte, generation), then the length of the file's
 * path (4 bytes, big endian) and the path (UTF-8). So a file copied to another place on the share does not decrypt, and
 * no two generation/path pairs authenticate the same bytes.
 */
object SyncCipher {
    const val MAGIC = "DWENC1"
    private const val KEY_BYTES = 32
    private const val NONCE_BYTES = 12
    private const val TAG_BITS = 128
    private val magic = MAGIC.encodeToByteArray()
    private val random = SecureRandom()

    /** The password counts in Unicode NFC, so that the way a keyboard composes "ä" does not change the key. */
    fun deriveKey(password: CharArray, salt: ByteArray, p: KdfParams): ByteArray {
        val generator = Argon2BytesGenerator()
        generator.init(
            Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                .withMemoryAsKB(p.memoryKiB)
                .withIterations(p.iterations)
                .withParallelism(p.parallelism)
                .withSalt(salt)
                .build(),
        )
        val typed = CharBuffer.wrap(password)
        // Only copy the password into a String (which cannot be wiped) if it actually needs normalising.
        val normalised = if (Normalizer.isNormalized(typed, Normalizer.Form.NFC)) {
            typed
        } else {
            CharBuffer.wrap(Normalizer.normalize(typed, Normalizer.Form.NFC))
        }
        val encoded = Charsets.UTF_8.encode(normalised)
        val bytes = ByteArray(encoded.remaining()).also { encoded.get(it) }
        return ByteArray(KEY_BYTES).also {
            generator.generateBytes(bytes, it)
            bytes.fill(0)
            if (encoded.hasArray()) encoded.array().fill(0)
        }
    }

    fun encrypt(key: ByteArray, generation: String, path: String, plain: ByteArray): ByteArray {
        val gen = generation.encodeToByteArray()
        require(gen.size in 1..255) { "generation length out of range" }
        require(key.size == KEY_BYTES) { "wrong key length" }
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val sealed = gcm(Cipher.ENCRYPT_MODE, key, nonce, gen, path).doFinal(plain)
        return magic + gen.size.toByte() + gen + nonce + sealed
    }

    /** The plain content, or null if [data] is not this file's content under this key and generation. */
    fun decrypt(key: ByteArray, generation: String, path: String, data: ByteArray): ByteArray? = try {
        if (key.size != KEY_BYTES || generationOf(data) != generation) return null
        val gen = generation.encodeToByteArray()
        val start = magic.size + 1 + gen.size
        val nonce = data.copyOfRange(start, start + NONCE_BYTES)
        gcm(Cipher.DECRYPT_MODE, key, nonce, gen, path)
            .doFinal(data, start + NONCE_BYTES, data.size - start - NONCE_BYTES)
    } catch (e: Exception) {
        null // Errors such as OutOfMemoryError propagate: they say nothing about key or data.
    }

    fun isEncrypted(data: ByteArray): Boolean = data.size >= magic.size && magic.indices.all { data[it] == magic[it] }

    fun generationOf(data: ByteArray): String? {
        if (!isEncrypted(data) || data.size <= magic.size) return null
        val start = magic.size + 1
        val length = data[magic.size].toInt() and 0xFF
        if (length == 0 || data.size < start + length) return null
        return data.decodeToString(start, start + length)
    }

    private fun gcm(mode: Int, key: ByteArray, nonce: ByteArray, generation: ByteArray, path: String): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
            val name = path.encodeToByteArray()
            updateAAD(magic + generation.size.toByte() + generation)
            updateAAD(ByteBuffer.allocate(Int.SIZE_BYTES).putInt(name.size).array() + name)
        }
}
