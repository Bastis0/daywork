package de.daywork.core.sync.crypto

import de.daywork.core.store.Lines
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val fast = KdfParams(memoryKiB = 1024, iterations = 1)
private val salt = ByteArray(16) { it.toByte() }
private const val PATH = "devices/a/events/2026-12.jsonl"

class SyncCipherTest {
    private val key = SyncCipher.deriveKey("correct horse".toCharArray(), salt, fast)
    private val plain = "{\"a\":1}\n{\"b\":\"ü\"}\n".encodeToByteArray()
    private val sealed = SyncCipher.encrypt(key, "gen1", PATH, plain)

    @Test
    fun roundTrip() {
        assertContentEquals(plain, SyncCipher.decrypt(key, "gen1", PATH, sealed))
        val empty = SyncCipher.encrypt(key, "gen1", PATH, ByteArray(0))
        assertContentEquals(ByteArray(0), SyncCipher.decrypt(key, "gen1", PATH, empty))
    }

    @Test
    fun twoWritesDiffer() {
        assertNotEquals(sealed.toList(), SyncCipher.encrypt(key, "gen1", PATH, plain).toList())
    }

    @Test
    fun wrongKeyGivesNull() {
        val other = SyncCipher.deriveKey("battery staple".toCharArray(), salt, fast)
        assertNull(SyncCipher.decrypt(other, "gen1", PATH, sealed))
        assertNull(SyncCipher.decrypt(ByteArray(5), "gen1", PATH, sealed))
    }

    @Test
    fun otherPathGivesNull() {
        assertNull(SyncCipher.decrypt(key, "gen1", "devices/b/events/2026-12.jsonl", sealed))
    }

    @Test
    fun otherGenerationGivesNull() {
        assertNull(SyncCipher.decrypt(key, "gen2", PATH, sealed))
        // Same length, so that only the authentication can notice a rewritten header.
        val relabelled = sealed.copyOf().also { it[SyncCipher.MAGIC.length + 4] = '2'.code.toByte() }
        assertEquals("gen2", SyncCipher.generationOf(relabelled))
        assertNull(SyncCipher.decrypt(key, "gen2", PATH, relabelled))
    }

    @Test
    fun movedBoundaryBetweenGenerationAndPathGivesNull() {
        val original = SyncCipher.encrypt(key, "ab", "c", plain)
        val header = SyncCipher.MAGIC.encodeToByteArray()
        val moved = header + byteArrayOf(1, 'a'.code.toByte()) + original.copyOfRange(header.size + 3, original.size)
        assertNull(SyncCipher.decrypt(key, "a", "bc", moved))
    }

    @Test
    fun tamperedByteGivesNull() {
        for (i in sealed.indices) {
            val broken = sealed.copyOf().also { it[i] = (it[i].toInt() xor 1).toByte() }
            assertNull(SyncCipher.decrypt(key, "gen1", PATH, broken), "byte $i")
        }
    }

    @Test
    fun truncatedGivesNull() {
        for (length in 0 until sealed.size) {
            assertNull(SyncCipher.decrypt(key, "gen1", PATH, sealed.copyOf(length)), "length $length")
        }
    }

    @Test
    fun doesNotLookLikeJson() {
        val big = SyncCipher.encrypt(key, "gen1", PATH, plain.decodeToString().repeat(500).encodeToByteArray())
        assertNotEquals('{'.code.toByte(), big[0])
        assertTrue(Lines.of(big).none { Lines.isComplete(it) })
    }

    @Test
    fun generationIsReadable() {
        assertTrue(SyncCipher.isEncrypted(sealed))
        assertEquals("gen1", SyncCipher.generationOf(sealed))
        assertFalse(SyncCipher.isEncrypted(plain))
        assertNull(SyncCipher.generationOf(plain))
        assertNull(SyncCipher.generationOf(sealed.copyOf(8)))
    }

    @Test
    fun defaultParamsDeriveIn32Bytes() {
        assertEquals(KdfParams(65536, 3, 1), KdfParams())
        assertEquals(32, SyncCipher.deriveKey("correct horse".toCharArray(), salt, KdfParams()).size)
    }
}
