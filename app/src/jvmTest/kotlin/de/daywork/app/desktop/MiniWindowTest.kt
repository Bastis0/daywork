package de.daywork.app.desktop

import de.daywork.app.ui.tasks.taskTime
import java.awt.Rectangle
import kotlin.test.Test
import kotlin.test.assertEquals

class MiniWindowTest {
    private val screens = listOf(Rectangle(0, 0, 1920, 1080), Rectangle(1920, 0, 1280, 1024))

    @Test
    fun clampOffscreenPosition() {
        assertEquals(1920 - 300 to 1080 - 104, clampToScreens(5000, 3000, 300, 104, screens.take(1)))
        assertEquals(0 to 0, clampToScreens(-500, -40, 300, 104, screens))
    }

    @Test
    fun clampKeepsVisiblePosition() {
        assertEquals(2000 to 500, clampToScreens(2000, 500, 300, 104, screens))
        assertEquals(100 to 100, clampToScreens(100, 100, 300, 104, screens))
    }

    @Test
    fun defaultPositionBottomRight() {
        assertEquals(1920 - 300 - 24 to 1080 - 104 - 64, defaultMiniPosition(300, 104, screens.first()))
    }

    /** Bastian 22.11.2026: "Fortsetzen" closed the mini window (the timer was briefly not running yet). */
    @Test
    fun resumeKeepsMiniOpen() {
        val c = MiniController()
        val task = de.daywork.core.model.EntityId("t")
        c.show(task)
        c.onRunning(true)
        c.pause(); c.onRunning(false)
        assertEquals(task, c.task.value)
        c.resume(); c.onRunning(false)     // start not applied yet
        assertEquals(task, c.task.value)
        c.onRunning(true)
        c.onRunning(false)                 // stopped elsewhere now: close
        assertEquals(null, c.task.value)
    }

    @Test
    fun stopClosesMini() {
        val c = MiniController()
        c.show(de.daywork.core.model.EntityId("t")); c.onRunning(true)
        c.stop()
        assertEquals(null, c.task.value)
    }

    /** Bastian 22.11.2026: Pause opened the main window – a late "still running" state cleared the pause. */
    @Test
    fun staleRunningAfterPauseKeepsMini() {
        val c = MiniController()
        val task = de.daywork.core.model.EntityId("t")
        c.show(task); c.onRunning(true)
        c.pause()
        c.onRunning(true)     // state published before the stop was applied
        c.onRunning(false)
        assertEquals(task, c.task.value)
    }

    /** Bastian 23.11.2026: after a pause the mini window showed 0:00. */
    @Test
    fun timeContinuesAfterPause() {
        fun at(min: Int) = kotlin.time.Instant.fromEpochSeconds(min * 60L)
        fun entry(id: String, task: String, from: Int, to: Int?) = de.daywork.core.projection.Timer(
            de.daywork.core.model.EntityId(id), de.daywork.core.model.EntityId(task), null, at(from), to?.let { at(it) })
        val task = de.daywork.core.model.EntityId("t")
        val paused = listOf(entry("a", "t", 0, 12), entry("b", "other", 12, 20))
        assertEquals(at(12) - at(0), taskTime(paused, task, at(30)))
        assertEquals(at(15) - at(0), taskTime(paused + entry("c", "t", 30, null), task, at(33)))
    }

    /** Bastian 22.11.2026: dragging the mini window lagged and shook (moved relative to itself). */
    @Test
    fun dragFollowsScreenPointer() {
        assertEquals(java.awt.Point(530, 420), windowDragLocation(java.awt.Point(500, 400), java.awt.Point(1000, 700), java.awt.Point(1030, 720)))
    }
}
