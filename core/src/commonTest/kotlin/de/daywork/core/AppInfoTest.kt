package de.daywork.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AppInfoTest {
    @Test
    fun nameIsDayWork() {
        assertEquals("DayWork", AppInfo.NAME)
    }

    @Test
    fun versionIsSemver() {
        assertTrue(Regex("""\d+\.\d+\.\d+""").matches(AppInfo.version), "version was ${AppInfo.version}")
    }
}
