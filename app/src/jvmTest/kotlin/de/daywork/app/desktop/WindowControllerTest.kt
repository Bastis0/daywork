package de.daywork.app.desktop

import kotlin.test.Test
import kotlin.test.assertEquals

class WindowControllerTest {
    @Test
    fun closeHidesWithTray() {
        val c = WindowController(trayAvailable = true, autostart = false)
        assertEquals(true, c.visible.value)
        assertEquals(CloseAction.HIDE, c.onCloseRequest())
        assertEquals(false, c.visible.value)
    }

    @Test
    fun closeMinimizesWithoutTray() {
        val c = WindowController(trayAvailable = false, autostart = false)
        assertEquals(CloseAction.MINIMIZE, c.onCloseRequest())
        assertEquals(true, c.visible.value)
    }

    @Test
    fun autostartStartsHiddenOnlyWithTray() {
        assertEquals(false, WindowController(trayAvailable = true, autostart = true).visible.value)
        assertEquals(true, WindowController(trayAvailable = false, autostart = true).visible.value)
    }

    @Test
    fun toggleShowsAndHides() {
        val c = WindowController(trayAvailable = true, autostart = true)
        c.toggle(); assertEquals(true, c.visible.value)
        c.toggle(); assertEquals(false, c.visible.value)
        c.show(); c.show(); assertEquals(true, c.visible.value)
    }

    @Test
    fun trayLossShowsWindow() {
        val c = WindowController(trayAvailable = true, autostart = true)
        c.trayLost()
        assertEquals(true, c.visible.value)
        assertEquals(CloseAction.MINIMIZE, c.onCloseRequest())
    }
}
