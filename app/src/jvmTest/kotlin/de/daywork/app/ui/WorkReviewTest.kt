package de.daywork.app.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import de.daywork.app.ui.review.ReviewScreen
import de.daywork.core.model.Place
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

@OptIn(ExperimentalTestApi::class)
class WorkReviewTest {
    private fun t(s: String) = Instant.parse(s)

    private fun data(): UiFixture {
        val f = UiFixture()
        f.clock.now = t("2026-11-24T17:00:00Z")
        f.state.addPast(t("2026-11-24T07:02:00Z"), t("2026-11-24T09:15:00Z"), Place.OFFICE)
        f.state.addPast(t("2026-11-24T10:40:00Z"), t("2026-11-24T11:30:00Z"), Place.OFFICE)
        f.state.tick()
        Thread.sleep(400)
        return f
    }

    @Test
    fun switchingToYearShowsMonths() = runComposeUiTest {
        val f = data()
        var request: DialogRequest? = null
        show(1200) { ReviewScreen(f.state.ui.value, initialWork = true, wide = true) { request = it } }
        onNode(isSelectable() and hasText("Jahr")).performClick()
        onNode(hasScrollAction()).performScrollToNode(hasText("Jahr 2026"))
        onNode(hasContentDescription("Januar: ", substring = true) and hasClickAction()).assertExists()
        onNode(hasContentDescription("November: ", substring = true) and hasClickAction()).performClick()
        onNodeWithText("KW 48 · 23.–29. Nov").assertExists()
    }

    @Test
    fun yearBoxInMonthView() = runComposeUiTest {
        val f = data()
        show(1200) { ReviewScreen(f.state.ui.value, initialWork = true, wide = true) {} }
        onNode(hasScrollAction()).performScrollToNode(hasText("Jahr 2026"))
        onNodeWithText("Jahr 2026").assertExists()
        onNodeWithContentDescription("Dezember: ", substring = true).assertExists()
        onNodeWithContentDescription("noch offen", substring = true).assertExists()
        onNode(hasContentDescription("Februar: ", substring = true) and hasClickAction()).performClick()
        onNode(hasScrollAction()).performScrollToNode(hasText("Februar 2026"))
        onNodeWithText("Februar 2026").assertExists()
    }

    @Test
    fun expandDayShowsSectionsAndGaps() = runComposeUiTest {
        val f = data()
        var request: DialogRequest? = null
        show(1200) { ReviewScreen(f.state.ui.value, initialWork = true, wide = true) { request = it } }
        onNodeWithText("▸ Di 24.").performClick()
        onNodeWithText("Lücke 10:15–11:40 · 1:25").assertExists()
        onNodeWithText("08:02–10:15 · Büro · 2:13").assertExists()
        assertEquals(2, onAllNodes(hasText("✎ bearbeiten")).fetchSemanticsNodes().size)
    }

    @Test
    fun editOpensSectionDialog() = runComposeUiTest {
        val f = data()
        var request: DialogRequest? = null
        show(400) { ReviewScreen(f.state.ui.value, initialWork = true, wide = false) { request = it } }
        onNodeWithText("▸ Di 24. · Büro").performClick()
        onNodeWithText("08:02–10:15 · Büro · 2:13").assertExists()
        onAllNodes(hasText("✎ bearbeiten")).fetchSemanticsNodes().size.let { check(it == 2) }
        onAllNodes(hasText("✎ bearbeiten"))[0].performClick()
        assertEquals(f.state.ui.value.projection.sections.minBy { it.start }.id, (request as DialogRequest.Section).id)
    }

    @Test
    fun barsHaveDescriptions() = runComposeUiTest {
        val f = data()
        show(1200) { ReviewScreen(f.state.ui.value, initialWork = true, wide = true) {} }
        onNodeWithContentDescription("Di 24.: 3:03 von 8:00").assertExists()
    }
}
