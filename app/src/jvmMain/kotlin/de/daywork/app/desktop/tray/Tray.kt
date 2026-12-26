package de.daywork.app.desktop.tray

import de.daywork.core.model.Place
import de.daywork.app.format.Language
import de.daywork.app.format.Texts
import de.daywork.app.platform.StatusSnapshot
import kotlinx.datetime.LocalDate

/** A tray icon (Linux SNI or Windows AWT). */
interface Tray : AutoCloseable {
    fun update(s: StatusSnapshot, windowVisible: Boolean)
}

enum class TrayAction { START_OFFICE, START_HOME, STOP, SYNC, TOGGLE_WINDOW, QUIT }

data class TrayMenuItem(val id: Int, val action: TrayAction, val label: String, val enabled: Boolean = true)

/** Callbacks into the app; called from tray threads. */
class TrayActions(
    val startOffice: () -> Unit,
    val startHome: () -> Unit,
    val stop: () -> Unit,
    val syncNow: () -> Unit,
    val toggleWindow: () -> Unit,
    val quit: () -> Unit,
    /** The tray host disappeared for good (no icon any more): show the window. */
    val trayLost: () -> Unit = {},
    val trayBack: () -> Unit = {},
    /** Opens DayWork's own menu, at the pointer or (true: from the keyboard) at the taskbar's corner. Windows only. */
    val openMenu: (Boolean) -> Unit = {},
) {
    fun run(a: TrayAction) = when (a) {
        TrayAction.START_OFFICE -> startOffice()
        TrayAction.START_HOME -> startHome()
        TrayAction.STOP -> stop()
        TrayAction.SYNC -> syncNow()
        TrayAction.TOGGLE_WINDOW -> toggleWindow()
        TrayAction.QUIT -> quit()
    }
}

/** Menu order: start (Büro, Homeoffice) or stop, sync, open/close, quit. */
fun trayMenu(s: StatusSnapshot, windowVisible: Boolean): List<TrayMenuItem> = buildList {
    if (s.running) add(TrayMenuItem(3, TrayAction.STOP, Texts.stop))
    else {
        add(TrayMenuItem(1, TrayAction.START_OFFICE, Texts.start(Place.OFFICE)))
        add(TrayMenuItem(2, TrayAction.START_HOME, Texts.start(Place.HOME)))
    }
    add(TrayMenuItem(4, TrayAction.SYNC, Texts.syncNow, enabled = s.syncConfigured))
    add(TrayMenuItem(5, TrayAction.TOGGLE_WINDOW, if (windowVisible) Texts.close else Texts.open))
    add(TrayMenuItem(6, TrayAction.QUIT, Texts.quit))
}

/**
 * Plasma crashed in the spike under frequent tooltip updates: send at most once a minute, except when the running
 * state, the day or the language changes.
 */
class TrayThrottle(private val minIntervalMs: Long = 60_000) {
    private var lastSent: Long? = null
    private var lastRunning: Boolean? = null
    private var lastDate: LocalDate? = null
    private var lastLanguage: Language? = null
    private var lastText: String? = null
    private var lastProblem: String? = null

    fun shouldSend(s: StatusSnapshot, nowMs: Long): Boolean {
        val last = lastSent
        val send = last == null || s.running != lastRunning || s.date != lastDate || s.language != lastLanguage || s.protectionProblem != lastProblem ||
            (s.tooltip != lastText && nowMs - last >= minIntervalMs)
        if (send) {
            lastSent = nowMs; lastRunning = s.running; lastDate = s.date; lastLanguage = s.language; lastText = s.tooltip; lastProblem = s.protectionProblem
        }
        return send
    }
}
