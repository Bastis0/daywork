package de.daywork.app.i18n

import androidx.compose.material3.Text
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import de.daywork.app.format.Format
import de.daywork.app.format.Language
import de.daywork.app.generated.resources.Res
import de.daywork.app.generated.resources.area_today
import de.daywork.app.generated.resources.import_open
import de.daywork.app.generated.resources.sync_conflicts
import de.daywork.app.platform.ProvideLanguage
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.jetbrains.compose.resources.pluralStringResource
import org.w3c.dom.Element

/** All languages have the same texts, with the same placeholders, really translated. */
class TranslationsTest {
    private val modules = listOf("app/src/commonMain/composeResources", "androidApp/src/main/res")

    /** key (plurals: key/quantity) → text */
    private fun texts(module: String, suffix: String): Map<String, String> {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("../$module/values$suffix/strings.xml")).documentElement
        val result = linkedMapOf<String, String>()
        for (i in 0 until root.childNodes.length) {
            val e = root.childNodes.item(i) as? Element ?: continue
            val name = e.getAttribute("name")
            if (e.tagName == "string") result[name] = e.textContent
            else e.getElementsByTagName("item").let { items ->
                for (j in 0 until items.length) (items.item(j) as Element).let { result["$name/${it.getAttribute("quantity")}"] = it.textContent }
            }
        }
        return result
    }

    private fun placeholders(s: String) = Regex("%\\d\\$[sd]").findAll(s).map { it.value }.toSortedSet()

    @AfterTest
    fun reset() {
        Format.language = Language.DE
        Locale.setDefault(Locale.GERMAN)
    }

    @Test
    fun sameKeysInAllLanguages() {
        for (m in modules) {
            fun keys(suffix: String) = texts(m, suffix).keys.map { it.substringBefore('/') }.toSortedSet()
            for (l in listOf("-en", "-cs")) assertEquals(keys(""), keys(l), "$m $l")
        }
    }

    @Test
    fun samePlaceholders() {
        for (m in modules) {
            val de = texts(m, "")
            for (l in listOf("-en", "-cs")) for ((k, v) in texts(m, l)) {
                val base = k.substringBefore('/')
                val german = de[k] ?: de["$base/other"] ?: de.getValue(base)
                // "one" may leave the number out ("jeden Tag").
                if (k.endsWith("/one")) assertTrue(placeholders(de.getValue("$base/other")).containsAll(placeholders(v)), "$l $k: $v")
                else assertEquals(placeholders(german), placeholders(v), "$l $k: $v")
            }
        }
    }

    @Test
    fun czechPluralsHaveOneFewManyOther() {
        val cs = texts(modules[0], "-cs").keys.filter { '/' in it }.groupBy({ it.substringBefore('/') }, { it.substringAfter('/') })
        assertTrue(cs.size >= 15)
        for ((k, q) in cs) assertEquals(setOf("one", "few", "many", "other"), q.toSet(), k)
    }

    /** Same word in both languages on purpose. */
    private val same = setOf(
        "settings_layout", "layout_cockpit",   // „Design“, „Cockpit“: the same word in en and cs
        "app_name", "planned_in", "sync_target_webdav", "sync_target_google", "ok", "ist_soll", "history_line", "conflict_section", "clock_24", "clock_12", "interval_15", "interval_60", "interval_120", "interval_240",
        "settings_desktop", "about_version", "about_author", "task_entry_line", "md_code", "import_field_tags", "import_rule", "timeline_entry", "cal_entry_desc",
        "chart_value", "layout_tagesband", "qr_task_times", "bar_desc", "col_diff", "qr_goal", "area_quests_mission", "area_quests_project", "group_quests_mission", "group_quests_project", "task_quest_project", "task_quest_mission",
        "quest_name", "quest_symbol", "quest_symbol_n", "theme_system", "area_plan", "sc_undo", "focus_label", "timeline_work", 
        "import_field_project", "stop", "action_stop", "export_menu", "import_column_none", "date", "col_date",
    )

    @Test
    fun noUntranslatedText() {
        val hits = modules.flatMap { m ->
            val de = texts(m, "")
            listOf("-en", "-cs").flatMap { l -> texts(m, l).filter { (k, v) -> k.substringBefore('/') !in same && v == de[k] && v.any { it.isLetter() } }.map { "$l ${it.key}: ${it.value}" } }
        }
        assertEquals(emptyList(), hits)
    }

    @Test
    fun noGermanLettersInTranslations() {
        for (m in modules) for ((k, v) in texts(m, "-en")) assertTrue(v.none { it in "äöüÄÖÜß„" }, "en $k: $v")
        for (m in modules) for ((k, v) in texts(m, "-cs")) assertTrue(v.none { it in "äöüÄÖÜß" }, "cs $k: $v")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun czechPluralExamples() = runComposeUiTest {
        setContent {
            ProvideLanguage(Language.CS) {
                androidx.compose.foundation.layout.Column { for (n in listOf(1, 2, 5)) Text(pluralStringResource(Res.plurals.sync_conflicts, n, n)) }
            }
        }
        for (t in listOf("⚠ 1 konflikt", "⚠ 2 konflikty", "⚠ 5 konfliktů")) onNodeWithText(t).assertExists()
    }

    // ---- Upper Palatine dialect: only some texts, the rest falls back to German ----

    private fun dialect(m: String) = texts(m, if (m.startsWith("android")) "-b+bar" else "-de-rQO")

    @Test
    fun dialectHasOnlyKnownKeysWithSamePlaceholders() {
        for (m in modules) {
            val de = texts(m, "")
            for ((k, v) in dialect(m)) assertEquals(placeholders(de[k] ?: error("unknown key $k")), placeholders(v), "$k: $v")
        }
        assertTrue(dialect(modules[0]).size > 200)
    }

    /** Reports go to the employer: their texts stay German. */
    @Test
    fun exportsStayGerman() {
        val exports = listOf("ExportDialog.kt", "PdfExportDialog.kt").flatMap { f ->
            Regex("Res\\.(?:string|plurals)\\.(\\w+)").findAll(File("../app/src/commonMain/kotlin/de/daywork/app/ui/transfer/$f").readText()).map { it.groupValues[1] }
        }.toSet()
        // Buttons of the dialogs themselves may be dialect.
        assertEquals(emptySet(), (dialect(modules[0]).keys intersect exports) - setOf("cancel", "close", "save", "ok", "period_prev", "period_next", "date_invalid"))
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun dialectFallsBackToGerman() = runComposeUiTest {
        setContent {
            ProvideLanguage(Language.BAR) {
                androidx.compose.foundation.layout.Column {
                    Text(org.jetbrains.compose.resources.stringResource(Res.string.area_today))
                    Text(org.jetbrains.compose.resources.stringResource(Res.string.import_open))
                    for (n in listOf(1, 2)) Text(pluralStringResource(Res.plurals.sync_conflicts, n, n))
                }
            }
        }
        for (t in listOf("Heit", "CSV importieren", "⚠ 1 Konflikt", "⚠ 2 Konflikte")) onNodeWithText(t).assertExists()
    }

    /** German devices must never get the dialect, whatever their region. */
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun germanRegionsStayGerman() {
        for (tag in listOf("de", "de-DE", "de-AT", "de-CH")) {
            Locale.setDefault(Locale.forLanguageTag(tag))
            runComposeUiTest {
                setContent { ProvideLanguage(Language.DE) { Text(org.jetbrains.compose.resources.stringResource(Res.string.area_today)) } }
                onNodeWithText("Heute").assertExists()
            }
        }
        // Back from the dialect to German.
        Locale.setDefault(Locale.forLanguageTag("de-QO"))
        runComposeUiTest {
            setContent { ProvideLanguage(Language.DE) { Text(org.jetbrains.compose.resources.stringResource(Res.string.area_today)) } }
            onNodeWithText("Heute").assertExists()
        }
    }

    @Test
    fun dialectIsNeverChosenByTheDevice() {
        assertEquals(Language.EN, de.daywork.app.format.resolveLanguage(null, "bar-DE"))
        assertEquals(Language.BAR, de.daywork.app.format.resolveLanguage(Language.BAR, "de-DE"))
    }

    @Test
    fun dialectUsesGermanDates() {
        Format.language = Language.BAR
        val d = kotlinx.datetime.LocalDate(2026, 11, 24)
        assertEquals("Dienstag, 24. November", Format.dayTitle(d))
        assertEquals("24.11.2026", Format.date(d))
        assertEquals("KW 48", Format.week(d))
        assertEquals("■ Afhäian", de.daywork.app.format.Texts.stop)
    }
}
