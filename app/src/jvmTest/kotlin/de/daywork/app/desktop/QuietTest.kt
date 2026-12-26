package de.daywork.app.desktop

import de.daywork.app.desktop.quiet.NoQuietMode
import de.daywork.app.desktop.quiet.QuietController
import de.daywork.app.desktop.quiet.QuietMode
import de.daywork.app.desktop.quiet.QuietSupport
import androidx.compose.ui.test.performClick
import kotlin.test.Test
import kotlin.test.assertEquals

class QuietTest {
    private class Fake(override val support: QuietSupport = QuietSupport.FULL) : QuietMode {
        val calls = mutableListOf<String>()
        var fail = false
        override fun on() { calls += "on"; if (fail) error("no") }
        override fun off() { calls += "off"; if (fail) error("no") }
        override fun close() { calls += "close" }
    }

    private val mode = Fake()
    private var failures = 0
    private val c = QuietController(mode) { failures++ }

    @Test
    fun onlyWhileMiniAndRunning() {
        c.update(false, false, true); c.update(false, true, true); c.update(true, false, true)
        assertEquals(emptyList(), mode.calls)
        c.update(true, true, true)
        assertEquals(listOf("on"), mode.calls)
        c.update(false, false, true)
        assertEquals(listOf("on", "off"), mode.calls)
    }

    @Test
    fun pauseReleasesAndResumeTakesAgain() {
        c.update(true, true, true); c.update(true, false, true); c.update(true, true, true)
        assertEquals(listOf("on", "off", "on"), mode.calls)
    }

    @Test
    fun switchedOffInSettingsReleasesAtOnce() {
        c.update(true, true, true); c.update(true, true, false)
        assertEquals(listOf("on", "off"), mode.calls)
        c.update(true, true, false)
        assertEquals(listOf("on", "off"), mode.calls)
    }

    @Test
    fun updateIsIdempotent() {
        repeat(3) { c.update(true, true, true) }
        assertEquals(listOf("on"), mode.calls)
    }

    @Test
    fun quitReleases() {
        c.update(true, true, true)
        c.close(); c.close()
        assertEquals(listOf("on", "off", "close"), mode.calls)
        c.update(true, true, true)
        assertEquals(listOf("on", "off", "close"), mode.calls)
    }

    @Test
    fun failureIsShownOnce() {
        mode.fail = true
        c.update(true, true, true); c.update(true, false, true); c.update(true, true, true)
        assertEquals(1, failures)
        c.close()
    }

    @Test
    fun missingSupportDoesNothing() {
        val f = Fake(QuietSupport.NONE)
        QuietController(f).update(true, true, true)
        assertEquals(emptyList(), f.calls)
        assertEquals(QuietSupport.NONE, NoQuietMode.support)
    }

    /** Windows: never switched by us, only a button that leads to the system's page. */
    @Test
    fun manualModeIsNeverSwitched() {
        val f = Fake(QuietSupport.MANUAL)
        val m = QuietController(f)
        m.update(true, true, true); m.update(true, false, true)
        assertEquals(emptyList(), f.calls)
        assertEquals(QuietSupport.MANUAL, de.daywork.app.desktop.quiet.WindowsQuietMode.support)
        assertEquals("ms-settings:quiethours", de.daywork.app.desktop.quiet.WindowsQuietMode.PAGE)
    }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test
    fun bellButtonIsLabelledAndWorks() = androidx.compose.ui.test.runComposeUiTest {
        var clicks = 0
        setContent { de.daywork.app.ui.theme.DayWorkTheme(dark = true) { QuietButton { clicks++ } } }
        onNode(androidx.compose.ui.test.hasContentDescription("„Nicht stören“ in Windows einstellen")).performClick()
        assertEquals(1, clicks)
    }

    /** Switches the real desktop for a moment: only with DAYWORK_QUIET_TEST. */
    @Test
    fun realPlasma() {
        if (System.getenv("DAYWORK_QUIET_TEST") == null) return
        fun inhibited() = ProcessBuilder("gdbus", "call", "--session", "--dest", "org.freedesktop.Notifications", "--object-path", "/org/freedesktop/Notifications",
            "--method", "org.freedesktop.DBus.Properties.Get", "org.freedesktop.Notifications", "Inhibited").start().inputStream.reader().readText().trim()
        val before = inhibited()
        val m = de.daywork.app.desktop.quiet.PlasmaQuietMode.tryStart { "DayWork Test" }!!
        println("QUIET before $before")
        m.on(); Thread.sleep(300); println("QUIET on ${inhibited()}")
        m.off(); Thread.sleep(300); println("QUIET off ${inhibited()}")
        m.on(); Thread.sleep(300); println("QUIET on ${inhibited()}")
        m.close(); Thread.sleep(800); println("QUIET connection closed ${inhibited()}")
        assertEquals(before, inhibited())
    }
}
