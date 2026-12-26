package de.daywork.app.state

import de.daywork.app.settings.SyncInterval
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

class SyncSchedulerTest {
    private val min = 60_000L

    private class Counter(val takesMillis: Long = 0, val failFirst: Boolean = false) {
        var calls = 0
        suspend fun run() {
            calls++
            if (takesMillis > 0) delay(takesMillis)
            if (failFirst && calls == 1) error("boom")
        }
    }

    private fun TestScope.scheduler(c: Counter) =
        SyncScheduler(backgroundScope, { c.run() }, testScheduler.timeSource)

    @Test
    fun defaultRunsEvery30Minutes() = runTest {
        val c = Counter()
        scheduler(c).configure(SyncInterval.DEFAULT, enabled = true)
        runCurrent()
        assertEquals(1, c.calls)
        advanceTimeBy(60 * min + 1000); runCurrent()
        assertEquals(3, c.calls)
    }

    @Test
    fun customIntervalIsUsed() = runTest {
        val c = Counter()
        scheduler(c).configure(SyncInterval.Custom(270), enabled = true)
        advanceTimeBy(270 * min + 1000); runCurrent()
        assertEquals(2, c.calls)
    }

    @Test
    fun offNeverRunsAutomaticallyButSyncNowWorks() = runTest {
        val c = Counter()
        val s = scheduler(c)
        s.configure(SyncInterval.Off, enabled = true)
        advanceTimeBy(600 * min); runCurrent()
        assertEquals(0, c.calls)
        s.syncNow(); runCurrent()
        assertEquals(1, c.calls)
    }

    @Test
    fun disabledNeverRuns() = runTest {
        val c = Counter()
        val s = scheduler(c)
        s.configure(SyncInterval.DEFAULT, enabled = false)
        s.syncNow()
        advanceTimeBy(120 * min); runCurrent()
        assertEquals(0, c.calls)
    }

    @Test
    fun changingIntervalRestartsTimer() = runTest {
        val c = Counter()
        val s = scheduler(c)
        s.configure(SyncInterval.Preset(15), enabled = true)
        advanceTimeBy(10 * min); runCurrent()
        assertEquals(1, c.calls)
        s.configure(SyncInterval.Preset(60), enabled = true)
        runCurrent()
        assertEquals(2, c.calls)   // a new configuration syncs right away
        advanceTimeBy(59 * min); runCurrent()
        assertEquals(2, c.calls)
        advanceTimeBy(2 * min); runCurrent()
        assertEquals(3, c.calls)
    }

    @Test
    fun syncNowDuringRunCoalesces() = runTest {
        val c = Counter(takesMillis = 5000)
        val s = scheduler(c)
        s.configure(SyncInterval.Off, enabled = true)
        s.syncNow(); runCurrent()
        assertTrue(s.running.value)
        s.syncNow(); s.syncNow(); s.syncNow()
        advanceTimeBy(20_000); runCurrent()
        assertEquals(2, c.calls)
        assertEquals(false, s.running.value)
    }

    @Test
    fun failureDoesNotStopLoop() = runTest {
        val c = Counter(failFirst = true)
        scheduler(c).configure(SyncInterval.DEFAULT, enabled = true)
        advanceTimeBy(30 * min + 1000); runCurrent()
        assertEquals(2, c.calls)
    }

    @Test
    fun resumeSyncsOnlyWhenIntervalPassed() = runTest {
        val c = Counter()
        val s = scheduler(c)
        s.configure(SyncInterval.Preset(60), enabled = true)
        runCurrent()
        advanceTimeBy(10 * min); s.onResume(); runCurrent()
        assertEquals(1, c.calls)
        advanceTimeBy(45 * min); runCurrent()
        // still before the 60-min tick, but resume after > interval since the last run? no: 55 min
        s.onResume(); runCurrent()
        assertEquals(1, c.calls)
        s.configure(SyncInterval.Off, enabled = true)
        advanceTimeBy(300 * min); s.onResume(); runCurrent()
        assertEquals(1, c.calls)
    }
}
