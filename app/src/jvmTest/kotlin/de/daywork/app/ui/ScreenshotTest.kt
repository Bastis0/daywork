package de.daywork.app.ui

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import de.daywork.app.state.AppState
import de.daywork.app.ui.theme.DayWorkTheme
import de.daywork.core.model.Place
import java.io.File
import de.daywork.core.recurrence.Occurrences
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.time.Instant
import kotlinx.datetime.toInstant
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Renders screens to PNG for visual review (plan 4, task 15). Runs only with DAYWORK_SHOTS=<dir>.
 * Uses demo data from a temp folder, never real data.
 */
@OptIn(ExperimentalTestApi::class)
class ScreenshotTest {
    private val out = System.getenv("DAYWORK_SHOTS")?.let { File(it) }

    private fun demo(): UiFixture {
        val f = UiFixture()
        val s = f.state
        s.addPast(Instant.parse("2026-11-23T06:48:00Z"), Instant.parse("2026-11-23T11:30:00Z"), Place.HOME)
        s.addPast(Instant.parse("2026-11-23T12:10:00Z"), Instant.parse("2026-11-23T15:31:00Z"), Place.HOME)
        f.clock.now = Instant.parse("2026-11-24T07:02:00Z")
        s.start(Place.OFFICE)
        Thread.sleep(300)
        f.clock.now = Instant.parse("2026-11-24T09:15:00Z")
        s.stop()
        Thread.sleep(300)
        f.clock.now = Instant.parse("2026-11-24T10:40:00Z")
        s.start(Place.OFFICE)
        Thread.sleep(300)
        f.clock.now = Instant.parse("2026-11-24T14:47:00Z")
        s.createQuest("Cast-NG", "rocket", null, "Migration der **Kundendaten**\n- [x] Export\n- [ ] Import", countsAsWork = true)
        s.createQuest("Weiterbildung", "book", null, "", countsAsWork = true)
        s.createQuest("Familie", "heart", null, "", countsAsWork = false)
        Thread.sleep(400)
        val q = s.ui.value.quests.activeQuests.associate { it.name to it.id }
        val today = kotlinx.datetime.LocalDate(2026, 11, 24)
        s.createTask("Mapping-Tabelle prüfen", today, q["Cast-NG"], false)
        s.createTask("Testlauf mit Echtdaten", today, q["Cast-NG"], false)
        s.createTask("Kapitel 3 lesen", today, q["Weiterbildung"], false)
        s.createTask("Anna zum Arzt", today, null, false)
        s.createTask("Retro vorbereiten", kotlinx.datetime.LocalDate(2026, 11, 25), q["Cast-NG"], false)
        s.saveRecurrence(null, "Zeiten prüfen", null, 1, de.daywork.core.model.RepeatUnit.DAY, today, null, de.daywork.core.model.Pin.BOTTOM, "")
        s.addTimeEntry(null, "Abstimmung Kunde", q["Cast-NG"], Instant.parse("2026-11-24T07:10:00Z"), Instant.parse("2026-11-24T08:05:00Z"), false)
        s.addTimeEntry(null, "Lernvideo", q["Weiterbildung"], Instant.parse("2026-11-23T13:00:00Z"), Instant.parse("2026-11-23T14:10:00Z"), false)
        s.addTimeEntry(null, "Einkauf", null, Instant.parse("2026-11-24T09:30:00Z"), Instant.parse("2026-11-24T10:20:00Z"), false)
        Thread.sleep(500)
        Occurrences.tasksOn(s.ui.value.quests, today).first { it.task.title == "Testlauf mit Echtdaten" }.let {
            s.scheduleTask(it, de.daywork.core.projection.PlannedTime(kotlinx.datetime.LocalTime(13, 0), kotlinx.datetime.LocalTime(14, 30), 10))
        }
        Occurrences.tasksOn(s.ui.value.quests, kotlinx.datetime.LocalDate(2026, 11, 25)).first { it.task.title == "Retro vorbereiten" }.let {
            s.scheduleTask(it, de.daywork.core.projection.PlannedTime(kotlinx.datetime.LocalTime(9, 0), kotlinx.datetime.LocalTime(11, 0), 15))
        }
        Thread.sleep(300)
        Occurrences.tasksOn(s.ui.value.quests, today).firstOrNull { it.task.title == "Mapping-Tabelle prüfen" }?.let { s.startTimer(it) }
        Thread.sleep(300)
        f.clock.now = Instant.parse("2026-11-24T14:59:00Z")
        s.tick()
        Thread.sleep(300)
        return f
    }

