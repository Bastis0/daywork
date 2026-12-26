package de.daywork.app.settings

import de.daywork.core.command.ReminderSettings
import de.daywork.core.model.Place
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** How often the app syncs on its own (Bastian, 22.11.2026). "Jetzt synchronisieren" works in every case. */
@Serializable
sealed interface SyncInterval {
    @Serializable @SerialName("preset")
    data class Preset(val minutes: Int) : SyncInterval

    @Serializable @SerialName("custom")
    data class Custom(val minutes: Int) : SyncInterval

    @Serializable @SerialName("off")
    data object Off : SyncInterval

    companion object {
        /** Shown in this order, then "Benutzerdefiniert", then "Aus". */
        val PRESETS: List<Int> = listOf(15, 30, 60, 120, 240)
        val DEFAULT: SyncInterval = Preset(30)
        const val CUSTOM_MIN = 5
        const val CUSTOM_MAX = 1440

        /** User input for "Benutzerdefiniert"; null if outside 5 min … 24 h or minutes not 0..59. */
        fun custom(hours: Int, minutes: Int): Custom? {
            if (hours < 0 || minutes !in 0..59) return null
            val total = hours * 60 + minutes
            return if (total in CUSTOM_MIN..CUSTOM_MAX) Custom(total) else null
        }
    }
}

val SyncInterval.minutesOrNull: Int?
    get() = when (this) {
        is SyncInterval.Preset -> minutes
        is SyncInterval.Custom -> minutes
        SyncInterval.Off -> null
    }

enum class ThemeMode { SYSTEM, DARK, LIGHT }

/** Card style and big-number font (design refresh 1.3.0): WEICH = rounded with shadow, RUHIG = flat with hairline and serif number. */
enum class Appearance { WEICH, RUHIG }

/** Navigation frame and „Heute“ page (1.4.0): CLASSIC = 1.3.0 as is. */
enum class AppLayout { CLASSIC, TAGESBAND, COCKPIT }

/** What the app calls the things focus time is recorded for (Bastian, 25.11.2026). */
enum class Term { TOPIC, PROJECT, MISSION }

/** CLOCK shows 7:36, DECIMAL shows 7,6 h. */
enum class HourFormat { CLOCK, DECIMAL }

/** Width of a day column in "Plan" (Quest: "Planlayout"). */
enum class PlanLayout(val widthDp: Int) { COMPACT(200), NORMAL(240), WIDE(300), EXTRA_WIDE(360) }

/** Settings of this device only (not synced). No secrets in here: see [SyncCredentials]. */
@Serializable
data class DeviceSettings(
    /** null = zone of the device. */
    val zoneId: String? = null,
    /** null = language of the device. */
    val language: de.daywork.app.format.Language? = null,
    val term: Term = Term.TOPIC,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val appearance: Appearance = Appearance.WEICH,
    val layout: AppLayout = AppLayout.CLASSIC,
    val hourFormat: HourFormat = HourFormat.CLOCK,
    val clock24h: Boolean = true,
    val reduceMotion: Boolean = false,
    val lateHour: String = "22:00",
    val maxContinuousMinutes: Int = 600,
    val syncInterval: SyncInterval = SyncInterval.DEFAULT,
    val syncOnAction: Boolean = true,
    val lastPlace: Place? = Place.OFFICE,
    val syncFolder: String = DEFAULT_FOLDER,
    /** Quest hours per week the header and review compare with (Quest: "Wochenziel"). */
    val weekGoalHours: Int = 20,
    val planLayout: PlanLayout = PlanLayout.NORMAL,
    /** "Oberflächengröße": factor on the density, 0.85..1.3. */
    val uiScale: Float = 1f,
    /** Show the "Sonstiges" section on "Heute" (key V). */
    val showOther: Boolean = true,
    /** Field hints (concurrent changes) the user has dismissed on this device. */
    val seenHints: Set<String> = emptySet(),
    /** Mini window: show the work time line. */
    val miniWorkLine: Boolean = true,
    /** Hold the system's notifications back while the mini window is shown and its timer runs (desktop). */
    val quietWithMini: Boolean = true,
    /** Reminders of planned tasks shown lately ([de.daywork.core.command.DueReminder.key]; desktop). */
    val shownReminders: Set<String> = emptySet(),
    /** Name on the PDF report. */
    val reportName: String = "",
    /** Notes of absences in PDF and CSV (private by default). */
    val exportNotes: Boolean = false,
    val miniX: Int? = null,
    val miniY: Int? = null,
    /** Main window on the desktop: last bounds while floating, and whether it was maximized. */
    val windowX: Int? = null,
    val windowY: Int? = null,
    val windowW: Int? = null,
    val windowH: Int? = null,
    val windowMaximized: Boolean = false,
    /** Look for new versions at start and daily (www.mertinkat.de). */
    val autoUpdateCheck: Boolean = true,
    /** Version whose update dialog was closed with „Später“. */
    val updateDismissed: String? = null,
    /** Version that was rolled back on this device because it did not start; offered only as a link. */
    val updateFailed: String? = null,
) {
    fun reminderSettings() = ReminderSettings(LocalTime.parse(lateHour), maxContinuousMinutes)

    fun zone(): TimeZone = zoneId?.let { runCatching { TimeZone.of(it) }.getOrNull() } ?: TimeZone.currentSystemDefault()

    /** Replaces values a broken or newer file may carry with valid ones. */
    fun sanitized(): DeviceSettings = copy(
        zoneId = zoneId?.takeIf { runCatching { TimeZone.of(it) }.isSuccess },
        lateHour = lateHour.takeIf { runCatching { LocalTime.parse(it) }.isSuccess } ?: DeviceSettings().lateHour,
        maxContinuousMinutes = maxContinuousMinutes.coerceIn(60, 1440),
        syncInterval = when (val i = syncInterval) {
            is SyncInterval.Preset -> if (i.minutes in SyncInterval.PRESETS) i else SyncInterval.DEFAULT
            is SyncInterval.Custom -> SyncInterval.Custom(i.minutes.coerceIn(SyncInterval.CUSTOM_MIN, SyncInterval.CUSTOM_MAX))
            SyncInterval.Off -> i
        },
        syncFolder = syncFolder.trim().trim('/').ifEmpty { DEFAULT_FOLDER },
        weekGoalHours = weekGoalHours.coerceIn(1, 168),
        uiScale = if (uiScale.isNaN()) 1f else uiScale.coerceIn(0.85f, 1.3f),
    )

    companion object {
        const val DEFAULT_FOLDER = "DayWork"
    }
}
