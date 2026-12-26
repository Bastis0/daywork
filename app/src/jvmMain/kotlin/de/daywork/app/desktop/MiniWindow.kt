package de.daywork.app.desktop

import de.daywork.app.platform.ProvideLanguage
import de.daywork.app.format.Texts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import de.daywork.app.format.Format
import de.daywork.app.generated.resources.*
import de.daywork.app.state.UiState
import de.daywork.app.ui.Icons
import de.daywork.app.ui.quests.QuestColors
import de.daywork.app.ui.tasks.rememberTicking
import de.daywork.app.ui.tasks.taskTime
import de.daywork.app.ui.tasks.timerText
import de.daywork.app.ui.theme.DayWorkTheme
import de.daywork.app.ui.theme.colors
import de.daywork.core.projection.Task
import java.awt.GraphicsEnvironment
import java.awt.Rectangle
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import org.jetbrains.compose.resources.stringResource

const val MINI_W = 300
const val MINI_H = 104

/** Keeps the whole window on one of [screens] (a remembered position may lie on a disconnected monitor). */
fun clampToScreens(x: Int, y: Int, w: Int, h: Int, screens: List<Rectangle>): Pair<Int, Int> {
    if (screens.isEmpty()) return x to y
    val target = screens.firstOrNull { it.contains(x, y) } ?: screens.minBy { s ->
        val dx = maxOf(s.x - x, 0, x - (s.x + s.width)); val dy = maxOf(s.y - y, 0, y - (s.y + s.height)); dx.toLong() * dx + dy.toLong() * dy
    }
    val cx = x.coerceIn(target.x, target.x + target.width - w)
    val cy = y.coerceIn(target.y, target.y + target.height - h)
    return cx to cy
}

/**
 * Linux: the window itself is transparent, so its content can have round corners. Windows 11 rounds the window
 * ([roundCorners]); a transparent one would lose its shadow there.
 */
private val transparentCorners: Boolean by lazy {
    System.getProperty("os.name").startsWith("Linux") && runCatching {
        GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice
            .isWindowTranslucencySupported(java.awt.GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT)
    }.getOrDefault(false)
}

/** Window position while dragging: where it started plus how far the pointer moved on the screen. */
fun windowDragLocation(startWindow: java.awt.Point, startMouse: java.awt.Point, mouse: java.awt.Point) =
    java.awt.Point(startWindow.x + mouse.x - startMouse.x, startWindow.y + mouse.y - startMouse.y)

/** Bottom right of [screen], above a typical panel. */
fun defaultMiniPosition(w: Int, h: Int, screen: Rectangle): Pair<Int, Int> = (screen.x + screen.width - w - 24) to (screen.y + screen.height - h - 64)

private fun screens(): List<Rectangle> = runCatching {
    GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { it.defaultConfiguration.bounds }
}.getOrDefault(emptyList())

/**
 * Mini window (spec 7.4): small, always on top, draggable, remembers its position. Shows the running (or paused)
 * task, its time, Pause/Fortsetzen and Stopp, optionally the work line. Double click opens the main window.
 */
@OptIn(FlowPreview::class)
@Composable
fun MiniWindow(
    ui: UiState, task: Task, running: Boolean, dark: Boolean,
    onPause: () -> Unit, onResume: () -> Unit, onStop: () -> Unit, onOpenMain: () -> Unit, onMoved: (Int, Int) -> Unit,
    /** Opens the system's "do not disturb" page (Windows); null: no button. */
    onQuietSettings: (() -> Unit)? = null,
) {
    val all = screens()
    val (x, y) = ui.settings.miniX?.let { mx -> clampToScreens(mx, ui.settings.miniY ?: 0, MINI_W, MINI_H, all) }
        ?: all.firstOrNull()?.let { defaultMiniPosition(MINI_W, MINI_H, it) } ?: (100 to 100)
    val windowState = rememberWindowState(position = WindowPosition(x.dp, y.dp), size = DpSize(MINI_W.dp, MINI_H.dp))
    LaunchedEffect(windowState) {
        snapshotFlow { windowState.position }.debounce(500).collect { p ->
            if (p is WindowPosition.Absolute) onMoved(p.x.value.toInt(), p.y.value.toInt())
        }
    }
    Window(
        onCloseRequest = onOpenMain, state = windowState, title = task.title, undecorated = true, alwaysOnTop = true,
        resizable = false, focusable = true, transparent = transparentCorners,
    ) {
        AppWindowIcon(window)
        LaunchedEffect(window) { roundCorners(window) }
        ProvideLanguage(Format.language) {
            DayWorkTheme(dark = dark, appearance = ui.settings.appearance, reduceMotion = ui.settings.reduceMotion) {
                val shape = RoundedCornerShape(if (transparentCorners) 10.dp else 0.dp)
                Box(
                    Modifier.fillMaxSize().clip(shape).background(colors.surface).border(1.dp, colors.lineStrong, shape)
                        // Move the undecorated window by dragging its body (Bastian: it stayed fixed bottom right).
                        .pointerInput(Unit) {
                            // Screen coordinates: pointer positions inside the moving window would feed back (lag, shaking).
                            var startWindow = java.awt.Point()
                            var startMouse = java.awt.Point()
                            detectDragGestures(onDragStart = {
                                startWindow = window.location
                                startMouse = java.awt.MouseInfo.getPointerInfo()?.location ?: startMouse
                            }) { c, _ ->
                                c.consume()
                                java.awt.MouseInfo.getPointerInfo()?.location?.let { window.location = windowDragLocation(startWindow, startMouse, it) }
                            }
                        }
                        .pointerInput(Unit) { detectTapGestures(onDoubleTap = { onOpenMain() }) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Column {
                        val quest = ui.quests.quest(task.quest)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).background(quest?.let { QuestColors.color(it.color, colors.dark, colors.ink3) } ?: colors.ink3, CircleShape))
                            Text(task.title, Modifier.weight(1f).padding(start = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val now = rememberTicking(ui.now, running)
                            Text(timerText(taskTime(ui.projection.timers, task.id, now)), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                            if (onQuietSettings != null) QuietButton(onQuietSettings)
                            if (running) IconButton(onClick = onPause) { Icon(Icons.Pause, stringResource(Res.string.mini_pause)) }
                            else IconButton(onClick = onResume) { Icon(Icons.Play, stringResource(Res.string.mini_resume)) }
                            IconButton(onClick = onStop) { Icon(Icons.Stop, stringResource(Res.string.mini_stop)) }
                        }
                        if (ui.settings.miniWorkLine) {
                            val f = ui.settings.hourFormat
                            Text("${Texts.work} ${Format.duration(ui.today.istMinutes, f)} / ${Format.duration(ui.today.sollMinutes, f)}", color = colors.ink2, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun QuietButton(onClick: () -> Unit) = IconButton(onClick = onClick) { Icon(Icons.Bell, stringResource(Res.string.mini_quiet)) }