    private fun shot(name: String, w: Int, h: Int, dark: Boolean, prepare: (AppState) -> Unit = {}, content: @androidx.compose.runtime.Composable (AppState) -> Unit) {
        val dir = out ?: return
        dir.mkdirs()
        val f = demo()
        prepare(f.state)
        runComposeUiTest {
            setContent { DayWorkTheme(dark = dark, appearance = f.state.ui.value.settings.appearance) { Box(Modifier.size(w.dp, h.dp).background(de.daywork.app.ui.theme.colors.bg)) { content(f.state) } } }
            waitForIdle()
            ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(dir, "$name.png"))
        }
    }

    /** The encryption section in every state, light and dark, at phone width. */
    @Test
    fun protection() {
        for (state in de.daywork.core.sync.crypto.ProtectionState.entries) for (dark in listOf(false, true)) {
            shot("protection-${state.name.lowercase()}-${if (dark) "dark" else "light"}", 400, 420, dark,
                prepare = { it.saveCredentials(de.daywork.app.TEST_CREDS); Thread.sleep(500) }) { s ->
                val ui = s.ui.value.let { u -> u.copy(protection = de.daywork.app.state.ProtectionUi(state, listOf("Laptop"), null, busy = false)) }
                androidx.compose.foundation.layout.Column(Modifier.padding(12.dp)) { de.daywork.app.ui.settings.ProtectionSection(ui, s) }
            }
        }
    }

    /** Pictures for docs/handbuch (demo data only), in the order the manual shows them; runs only with DAYWORK_MANUAL=<dir>. */
    @Test
    fun manual() {
        val dir = System.getenv("DAYWORK_MANUAL")?.let { File(it) } ?: return
        dir.mkdirs()
        val f = demo()
        val today = kotlinx.datetime.LocalDate(2026, 11, 24)
        fun pic(name: String, w: Int, h: Int, dark: Boolean = false, lastRoot: Boolean = false, content: @androidx.compose.runtime.Composable () -> Unit) = runComposeUiTest {
            setContent { DayWorkTheme(dark = dark) { Box(Modifier.size(w.dp, h.dp).background(de.daywork.app.ui.theme.colors.bg)) { content() } } }
            waitForIdle()
            val roots = onAllNodes(androidx.compose.ui.test.isRoot())
            val n = if (lastRoot) roots.fetchSemanticsNodes().size - 1 else 0
            ImageIO.write(roots[n].captureToImage().toAwtImage(), "png", File(dir, "$name.png"))
        }
        val s = f.state
        pic("01-today", 1024, 768) { AppShell(s) }
        pic("02-absence", 560, 780, lastRoot = true) { de.daywork.app.ui.dialogs.AbsenceDialog(null, today, onSave = {}, onVoid = {}, onDismiss = {}) }
        pic("03-quests", 1024, 768) { AppShell(s, initialArea = Area.QUESTS) }
        pic("04-quest-dialog", 560, 780, lastRoot = true) { de.daywork.app.ui.quests.QuestDialog(s.ui.value.quests.activeQuests.first(), s.ui.value, s) {} }
        val task = Occurrences.tasksOn(s.ui.value.quests, today).first { it.task.title == "Testlauf mit Echtdaten" }
        pic("05-task-dialog", 560, 780, lastRoot = true) {
            de.daywork.app.ui.tasks.TaskDialog(task, s.ui.value, s, de.daywork.app.ui.tasks.TaskActions.NONE, onRepeat = {}, onEntry = {}, onDismiss = {})
        }
        pic("06-plan", 1024, 768) { AppShell(s, initialArea = Area.PLAN) }
        pic("18-logtime", 560, 780, lastRoot = true) { de.daywork.app.ui.calendar.LogTimeDialog(s.ui.value, s, today) {} }
        pic("07-calendar", 1024, 768) { AppShell(s, initialArea = Area.CALENDAR) }
        pic("08-focus", 400, 768, dark = true) {
            val ui = s.ui.value
            de.daywork.app.ui.focus.FocusScreen(de.daywork.app.ui.focus.focusTask(ui.quests, ui.runningTimer, ui.today.date), ui, s, de.daywork.app.ui.tasks.TaskActions.NONE) {}
        }
        pic("09-review", 1024, 768) { de.daywork.app.ui.review.ReviewScreen(s.ui.value, true, initialWork = true) {} }
        pic("10-questreview", 1024, 768) { de.daywork.app.ui.review.QuestReviewScreen(s.ui.value, true) }
        pic("14-phone", 400, 768) { AppShell(s) }
        for ((name, layout) in listOf("15-tagesband" to de.daywork.app.settings.AppLayout.TAGESBAND, "16-cockpit" to de.daywork.app.settings.AppLayout.COCKPIT)) {
            s.updateSettings { it.copy(layout = layout) }; Thread.sleep(300)
            pic(name, 1024, 768) { AppShell(s) }
        }
        s.updateSettings { it.copy(layout = de.daywork.app.settings.AppLayout.CLASSIC) }; Thread.sleep(300)
        pic("17-yearbox", 1000, 250) {
            val u = s.ui.value
            de.daywork.app.ui.review.YearOverview(2026, de.daywork.app.ui.review.yearMonths(de.daywork.core.report.PeriodReport.of(u.projection, de.daywork.core.report.PeriodKind.YEAR, u.today.date, u.zone, u.now), u.today.date), u.settings.hourFormat, true) {}
        }
        s.importer.start(); s.importer.pick(importFiles); Thread.sleep(800)
        pic("11-import", 400, 768) { de.daywork.app.ui.transfer.ImportScreen(s.importer, importFiles, true) {} }
        pic("13-settings", 516, 660) { de.daywork.app.ui.settings.SettingsScreen(s.ui.value, s, "/tmp/x") {} }
    }

    /**
     * Pictures for Bastian's website (docs/website/screenshots), demo data only, at twice the pixel density.
     * Runs only with DAYWORK_WEBSITE=<dir>.
     */
    @Test
    fun website() {
        val dir = System.getenv("DAYWORK_WEBSITE")?.let { File(it) } ?: return
        dir.mkdirs()
        val f = demo()
        val s = f.state
        // A filled November: work days 2.–20. (8:00 ± a bit, office/home), a vacation, some focus time.
        val zone = s.ui.value.zone
        val q = s.ui.value.quests.activeQuests.associate { it.name to it.id }
        for (day in 2..20) {
            val d = kotlinx.datetime.LocalDate(2026, 11, day)
            if (d.dayOfWeek.ordinal >= 5 || day in 12..13) continue
            val startMin = 7 * 60 + 30 + (day * 7) % 50
            val len = 7 * 60 + 40 + (day * 13) % 70
            val a = kotlinx.datetime.LocalDateTime(d, kotlinx.datetime.LocalTime(startMin / 60, startMin % 60))
            val b = kotlinx.datetime.LocalDateTime(d, kotlinx.datetime.LocalTime((startMin + len + 40) / 60, (startMin + len + 40) % 60))
            val noon = kotlinx.datetime.LocalDateTime(d, kotlinx.datetime.LocalTime(12, 0))
            val back = kotlinx.datetime.LocalDateTime(d, kotlinx.datetime.LocalTime(12, 40))
            val place = if (day % 3 == 0) Place.HOME else Place.OFFICE
            s.addPast(a.toInstant(zone), noon.toInstant(zone), place)
            s.addPast(back.toInstant(zone), b.toInstant(zone), place)
            val fa = kotlinx.datetime.LocalDateTime(d, kotlinx.datetime.LocalTime(9, 0))
            val fb = kotlinx.datetime.LocalDateTime(d, kotlinx.datetime.LocalTime(10 + day % 2, 15))
            s.addTimeEntry(null, if (day % 2 == 0) "Datenmigration" else "Kapitel lesen", if (day % 2 == 0) q["Cast-NG"] else q["Weiterbildung"],
                fa.toInstant(zone), fb.toInstant(zone), false)
        }
        s.saveAbsence(null, de.daywork.core.model.AbsenceKind.VACATION, kotlinx.datetime.LocalDate(2026, 11, 12), kotlinx.datetime.LocalDate(2026, 11, 13), de.daywork.core.event.FullDay, true, "")
        Thread.sleep(1500)
        s.saveCredentials(de.daywork.app.TEST_CREDS)   // shows „Synchronisiert …“ (fake remote, no network)
        val until = System.currentTimeMillis() + 5000
        while (s.ui.value.sync.status?.lastSuccess == null && System.currentTimeMillis() < until) Thread.sleep(50)
        val scale = 2f
        fun pic(name: String, w: Int, h: Int, dark: Boolean = false, layout: de.daywork.app.settings.AppLayout = de.daywork.app.settings.AppLayout.CLASSIC, content: @androidx.compose.runtime.Composable () -> Unit) {
            s.updateSettings { it.copy(layout = layout) }; Thread.sleep(300)
            androidx.compose.ui.test.runDesktopComposeUiTest((w * scale).toInt(), (h * scale).toInt()) {
                setContent {
                    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(scale)) {
                        DayWorkTheme(dark = dark) { Box(Modifier.size(w.dp, h.dp).background(de.daywork.app.ui.theme.colors.bg)) { content() } }
                    }
                }
                waitForIdle()
                ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(dir, "$name.png"))
            }
        }
        val c = de.daywork.app.settings.AppLayout.CLASSIC; val r = de.daywork.app.settings.AppLayout.TAGESBAND; val k = de.daywork.app.settings.AppLayout.COCKPIT
        pic("desktop-1-klassisch-heute", 1280, 800, layout = c) { AppShell(s) }
        pic("desktop-2-cockpit-dunkel", 1280, 800, dark = true, layout = k) { AppShell(s) }
        pic("desktop-3-river-heute", 1280, 800, layout = r) { AppShell(s) }
        pic("desktop-4-planen-woche", 1280, 800, layout = c) { AppShell(s, initialArea = Area.PLAN) }
        pic("desktop-5-rueckblick-monat", 1280, 800, layout = c) { de.daywork.app.ui.review.ReviewScreen(s.ui.value, true, initialWork = true, initialKind = de.daywork.core.report.PeriodKind.MONTH) {} }
        pic("desktop-6-rueckblick-themen-dunkel", 1280, 800, dark = true, layout = c) { de.daywork.app.ui.review.QuestReviewScreen(s.ui.value, true) }
        pic("handy-1-river", 400, 860, layout = r) { AppShell(s) }
        pic("handy-2-cockpit-dunkel", 400, 860, dark = true, layout = k) { AppShell(s) }
        pic("tablet-1-cockpit", 1200, 800, layout = k) { AppShell(s) }
        pic("tablet-2-kalender-dunkel", 1200, 800, dark = true, layout = c) { AppShell(s, initialArea = Area.CALENDAR) }
    }

    @Test fun wideReviewYear() = shot("wide-review-year-light", 1000, 330, false) { s -> val u = s.ui.value; de.daywork.app.ui.review.YearOverview(2026, de.daywork.app.ui.review.yearMonths(de.daywork.core.report.PeriodReport.of(u.projection, de.daywork.core.report.PeriodKind.YEAR, u.today.date, u.zone, u.now), u.today.date), u.settings.hourFormat, true) {} }
    @Test fun bandShots() { shot("band-wide-light", 1000, 170, false) { de.daywork.app.ui.layout.DayBand(it.ui.value, false, {}) }; shot("band-phone-dark", 380, 90, true) { de.daywork.app.ui.layout.DayBand(it.ui.value, true, {}) } }
    @Test fun wideTagesband() { val l = { st: AppState -> st.updateSettings { it.copy(layout = de.daywork.app.settings.AppLayout.TAGESBAND) }; Thread.sleep(300) }; shot("wide-tagesband-light", 1280, 860, false, l) { AppShell(it) }; shot("wide-tagesband-dark", 1280, 860, true, l) { AppShell(it) } }
    @Test fun phoneTagesband() = shot("phone-tagesband-light", 400, 820, false, { st -> st.updateSettings { it.copy(layout = de.daywork.app.settings.AppLayout.TAGESBAND) }; Thread.sleep(300) }) { AppShell(it) }
    @Test fun cockpitTiles() = shot("cockpit-tiles-light", 900, 200, false) { u -> androidx.compose.foundation.layout.Row { de.daywork.app.ui.layout.DayRing(u.ui.value, 160.dp); de.daywork.app.ui.layout.WeekBarsTile(u.ui.value, false, {}, Modifier.padding(start = 24.dp).weight(1f)) } }
    @Test fun wideCockpit() { val l = { st: AppState -> st.updateSettings { it.copy(layout = de.daywork.app.settings.AppLayout.COCKPIT) }; Thread.sleep(300) }; shot("wide-cockpit-light", 1280, 900, false, l) { AppShell(it) }; shot("wide-cockpit-dark", 1280, 900, true, l) { AppShell(it) } }
    @Test fun phoneCockpit() = shot("phone-cockpit-light", 400, 820, false, { st -> st.updateSettings { it.copy(layout = de.daywork.app.settings.AppLayout.COCKPIT) }; Thread.sleep(300) }) { AppShell(it) }
    @Test fun tabletTagesband() = shot("tablet-tagesband-light", 800, 300, false, { st -> st.updateSettings { it.copy(layout = de.daywork.app.settings.AppLayout.TAGESBAND) }; Thread.sleep(300) }) { AppShell(it) }
    @Test fun phoneDark() = shot("phone-today-dark", 400, 820, true) { AppShell(it) }
    @Test fun phoneLight() = shot("phone-today-light", 400, 820, false) { AppShell(it) }
    @Test fun wideDark() = shot("wide-today-dark", 1200, 760, true) { AppShell(it) }
    @Test fun wideReview() = shot("wide-review-dark", 1200, 760, true) { de.daywork.app.ui.review.ReviewScreen(it.ui.value, true) {} }
    @Test fun widePlan() = shot("wide-plan-dark", 1280, 800, true) { AppShell(it, initialArea = Area.PLAN) }
    @Test fun wideCalendar() = shot("wide-calendar-dark", 1280, 800, true) { AppShell(it, initialArea = Area.CALENDAR) }
    @Test fun wideQuests() = shot("wide-quests-dark", 1280, 800, true) { AppShell(it, initialArea = Area.QUESTS) }
    @Test fun wideQuestsLight() = shot("wide-quests-light", 1280, 800, false) { AppShell(it, initialArea = Area.QUESTS) }
    @Test fun wideTodayLight() = shot("wide-today-light", 1280, 800, false) { AppShell(it) }
    @Test fun wideNachtragenMenu() {
        val dir = out ?: return
        dir.mkdirs()
        val f = demo()
        runComposeUiTest {
            setContent { DayWorkTheme(dark = true) { Box(Modifier.size(1280.dp, 800.dp).background(de.daywork.app.ui.theme.colors.bg)) { AppShell(f.state) } } }
            onNodeWithText("Erfassen").performClick()
            waitForIdle()
            onAllNodes(androidx.compose.ui.test.isRoot()).fetchSemanticsNodes().indices.forEach { i ->
                ImageIO.write(onAllNodes(androidx.compose.ui.test.isRoot())[i].captureToImage().toAwtImage(), "png", File(dir, "wide-nachtragen-dark-$i.png"))
            }
        }
    }
    @Test fun wideTodayRuhig() = shot("wide-today-ruhig-light", 1280, 800, false, { it.updateSettings { s -> s.copy(appearance = de.daywork.app.settings.Appearance.RUHIG) } }) { AppShell(it) }
    @Test fun wideQuestReview() = shot("wide-questreview-dark", 1280, 1000, true) { de.daywork.app.ui.review.QuestReviewScreen(it.ui.value, true) }
    @Test fun phonePlan() = shot("phone-plan-dark", 400, 820, true) { AppShell(it, initialArea = Area.PLAN) }
    @Test fun phoneCalendar() = shot("phone-calendar-light", 400, 820, false) { AppShell(it, initialArea = Area.CALENDAR) }
    @Test fun phoneQuests() = shot("phone-quests-dark", 400, 820, true) { AppShell(it, initialArea = Area.QUESTS) }
    @Test fun phoneFocus() = shot("phone-focus-dark", 400, 820, true) {
        val ui = it.ui.value
        de.daywork.app.ui.focus.FocusScreen(de.daywork.app.ui.focus.focusTask(ui.quests, ui.runningTimer, ui.today.date), ui, it,
            de.daywork.app.ui.tasks.TaskActions.NONE) {}
    }
    @Test fun phoneReview() = shot("phone-review-light", 400, 820, false) { de.daywork.app.ui.review.ReviewScreen(it.ui.value, false) {} }

    private val importFiles = FakeFiles(listOf(csv("Toggl_2024.csv",
        "User,Email,Client,Project,Task,Description,Billable,Start date,Start time,End date,End time,Duration,Tags",
        "M,m@x,,Arbeit,,,No,2024-02-13,08:00:00,2024-02-13,12:00:00,04:00:00,", "M,m@x,,Krank,,,No,2024-02-14,08:00:00,2024-02-14,16:00:00,08:00:00,",
        "M,m@x,,Arbeit,,,No,2024-11-25,08:00:00,2024-11-26,14:00:00,30:00:00,", "M,m@x,,Arbeit,,#Feiertag,No,2024-05-31,08:00:00,2024-05-31,12:00:00,04:00:00,")))

    @Test fun phoneImport() = shot("phone-import-light", 400, 900, false, { it.importer.start(); it.importer.pick(importFiles); Thread.sleep(800) }) { s ->
        de.daywork.app.ui.transfer.ImportScreen(s.importer, importFiles, true) {}
    }
    @Test fun wideImportMapping() = shot("wide-import-mapping-dark", 1100, 900, true, { it.importer.start(); it.importer.pick(importFiles); Thread.sleep(800); it.importer.toMapping() }) { s ->
        de.daywork.app.ui.transfer.ImportScreen(s.importer, importFiles, true) {}
    }

    @Test
    fun languages() {
        val dir = out ?: return
        for (l in listOf(de.daywork.app.format.Language.EN, de.daywork.app.format.Language.CS)) for ((size, w) in listOf("phone" to 400, "wide" to 1280)) {
            val f = demo()
            f.state.updateSettings { it.copy(language = l) }
            Thread.sleep(400)
            for (a in Area.entries) runComposeUiTest {
                setContent { de.daywork.app.platform.ProvideLanguage(l) { DayWorkTheme(dark = false) { Box(Modifier.size(w.dp, 800.dp).background(de.daywork.app.ui.theme.colors.bg)) { AppShell(f.state, initialArea = a) } } } }
                waitForIdle()
                ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(dir, "${l.tag}-$size-$a.png"))
            }
            runComposeUiTest {
                setContent { de.daywork.app.platform.ProvideLanguage(l) { DayWorkTheme(dark = false) { Box(Modifier.size(w.dp, 1000.dp).background(de.daywork.app.ui.theme.colors.bg)) {
                    de.daywork.app.ui.review.ReviewScreen(f.state.ui.value, size == "wide", initialWork = true) {}
                } } } }
                waitForIdle()
                ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(dir, "${l.tag}-$size-work.png"))
            }
        }
        de.daywork.app.format.Format.language = de.daywork.app.format.Language.DE
        java.util.Locale.setDefault(java.util.Locale.GERMAN)
    }

    @Test
    fun terms() {
        val dir = out ?: return
        dir.mkdirs()
        for (l in de.daywork.app.format.Language.entries) for (t in de.daywork.app.settings.Term.entries) for ((size, w) in listOf("phone" to 400, "wide" to 1000)) {
            val f = demo()
            f.state.updateSettings { it.copy(language = l, term = t) }
            Thread.sleep(400)
            for (a in Area.entries) runComposeUiTest {
                setContent { de.daywork.app.platform.ProvideLanguage(l) { DayWorkTheme(dark = false) { Box(Modifier.size(w.dp, 760.dp).background(de.daywork.app.ui.theme.colors.bg)) { AppShell(f.state, initialArea = a) } } } }
                waitForIdle()
                ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(dir, "term-${l.tag}-$t-$size-$a.png"))
            }
        }
        de.daywork.app.format.Format.language = de.daywork.app.format.Language.DE
        java.util.Locale.setDefault(java.util.Locale.GERMAN)
    }

    @Test
    fun reminderPopup() = reminderPopupShot("reminder-popup")

    /** The longest button texts (Czech) must fit the popup width. */
    @Test
    fun reminderPopupCzech() {
        if (out == null) return
        val locale = java.util.Locale.getDefault()
        de.daywork.app.format.Format.language = de.daywork.app.format.Language.CS
        java.util.Locale.setDefault(java.util.Locale.forLanguageTag("cs"))
        try {
            reminderPopupShot("reminder-popup-cs")
        } finally {
            de.daywork.app.format.Format.language = de.daywork.app.format.Language.DE
            java.util.Locale.setDefault(locale)
        }
    }

    private fun reminderPopupShot(name: String) = shot(name, 400, 118, true) { st ->
        val u = st.ui.value
        val now = Instant.parse("2026-11-25T07:45:00Z")
        val r = de.daywork.core.command.TaskReminders.due(u.projection, Instant.parse("2026-11-25T07:00:00Z"), now, u.zone).first()
        Box(Modifier.background(de.daywork.app.ui.theme.colors.surface)) { de.daywork.app.ui.tasks.ReminderRow(r, u, now, Modifier, {}, {}, {}) }
    }

    @Test
    fun plannedTimeForm() = shot("planned-time-phone", 340, 420, false) {
        androidx.compose.foundation.layout.Column(Modifier.background(de.daywork.app.ui.theme.colors.surface).padding(16.dp)) {
            de.daywork.app.ui.tasks.PlannedTimeForm(de.daywork.core.projection.PlannedTime(kotlinx.datetime.LocalTime(15, 30), kotlinx.datetime.LocalTime(17, 0), 10)).Content()
        }
    }

    @Test
    fun syncSettings() = shot("settings-sync-phone", 400, 1000, false) { s ->
        androidx.compose.foundation.layout.Column(Modifier.background(de.daywork.app.ui.theme.colors.bg)) { de.daywork.app.ui.settings.SyncSection(s.ui.value, s) }
    }

    @Test
    fun reports() {
        val dir = out ?: return
        for (l in de.daywork.app.format.Language.entries) {
            val f = demo()
            f.state.updateSettings { it.copy(language = l, reportName = "Max Mustermann") }
            f.state.saveAbsence(null, de.daywork.core.model.AbsenceKind.VACATION, kotlinx.datetime.LocalDate(2026, 11, 9), kotlinx.datetime.LocalDate(2026, 11, 11), de.daywork.core.event.FullDay, true, "")
            f.state.saveAbsence(null, de.daywork.core.model.AbsenceKind.CHILD_SICK, kotlinx.datetime.LocalDate(2026, 11, 12), kotlinx.datetime.LocalDate(2026, 11, 12),
                de.daywork.core.event.TimeRange(kotlinx.datetime.LocalTime(13, 0), kotlinx.datetime.LocalTime(15, 0)), false, "Bescheinigung liegt vor und wurde nachgereicht")
            Thread.sleep(600)
            val files = FakeFiles()
            runComposeUiTest {
                setContent { de.daywork.app.platform.ProvideLanguage(l) { DayWorkTheme(dark = true) {
                    de.daywork.app.ui.transfer.PdfExportDialog(f.state.ui.value, f.state, files, kotlinx.datetime.LocalDate(2026, 11, 24)) {}
                } } }
                waitForIdle()
                with(androidx.compose.ui.test.hasClickAction()) { onAllNodes(this and androidx.compose.ui.test.hasText("…", substring = true))[0] }.performClick()
                waitFor { files.saved != null }
            }
            File(dir, "report-${l.tag}.pdf").writeBytes(files.saved!!.third)
        }
        de.daywork.app.format.Format.language = de.daywork.app.format.Language.DE
        java.util.Locale.setDefault(java.util.Locale.GERMAN)
    }
}
