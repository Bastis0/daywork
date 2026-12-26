package de.daywork.core.sync.crypto

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val fast = KdfParams(memoryKiB = 1024, iterations = 1)

class EncryptionMarkerTest {
    private val password = "correct horse"
    private val created = Markers.create(password.toCharArray(), fast)
    private val marker = created.first
    private val key = created.second

    @Test
    fun createThenUnlock() {
        assertTrue(marker.enabled)
        assertContentEquals(key, Markers.unlock(marker, password.toCharArray()))
        assertNotEquals(marker.generation, Markers.create(password.toCharArray(), fast).first.generation)
    }

    @Test
    fun wrongPasswordDoesNotUnlock() {
        assertNull(Markers.unlock(marker, "battery staple".toCharArray()))
        assertNull(Markers.unlock(marker.copy(check = null), password.toCharArray()))
        assertNull(Markers.unlock(marker.copy(check = "not base64 !"), password.toCharArray()))
        assertNull(Markers.unlock(Markers.switchOff(marker, key), password.toCharArray()))
    }

    @Test
    fun composedAndDecomposedPasswordsAreTheSame() {
        val composed = "p\u00e4sswort"
        val decomposed = "pa\u0308sswort"
        val (first, firstKey) = Markers.create(composed.toCharArray(), fast)
        assertContentEquals(firstKey, Markers.unlock(first, decomposed.toCharArray()))
        val (second, secondKey) = Markers.create(decomposed.toCharArray(), fast)
        assertContentEquals(secondKey, Markers.unlock(second, composed.toCharArray()))
    }

    @Test
    fun outOfMemoryIsNotReportedAsWrongPassword() {
        // 16 GiB, the most Bouncy Castle accepts: far beyond the test JVM's heap.
        val huge = marker.copy(kdf = fast.copy(memoryKiB = 16 * 1024 * 1024))
        assertFailsWith<OutOfMemoryError> { Markers.unlock(huge, password.toCharArray()) }
    }

    @Test
    fun switchOffProofVerifies() {
        val off = Markers.switchOff(marker, key)
        assertFalse(off.enabled)
        assertNull(off.check)
        assertNotEquals(marker.generation, off.generation)
        val read = assertNotNull(Markers.parse(Markers.encode(off)))
        assertTrue(Markers.offIsGenuine(read, key, marker.generation))
    }

    @Test
    fun forgedOffIsRejected() {
        val (_, otherKey) = Markers.create("battery staple".toCharArray(), fast)
        val forged = Markers.switchOff(marker, otherKey)
        assertFalse(Markers.offIsGenuine(forged, key, marker.generation))

        val genuine = Markers.switchOff(marker, key)
        assertFalse(Markers.offIsGenuine(genuine.copy(generation = "other"), key, marker.generation))
        assertFalse(Markers.offIsGenuine(genuine.copy(offProof = null), key, marker.generation))
        assertFalse(Markers.offIsGenuine(genuine.copy(offProof = marker.check), key, marker.generation))
        assertFalse(Markers.offIsGenuine(genuine.copy(enabled = true), key, marker.generation))
        assertFalse(Markers.offIsGenuine(genuine, key, "other"))
    }

    @Test
    fun encodeWritesEveryParameterEvenWhenDefault() {
        val json = Markers.encode(Markers.create(password.toCharArray()).first).decodeToString()
        for (field in listOf("\"version\":1", "\"memoryKiB\":65536", "\"iterations\":3", "\"parallelism\":1")) {
            assertTrue(field in json, field)
        }
    }

    @Test
    fun encodeThenParse() {
        assertEquals(marker, Markers.parse(Markers.encode(marker)))
    }

    @Test
    fun garbageDoesNotParse() {
        assertNull(Markers.parse("{".toByteArray()))
        assertNull(Markers.parse("{}".toByteArray()))
        assertNull(Markers.parse(Random(1).nextBytes(200)))
    }

    @Test
    fun unusableMarkersDoNotParse() {
        fun parsed(m: EncryptionMarker) = Markers.parse(Markers.encode(m))
        assertNull(parsed(marker.copy(version = 2)))
        assertNull(parsed(marker.copy(generation = "")))
        assertNull(parsed(marker.copy(generation = "g".repeat(300))))
        assertNull(parsed(marker.copy(salt = "not base64 !")))
        assertNull(parsed(marker.copy(salt = "")))
        assertNull(parsed(marker.copy(check = null)))
        // A planted marker must not make a phone run out of memory or hang.
        assertNull(parsed(marker.copy(kdf = fast.copy(memoryKiB = Int.MAX_VALUE))))
        assertNull(parsed(marker.copy(kdf = fast.copy(memoryKiB = 0))))
        assertNull(parsed(marker.copy(kdf = fast.copy(iterations = 1000))))
        assertNull(parsed(marker.copy(kdf = fast.copy(iterations = 0))))
        assertNull(parsed(marker.copy(kdf = fast.copy(parallelism = 0))))
        assertNull(parsed(marker.copy(kdf = fast.copy(parallelism = 100))))
    }

    @Test
    fun markerHoldsNoPassword() {
        assertFalse(password in Markers.encode(marker).decodeToString())
        assertFalse(password in Markers.encode(Markers.switchOff(marker, key)).decodeToString())
    }
}
