package de.daywork.core.export

import java.io.ByteArrayOutputStream
import java.nio.CharBuffer
import java.security.SecureRandom
import java.util.Calendar
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import org.bouncycastle.crypto.digests.SHA1Digest
import org.bouncycastle.crypto.generators.PKCS5S2ParametersGenerator
import org.bouncycastle.crypto.params.KeyParameter

actual fun protectedZip(entryName: String, content: ByteArray, password: CharArray): ByteArray =
    AesZip.write(entryName, content, password)

/**
 * A ZIP with one stored entry in WinZip AES format (AE-2, AES-256), which 7-Zip and most archivers open.
 * The format fixes PBKDF2-HMAC-SHA1 with 1000 iterations, so the protection is only as good as the password.
 */
object AesZip {
    private const val AES_METHOD = 99
    private const val VERSION = 51
    private const val FLAGS = 0x0801 // encrypted, UTF-8 name
    private const val SALT = 16
    private const val KEY = 32
    private const val VERIFIER = 2
    private const val AUTH = 10

    fun write(entryName: String, content: ByteArray, password: CharArray): ByteArray {
        // 7-Zip and others on Windows read ZIP passwords in the local code page: only ASCII opens everywhere.
        require(password.all { it in ' '..'~' }) { "password must be printable ASCII" }
        val salt = ByteArray(SALT).also { SecureRandom().nextBytes(it) }
        val keys = deriveKeys(password, salt) // AES key, HMAC key, password verifier
        val data = try {
            val encrypted = ctr(keys, content)
            val mac = Mac.getInstance("HmacSHA1").apply { init(SecretKeySpec(keys, KEY, KEY, "HmacSHA1")) }
            salt + keys.copyOfRange(2 * KEY, 2 * KEY + VERIFIER) + encrypted + mac.doFinal(encrypted).copyOf(AUTH)
        } finally {
            keys.fill(0)
        }

        val name = entryName.encodeToByteArray()
        // Extra field 0x9901: vendor version 2 (AE-2), vendor "AE", strength 3 (256 bit), real method 0 (stored).
        val extra = Le().u16(0x9901).u16(7).u16(2).u8('A'.code).u8('E'.code).u8(3).u16(0).bytes()
        val (time, date) = dosNow()
        // The fields that local and central header share. CRC is 0 in AE-2: the auth code protects the data.
        val common = Le().u16(VERSION).u16(FLAGS).u16(AES_METHOD).u16(time).u16(date)
            .u32(0).u32(data.size).u32(content.size).u16(name.size).u16(extra.size).bytes()
        val local = Le().u32(0x04034b50).put(common).put(name).put(extra).put(data).bytes()
        // Comment length, disk, internal and external attributes, offset of the local header: all 0.
        val central = Le().u32(0x02014b50).u16(VERSION).put(common).u16(0).u16(0).u16(0).u32(0).u32(0).put(name).put(extra).bytes()
        val end = Le().u32(0x06054b50).u16(0).u16(0).u16(1).u16(1).u32(central.size).u32(local.size).u16(0).bytes()
        return local + central + end
    }

    private fun deriveKeys(password: CharArray, salt: ByteArray): ByteArray {
        val encoded = Charsets.UTF_8.encode(CharBuffer.wrap(password))
        val bytes = ByteArray(encoded.remaining()).also { encoded.duplicate().get(it) }
        try {
            val generator = PKCS5S2ParametersGenerator(SHA1Digest()).apply { init(bytes, salt, 1000) }
            return (generator.generateDerivedMacParameters((2 * KEY + VERIFIER) * 8) as KeyParameter).key
        } finally {
            bytes.fill(0)
            if (encoded.hasArray()) encoded.array().fill(0)
        }
    }

    /** AES-CTR as WinZip defines it: the counter is little-endian and starts at 1, unlike JCE's "AES/CTR". */
    private fun ctr(keys: ByteArray, content: ByteArray): ByteArray {
        val aes = Cipher.getInstance("AES/ECB/NoPadding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(keys, 0, KEY, "AES")) }
        val counters = ByteArray((content.size + 15) / 16 * 16)
        for (block in 0 until counters.size / 16) {
            val n = block + 1
            for (i in 0 until 4) counters[block * 16 + i] = (n ushr (8 * i)).toByte()
        }
        val stream = aes.doFinal(counters)
        return ByteArray(content.size) { (content[it].toInt() xor stream[it].toInt()).toByte() }
    }

    /** MS-DOS time and date of now. */
    private fun dosNow(): Pair<Int, Int> = Calendar.getInstance().run {
        val time = (get(Calendar.HOUR_OF_DAY) shl 11) or (get(Calendar.MINUTE) shl 5) or (get(Calendar.SECOND) / 2)
        val date = ((get(Calendar.YEAR) - 1980) shl 9) or ((get(Calendar.MONTH) + 1) shl 5) or get(Calendar.DAY_OF_MONTH)
        time to date
    }

    /** Little-endian record builder. */
    private class Le {
        private val out = ByteArrayOutputStream()
        fun u8(v: Int) = apply { out.write(v) }
        fun u16(v: Int) = u8(v).u8(v ushr 8)
        fun u32(v: Int) = u16(v).u16(v ushr 16)
        fun put(b: ByteArray) = apply { out.write(b) }
        fun bytes(): ByteArray = out.toByteArray()
    }
}
