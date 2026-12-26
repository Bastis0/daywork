package de.daywork.core.sync.crypto

import java.security.SecureRandom
import java.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Content of `encryption.json` in the share root: plain text, without the password. Anyone who can write to the share
 * can change it, so an "off" marker is only followed if [offProof] verifies (see [Markers.offIsGenuine]).
 */
@Serializable
data class EncryptionMarker(
    val version: Int = 1,
    val enabled: Boolean,
    val generation: String,
    val salt: String,
    val kdf: KdfParams,
    /** A fixed text encrypted under this generation's key; tells whether a password is right. */
    val check: String? = null,
    /** Only when off: `off:<generation>` encrypted under the previous generation and key. */
    val offProof: String? = null,
)

object Markers {
    const val PATH = "encryption.json"
    private const val VERSION = 1
    private const val CHECK_TEXT = "DayWork"
    private const val SALT_BYTES = 16
    private const val GENERATION_BYTES = 16

    // Upper bounds for a marker from the share: a planted one must not exhaust memory or hang the device.
    private const val MAX_MEMORY_KIB = 256 * 1024
    private const val MAX_ITERATIONS = 10
    private const val MAX_PARALLELISM = 4

    // encodeDefaults: the parameters must be written down, or raising the defaults would break existing markers.
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
    private val random = SecureRandom()

    /** A new marker with a new generation and salt, and the key derived for it. */
    fun create(password: CharArray, kdf: KdfParams = KdfParams()): Pair<EncryptionMarker, ByteArray> {
        val salt = randomBytes(SALT_BYTES)
        val generation = newGeneration()
        val key = SyncCipher.deriveKey(password, salt, kdf)
        val check = seal(key, generation, CHECK_TEXT)
        return EncryptionMarker(VERSION, true, generation, base64(salt), kdf, check) to key
    }

    /** The key, or null if the password is wrong or the marker has nothing to check it against. */
    fun unlock(m: EncryptionMarker, password: CharArray): ByteArray? = try {
        if (!m.enabled || m.check == null) return null
        val key = SyncCipher.deriveKey(password, Base64.getDecoder().decode(m.salt), m.kdf)
        key.takeIf { open(it, m.generation, m.check) == CHECK_TEXT }
    } catch (e: Exception) {
        null // Not Errors: running out of memory must not look like a wrong password.
    }

    fun switchOff(current: EncryptionMarker, key: ByteArray): EncryptionMarker {
        val generation = newGeneration()
        return current.copy(
            enabled = false,
            generation = generation,
            check = null,
            offProof = seal(key, current.generation, offText(generation)),
        )
    }

    /** True if [off] was written by someone who had the key of [previousGeneration]. */
    fun offIsGenuine(off: EncryptionMarker, previousKey: ByteArray, previousGeneration: String): Boolean =
        !off.enabled && off.offProof != null &&
            open(previousKey, previousGeneration, off.offProof) == offText(off.generation)

    /** Null for anything that is not a usable marker of a known version. */
    fun parse(bytes: ByteArray): EncryptionMarker? = runCatching {
        json.decodeFromString<EncryptionMarker>(bytes.decodeToString()).takeIf { m ->
            m.version == VERSION &&
                m.generation.encodeToByteArray().size in 1..64 &&
                Base64.getDecoder().decode(m.salt).size in 8..64 &&
                m.kdf.iterations in 1..MAX_ITERATIONS &&
                m.kdf.parallelism in 1..MAX_PARALLELISM &&
                m.kdf.memoryKiB in 8 * m.kdf.parallelism..MAX_MEMORY_KIB &&
                (!m.enabled || m.check != null)
        }
    }.getOrNull()

    fun encode(m: EncryptionMarker): ByteArray = json.encodeToString(EncryptionMarker.serializer(), m).encodeToByteArray()

    private fun offText(generation: String) = "off:$generation"

    private fun seal(key: ByteArray, generation: String, text: String): String =
        base64(SyncCipher.encrypt(key, generation, PATH, text.encodeToByteArray()))

    private fun open(key: ByteArray, generation: String, sealed: String): String? = try {
        SyncCipher.decrypt(key, generation, PATH, Base64.getDecoder().decode(sealed))?.decodeToString()
    } catch (e: IllegalArgumentException) {
        null // not Base64
    }

    private fun newGeneration(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes(GENERATION_BYTES))

    private fun base64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    private fun randomBytes(size: Int) = ByteArray(size).also(random::nextBytes)
}
