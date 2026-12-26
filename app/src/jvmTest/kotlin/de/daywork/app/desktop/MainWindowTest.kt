package de.daywork.app.desktop

import androidx.compose.ui.window.WindowPlacement
import de.daywork.app.settings.DeviceSettings
import java.awt.Rectangle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MainWindowTest {
    private val screens = listOf(Rectangle(0, 0, 1920, 1040), Rectangle(1920, 0, 1280, 984))

    @Test
    fun iconIsPackaged() = assertEquals(8, appIcons.size)

    @Test
    fun visibleBoundsStay() {
        for (b in listOf(Rectangle(100, 50, 1100, 760), Rectangle(-7, 0, 974, 1047), Rectangle(2000, 10, 900, 700))) {
            assertEquals(b, restoreBounds(b, screens))
        }
    }

    @Test
    fun lostMonitorMovesIntoNearestScreen() {
        assertEquals(Rectangle(1020, 10, 900, 700), restoreBounds(Rectangle(2000, 10, 900, 700), screens.take(1)))
        assertTrue(screens[0].contains(restoreBounds(Rectangle(-32000, -32000, 3000, 3000), screens.take(1))))
    }

    @Test
    fun maximizedKeepsFloatingBounds() {
        val floating = withWindow(DeviceSettings(), WindowPlacement.Floating, Rectangle(10, 20, 900, 700))
        val max = withWindow(floating, WindowPlacement.Maximized, Rectangle(0, 0, 1920, 1040))
        assertTrue(max.windowMaximized)
        assertEquals(Rectangle(10, 20, 900, 700), savedBounds(max))
        assertEquals(null, savedBounds(DeviceSettings()))
    }

    @Test
    fun brokenSizeGetsMinimum() =
        assertEquals(Rectangle(0, 0, WINDOW_MIN_W, WINDOW_MIN_H), savedBounds(DeviceSettings(windowX = 0, windowY = 0, windowW = -5, windowH = 1)))
}
