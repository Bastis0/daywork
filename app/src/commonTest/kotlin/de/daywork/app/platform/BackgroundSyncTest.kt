package de.daywork.app.platform

import de.daywork.app.settings.SyncInterval
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BackgroundSyncTest {
    @Test
    fun presetsMapOneToOne() {
        for (m in SyncInterval.PRESETS) assertEquals(m, backgroundPeriodMinutes(SyncInterval.Preset(m), configured = true))
    }

    @Test
    fun customBelowFifteenBecomesFifteen() {
        assertEquals(15, backgroundPeriodMinutes(SyncInterval.Custom(5), true))
        assertEquals(270, backgroundPeriodMinutes(SyncInterval.Custom(270), true))
    }

    @Test
    fun offOrNotConfiguredCancels() {
        assertNull(backgroundPeriodMinutes(SyncInterval.Off, true))
        assertNull(backgroundPeriodMinutes(SyncInterval.DEFAULT, false))
    }
}
