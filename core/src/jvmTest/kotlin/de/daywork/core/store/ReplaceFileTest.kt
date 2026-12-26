package de.daywork.core.store

import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ReplaceFileTest {
    @Test
    fun retriesThenSucceeds() {
        var n = 0
        assertEquals("ok", retrying(5, 1) { if (++n < 4) throw IOException("held by a virus scanner") else "ok" })
        assertEquals(4, n)
    }

    @Test
    fun givesUpAfterLastAttempt() {
        var n = 0
        assertFailsWith<IOException> { retrying(3, 1) { n++; throw IOException("no") } }
        assertEquals(3, n)
    }

    @Test
    fun otherErrorsAreNotRetried() {
        var n = 0
        assertFailsWith<IllegalStateException> { retrying(3, 1) { n++; error("bug") } }
        assertEquals(1, n)
    }
}
