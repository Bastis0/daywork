package de.daywork.app.desktop.tray

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberDialogState
import com.sun.jna.Native
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import de.daywork.app.desktop.roundCorners
import de.daywork.app.desktop.usableScreens
import de.daywork.app.format.Format
import de.daywork.app.platform.ProvideLanguage
import de.daywork.app.platform.StatusSnapshot
import de.daywork.app.platform.notificationTitle
import de.daywork.app.ui.Icons
import de.daywork.app.ui.theme.DayWorkTheme
import de.daywork.app.ui.theme.colors
import java.awt.Point
import java.awt.Rectangle
import java.awt.Window
import java.awt.event.WindowEvent
import java.awt.event.WindowFocusListener

const val TRAY_MENU_W = 272
private const val ROW = 38
private const val HEADER = 56
private const val DIVIDER = 9
private const val PAD = 6

/** Groups of the menu, separated by lines: work, sync and window, quit. */
fun trayMenuGroups(items: List<TrayMenuItem>): List<List<TrayMenuItem>> = listOf(
    items.filter { it.action in setOf(TrayAction.START_OFFICE, TrayAction.START_HOME, TrayAction.STOP) },
    items.filter { it.action == TrayAction.SYNC || it.action == TrayAction.TOGGLE_WINDOW },
    items.filter { it.action == TrayAction.QUIT },
).filter { it.isNotEmpty() }

fun trayMenuHeight(items: List<TrayMenuItem>): Int = 2 * PAD + HEADER + items.size * ROW + trayMenuGroups(items).size * DIVIDER

/** Opens up and to the left of the pointer [at], like menus at the taskbar's right end; always fully on its screen. */
fun trayMenuPosition(at: Point, w: Int, h: Int, screens: List<Rectangle>): Point {
    val s = screens.minByOrNull { r ->
        val dx = maxOf(r.x - at.x, 0, at.x - (r.x + r.width))
        val dy = maxOf(r.y - at.y, 0, at.y - (r.y + r.height))
        dx.toLong() * dx + dy.toLong() * dy
    } ?: return Point(at.x - w, at.y - h)
    fun clamp(v: Int, from: Int, to: Int) = v.coerceIn(from, maxOf(from, to))
    return Point(clamp(at.x - w, s.x + 8, s.x + s.width - w - 8), clamp(at.y - h, s.y + 8, s.y + s.height - h - 8))
}

/** Where the tray sits: bottom right of the main screen. */
fun trayCorner(screens: List<Rectangle>): Point = screens.firstOrNull()?.let { Point(it.x + it.width, it.y + it.height) } ?: Point(0, 0)

private fun iconOf(a: TrayAction): ImageVector = when (a) {
    TrayAction.START_OFFICE -> Icons.Office
    TrayAction.START_HOME -> Icons.Home
    TrayAction.STOP -> Icons.Stop
    TrayAction.SYNC -> Icons.Sync
    TrayAction.TOGGLE_WINDOW -> Icons.Window
    TrayAction.QUIT -> Icons.Power
}

/** The labels carry a play/stop sign for panels that only show text; here an icon replaces it. */
internal fun plainLabel(i: TrayMenuItem) = i.label.trimStart('▶', '■', ' ')

/** DayWork's own tray menu (Windows): AWT's popup looks dated and cannot show the play sign or icons. */
@Composable
fun TrayMenuWindow(at: Point, s: StatusSnapshot, windowVisible: Boolean, dark: Boolean, onAction: (TrayAction) -> Unit, onClose: () -> Unit) {
    val items = trayMenu(s, windowVisible)
    val height = trayMenuHeight(items)
    val pos = remember { trayMenuPosition(at, TRAY_MENU_W, height, usableScreens()) }
    DialogWindow(
        onCloseRequest = onClose, title = "DayWork", undecorated = true, resizable = false, alwaysOnTop = true,
        state = rememberDialogState(position = WindowPosition(pos.x.dp, pos.y.dp), size = DpSize(TRAY_MENU_W.dp, height.dp)),
    ) {
        DisposableEffect(window) {
            val listener = object : WindowFocusListener {
                override fun windowGainedFocus(e: WindowEvent?) = Unit
                override fun windowLostFocus(e: WindowEvent?) = onClose()
            }
            window.addWindowFocusListener(listener)
            onDispose { window.removeWindowFocusListener(listener) }
        }
        LaunchedEffect(window) {
            roundCorners(window)
            bringToForeground(window)
            window.toFront()
            window.requestFocus()
        }
        ProvideLanguage(Format.language) {
            DayWorkTheme(dark = dark) { TrayMenuContent(s, items, onAction = { onClose(); onAction(it) }, onClose = onClose) }
        }
    }
}

@Composable
fun TrayMenuContent(s: StatusSnapshot, items: List<TrayMenuItem>, onAction: (TrayAction) -> Unit, onClose: () -> Unit) {
    val focus = LocalFocusManager.current
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    Column(
        Modifier.fillMaxSize().background(colors.surface).border(1.dp, colors.lineStrong).padding(PAD.dp).onPreviewKeyEvent {
            if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (it.key) {
                Key.Escape -> { onClose(); true }
                Key.DirectionDown -> focus.moveFocus(FocusDirection.Next)
                Key.DirectionUp -> focus.moveFocus(FocusDirection.Previous)
                else -> false
            }
        },
    ) {
        Column(Modifier.fillMaxWidth().height(HEADER.dp).padding(horizontal = 10.dp), verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.padding(end = 8.dp).size(8.dp).background(if (s.running) colors.positive else colors.ink3, CircleShape))
                Text(notificationTitle(s), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // An encryption problem takes the line of today's numbers: the header's height is fixed.
            val problem = s.protectionProblem
            Text(problem?.let { "⚠ $it" } ?: s.todayLine, Modifier.padding(top = 2.dp), color = if (problem != null) colors.negative else colors.ink2, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        for (group in trayMenuGroups(items)) {
            Box(Modifier.fillMaxWidth().height(DIVIDER.dp), contentAlignment = Alignment.Center) { Box(Modifier.fillMaxWidth().height(1.dp).background(colors.line)) }
            for (item in group) MenuRow(item, if (item === items.first()) Modifier.focusRequester(first) else Modifier) { onAction(item.action) }
        }
    }
}

@Composable
private fun MenuRow(item: TrayMenuItem, modifier: Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val tint = when {
        !item.enabled -> colors.ink3
        item.action == TrayAction.START_OFFICE || item.action == TrayAction.START_HOME -> colors.positive
        item.action == TrayAction.STOP -> colors.negative
        else -> colors.ink2
    }
    Row(
        modifier.fillMaxWidth().height(ROW.dp)
            .background(if (item.enabled && (hovered || focused)) colors.elevated else colors.surface, RoundedCornerShape(6.dp))
            .clickable(source, indication = null, enabled = item.enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(iconOf(item.action), null, Modifier.size(18.dp), tint = tint)
        Text(plainLabel(item), color = if (item.enabled) colors.ink1 else colors.ink3, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Foreground, so that a click elsewhere closes the menu. Best effort. */
private fun bringToForeground(window: Window) {
    if (System.getProperty("os.name").startsWith("Windows")) runCatching { User32.INSTANCE.SetForegroundWindow(WinDef.HWND(Native.getWindowPointer(window))) }
}
