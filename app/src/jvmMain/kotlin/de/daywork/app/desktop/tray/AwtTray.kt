package de.daywork.app.desktop.tray

import de.daywork.app.platform.StatusSnapshot
import java.awt.Image
import java.awt.PopupMenu
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.image.BaseMultiResolutionImage

/** All sizes Windows uses at 100–300 % scaling; AWT picks the matching one. */
private fun awtTrayImage(running: Boolean): Image = BaseMultiResolutionImage(*listOf(16, 20, 24, 28, 32, 40, 48).map { goldTrayIcon(running, it) }.toTypedArray())

/** Tells tray events of the mouse from those of the keyboard: they follow a button press at once. */
class RecentMouse(private val now: () -> Long = System::currentTimeMillis) {
    private var last: Long? = null
    fun pressed() { last = now() }
    fun keyboard(): Boolean = last.let { it == null || now() - it > 800 }
}

/** Windows tray via AWT (stable there; on Linux the SNI tray is used). Left click toggles the window, right click opens [TrayMenuWindow]. */
class AwtTray private constructor(private val tray: SystemTray, private val actions: TrayActions) : Tray {
    private val mouse = RecentMouse()
    private val icon = object : TrayIcon(awtTrayImage(false), "DayWork") {
        /**
         * AWT asks for the menu to show on a right click and on the menu key (Win+B, then the icon). Ours is a window of
         * its own: open it here for the keyboard (the mouse is handled below) and show no AWT menu.
         */
        override fun getPopupMenu(): PopupMenu? {
            if (mouse.keyboard()) actions.openMenu(true)
            return null
        }
    }.apply { isImageAutoSize = true }
    private val throttle = TrayThrottle()
    @Volatile private var lastRunning: Boolean? = null

    init {
        icon.addMouseListener(object : MouseAdapter() {
            override fun mousePressed(e: MouseEvent) = mouse.pressed()

            override fun mouseClicked(e: MouseEvent) {
                // The second click of a double click must not undo the first one.
                if (e.button == MouseEvent.BUTTON1 && e.clickCount == 1) actions.toggleWindow()
            }

            override fun mouseReleased(e: MouseEvent) {
                mouse.pressed()
                if (e.button == MouseEvent.BUTTON3) actions.openMenu(false)
            }
        })
        // Enter or space on the icon; a double click sends the same event.
        icon.addActionListener { if (mouse.keyboard()) actions.toggleWindow() }
        tray.add(icon)
    }

    override fun update(s: StatusSnapshot, windowVisible: Boolean) {
        if (s.running != lastRunning) {
            lastRunning = s.running
            icon.image = awtTrayImage(s.running)
        }
        if (throttle.shouldSend(s, System.currentTimeMillis())) icon.toolTip = s.tooltip
    }

    override fun close() = tray.remove(icon)

    companion object {
        fun tryStart(actions: TrayActions): AwtTray? = try {
            if (SystemTray.isSupported()) AwtTray(SystemTray.getSystemTray(), actions) else null
        } catch (e: Throwable) {   // also LinkageError (e.g. a module missing in the packaged runtime): fall back to the window
            System.err.println("DayWork: tray not available: ${e::class.simpleName}: ${e.message}")
            null
        }
    }
}
