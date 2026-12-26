package de.daywork.core.model

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class IdsTest {
    @Test
    fun deviceIdSanitizesName() {
        val id = DeviceId.create("Pixel 8 Pro!", Random(1)).value
        assertTrue(Regex("""Pixel-8-Pro-_[0-9a-f]{4}""").matches(id), id)
    }

    @Test
    fun deviceIdTruncatesLongNames() {
        val id = DeviceId.create("a".repeat(40), Random(1)).value
        assertEquals(24, id.substringBefore('_').length)
    }

    @Test
    fun entityIdsAreUnique() {
        val uuid = Regex("""[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}""")
        val ids = List(1000) { EntityId.random().value }
        assertEquals(1000, ids.toSet().size)
        ids.forEach { assertTrue(uuid.matches(it), it) }
    }
    @Test
    fun deviceIdStartsWithLetterOrDigit() {
        assertTrue(DeviceId.create("Über-PC", Random(1)).value.first().isLetterOrDigit())
        assertTrue(DeviceId.create("(Work)", Random(1)).value.first().isLetterOrDigit())
        assertTrue(DeviceId.create("", Random(1)).value.first().isLetterOrDigit())
    }
}
