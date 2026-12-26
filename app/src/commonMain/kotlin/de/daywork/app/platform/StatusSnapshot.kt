package de.daywork.app.platform

import de.daywork.app.format.Language
import de.daywork.app.format.Texts
import de.daywork.app.format.Format
import de.daywork.app.state.UiState
import de.daywork.core.model.Place
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import de.daywork.core.report.DayReport
import de.daywork.core.sync.crypto.ProtectionState
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.number

/** What notification, widget and tray show; derived from [UiState] only. */
data class StatusSnapshot(
    val running: Boolean,
    val runningSince: Instant?,
    val place: Place?,
    val todayIstMinutes: Int,
    val todaySollMinutes: Int,
    val todayDiffMinutes: Int,
    val todayLine: String,
    val weekLine: String,
    val monthLine: String,
    val tooltip: String,
    val date: LocalDate,
    val syncConfigured: Boolean,
    /** Why encryption stops the sync ("Passwort nötig"); null: it does not. */
    val protectionProblem: String? = null,
    /** Today's Ist without the running section (stable while it runs). */
    val closedTodayMinutes: Int = todayIstMinutes,
    /** Start of the running section, clipped to today's start. */
    val runningSinceToday: Instant? = null,
    /** Running task timer: its quest's name (or the task title), shortened; null without a running timer. */
    val taskLabel: String? = null,
    val taskSince: Instant? = null,
    val taskMinutes: Int = 0,
    /** Part of the snapshot so that a language change is a change (new notification, widget, tray). */
    val language: Language = Format.language,
)

/** At most 24 characters, then "…" (tray tooltips are short). */
fun taskLabel(text: String): String = if (text.length <= 24) text else text.take(24).trimEnd() + "…"

fun statusSnapshot(ui: UiState): StatusSnapshot {
    val f = ui.settings.hourFormat
    fun line(label: String, ist: Int, soll: Int, diff: Int) =
        "$label ${Format.duration(ist, f)} / ${Format.duration(soll, f)} ${Format.diff(diff, f)}"
    val t = ui.today
    val running = ui.running != null
    val timer = ui.runningTimer
    val label = timer?.let { tm -> taskLabel(ui.quests.quest(tm.quest)?.name ?: ui.runningTask?.title ?: "") }
    val taskMin = timer?.let { ((ui.now - it.start).inWholeMinutes).toInt().coerceAtLeast(0) } ?: 0
    val taskSuffix = label?.let { " · $it ${Format.duration(taskMin, de.daywork.app.settings.HourFormat.CLOCK)}" } ?: ""
    val problem = if (ui.sync.configured) protectionProblem(ui.protection.state) else null
    return StatusSnapshot(
        running = running,
        runningSince = ui.running?.start,
        place = ui.running?.place,
        todayIstMinutes = t.istMinutes,
        todaySollMinutes = t.sollMinutes,
        todayDiffMinutes = t.diffMinutes,
        todayLine = line(Texts.today, t.istMinutes, t.sollMinutes, t.diffMinutes),
        weekLine = line(Texts.week, ui.week.istMinutes, ui.week.sollToDateMinutes, ui.week.diffToDateMinutes),
        monthLine = line(Format.monthShort(t.date.month.number), ui.month.istMinutes, ui.month.sollToDateMinutes, ui.month.diffToDateMinutes),
        tooltip = (problem?.let { "⚠ $it · " } ?: "") + (if (running) "● " else "") +
            "${Texts.work} ${Format.duration(t.istMinutes, f)} / ${Format.duration(t.sollMinutes, f)} · ${Format.diff(t.diffMinutes, f)}" + taskSuffix,
        date = t.date,
        syncConfigured = ui.sync.configured,
        protectionProblem = problem,
        closedTodayMinutes = if (running) {
            val p = ui.projection
            DayReport.day(p.copy(sections = p.sections.filter { it.end != null }), t.date, ui.zone, ui.now).istMinutes
        } else t.istMinutes,
        runningSinceToday = ui.running?.start?.let { maxOf(it, t.date.atStartOfDayIn(ui.zone)) },
        taskLabel = label,
        taskSince = timer?.start,
        taskMinutes = taskMin,
    )
}

fun protectionProblem(state: ProtectionState): String? = when (state) {
    ProtectionState.PASSWORD_NEEDED -> Texts.passwordNeeded
    ProtectionState.TAMPERED -> Texts.syncStopped
    ProtectionState.OFF_ELSEWHERE -> Texts.protectionConfirm
    ProtectionState.OFF, ProtectionState.ON -> null
}

fun notificationTitle(s: StatusSnapshot): String = when {
    !s.running -> Texts.workStopped
    s.place != null -> "${Texts.workRunning} · ${Format.place(s.place)}"
    else -> Texts.workRunning
}

fun notificationText(s: StatusSnapshot): String =
    "${s.todayLine} · ${s.weekLine}" + (s.taskLabel?.let { " · $it ${Format.duration(s.taskMinutes, de.daywork.app.settings.HourFormat.CLOCK)}" } ?: "")

/** Today's Ist at [now] in ms: closed part plus the running section since today's start (exact, no rounding drift). */
fun istMillisAt(s: StatusSnapshot, now: Instant): Long =
    s.closedTodayMinutes * 60_000L + (s.runningSinceToday?.let { (now - it).inWholeMilliseconds.coerceAtLeast(0) } ?: 0L)

/** Base for an Android `Chronometer` (elapsedRealtime clock) so it shows today's Ist live. */
fun chronometerBase(s: StatusSnapshot, elapsedRealtimeNow: Long, now: Instant): Long = elapsedRealtimeNow - istMillisAt(s, now)

/** Same for `Notification.setWhen` + `setUsesChronometer` (wall clock). */
fun chronometerWallBase(s: StatusSnapshot, now: Instant): Long = now.toEpochMilliseconds() - istMillisAt(s, now)
