package de.daywork.app.platform

import de.daywork.app.format.Format
import de.daywork.app.settings.HourFormat

enum class WidgetButton { START_OFFICE, START_HOME, STOP }

/** Home-screen widget content (spec 7.2): today with live clock while running, week, month, start/stop. */
data class WidgetModel(
    /** Static Ist text when stopped; while running a chronometer shows it live. */
    val istText: String,
    val chronometer: Boolean,
    val sollText: String,
    val diffText: String,
    val diffPositive: Boolean,
    val weekLine: String,
    val monthLine: String,
    val buttons: List<WidgetButton>,
)

fun widgetModel(s: StatusSnapshot, f: HourFormat): WidgetModel = WidgetModel(
    istText = Format.duration(s.todayIstMinutes, f),
    chronometer = s.running,
    sollText = "/ " + Format.duration(s.todaySollMinutes, f),
    diffText = Format.diff(s.todayDiffMinutes, f),
    diffPositive = s.todayDiffMinutes >= 0,
    weekLine = s.weekLine,
    monthLine = s.monthLine,
    buttons = if (s.running) listOf(WidgetButton.STOP) else listOf(WidgetButton.START_OFFICE, WidgetButton.START_HOME),
)
