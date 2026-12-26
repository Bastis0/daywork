package de.daywork.app.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.rememberWindowState
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.ptr.IntByReference
import de.daywork.app.settings.DeviceSettings
import java.awt.GraphicsEnvironment
import de.daywork.app.desktop.tray.goldTrayIcon
import java.awt.Image
import java.awt.Rectangle
import java.awt.Toolkit
import java.awt.Window
import javax.imageio.ImageIO
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce

const val WINDOW_MIN_W = 360
const val WINDOW_MIN_H = 560

/** The app icon (256 px). */
internal val appImage: java.awt.image.BufferedImage? by lazy {
    runCatching { ImageIO.read(WindowController::class.java.getResource("/daywork.png")) }.getOrNull()
}

internal val appIcons: List<Image> by lazy { windowIcons(System.getProperty("os.name")) }

/** Windows: the gold clock without the dark disc, as in the tray and the EXE (Bastian, 25.11.2026). */
internal fun windowIcons(os: String): List<Image> {
    if (os.startsWith("Windows")) return listOf(16, 20, 24, 32, 40, 48, 64, 256).map { goldTrayIcon(running = false, it) }
    return runCatching {
        val image = checkNotNull(appImage)
        // Sizes for 100–200 % scaling (title bar and taskbar); smoother than letting AWT shrink the large one.
        listOf(16, 20, 24, 32, 40, 48, 64).map { image.getScaledInstance(it, it, Image.SCALE_SMOOTH) } + image
    }.getOrDefault(emptyList())
}

/** Title bar and taskbar icon (the EXE's icon is not used for windows). */
@Composable
fun AppWindowIcon(window: Window) = LaunchedEffect(window) { if (appIcons.isNotEmpty()) window.iconImages = appIcons }

/** Windows 11 rounded corners and shadow for an undecorated window; best effort, no effect elsewhere. */
internal fun roundCorners(window: Window) {
    if (!System.getProperty("os.name").startsWith("Windows")) return
    runCatching {
        val hwnd = WinDef.HWND(Native.getWindowPointer(window))
        val round = IntByReference(2)   // DWMWCP_ROUND for DWMWA_WINDOW_CORNER_PREFERENCE (33)
        NativeLibrary.getInstance("dwmapi").getFunction("DwmSetWindowAttribute").invokeInt(arrayOf(hwnd, 33, round, 4))
    }
}

/** Screen areas without taskbars and panels. */
fun usableScreens(): List<Rectangle> = runCatching {
    GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { d ->
        val c = d.defaultConfiguration
        val i = Toolkit.getDefaultToolkit().getScreenInsets(c)
        val b = c.bounds
        Rectangle(b.x + i.left, b.y + i.top, b.width - i.left - i.right, b.height - i.top - i.bottom)
    }
}.getOrDefault(emptyList())

/**
 * [saved] unchanged while its title bar can be grabbed on one of [screens] (snapped windows reach a few pixels over the
 * edge); otherwise (monitor gone, smaller resolution) moved and shrunk into the nearest screen.
 */
fun restoreBounds(saved: Rectangle, screens: List<Rectangle>): Rectangle {
    if (screens.isEmpty()) return saved
    val title = Rectangle(saved.x, saved.y, saved.width, 32)
    val reachable = screens.any { s ->
        val part = s.intersection(title)
        part.width >= 120 && part.height >= 16 && saved.width <= s.width + 32 && saved.height <= s.height + 32
    }
    if (reachable) return saved
    val target = screens.minBy { s ->
        val dx = s.centerX - saved.centerX
        val dy = s.centerY - saved.centerY
        dx * dx + dy * dy
    }
    val w = minOf(saved.width, target.width)
    val h = minOf(saved.height, target.height)
    return Rectangle(
        saved.x.coerceIn(target.x, target.x + target.width - w), saved.y.coerceIn(target.y, target.y + target.height - h), w, h,
    )
}

/** The bounds of the last session, or null when there are none. */
fun savedBounds(s: DeviceSettings): Rectangle? {
    val x = s.windowX ?: return null
    val y = s.windowY ?: return null
    return Rectangle(x, y, maxOf(s.windowW ?: return null, WINDOW_MIN_W), maxOf(s.windowH ?: return null, WINDOW_MIN_H))
}

@Composable
fun rememberSavedWindowState(s: DeviceSettings): WindowState {
    val b = savedBounds(s)?.let { restoreBounds(it, usableScreens()) }
    return rememberWindowState(
        placement = if (s.windowMaximized) WindowPlacement.Maximized else WindowPlacement.Floating,
        position = if (b == null) WindowPosition.PlatformDefault else WindowPosition(b.x.dp, b.y.dp),
        size = if (b == null) DpSize(1100.dp, 760.dp) else DpSize(b.width.dp, b.height.dp),
    )
}

/** Settings with the window's current geometry; a maximized window keeps the last floating bounds. */
fun withWindow(s: DeviceSettings, placement: WindowPlacement, bounds: Rectangle?): DeviceSettings = when (placement) {
    WindowPlacement.Maximized -> s.copy(windowMaximized = true)
    WindowPlacement.Floating -> if (bounds == null) s.copy(windowMaximized = false)
    else s.copy(windowX = bounds.x, windowY = bounds.y, windowW = bounds.width, windowH = bounds.height, windowMaximized = false)
    WindowPlacement.Fullscreen -> s
}

/** Remembers size and position shortly after each change (a minimized window reports no real position). */
@OptIn(FlowPreview::class)
@Composable
fun RememberWindow(state: WindowState, save: ((DeviceSettings) -> DeviceSettings) -> Unit) = LaunchedEffect(state) {
    snapshotFlow { Triple(state.position, state.size, state.placement to state.isMinimized) }.debounce(400).collect { (p, size, mode) ->
        val (placement, minimized) = mode
        if (minimized) return@collect
        val bounds = (p as? WindowPosition.Absolute)?.let {
            Rectangle(it.x.value.toInt(), it.y.value.toInt(), size.width.value.toInt(), size.height.value.toInt())
        }
        save { withWindow(it, placement, bounds) }
    }
}
