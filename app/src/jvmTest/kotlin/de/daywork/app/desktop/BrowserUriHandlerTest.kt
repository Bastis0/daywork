package de.daywork.app.desktop

import kotlin.test.Test
import kotlin.test.assertEquals

/** Review 25.12.2026: links in the UI must go through openInBrowser (xdg-open under Wayland), not java.awt.Desktop. */
class BrowserUriHandlerTest {
    @Test
    fun linksGoThroughTheOwnOpener() {
        val opened = mutableListOf<String>()
        BrowserUriHandler { opened.add(it) }.openUri("https://github.com/Bastis0/daywork")
        assertEquals(listOf("https://github.com/Bastis0/daywork"), opened)
    }

    @Test
    fun notifiesAfterOpening() {
        val calls = mutableListOf<String>()
        BrowserUriHandler(onOpened = { calls += "opened" }, open = { calls.add(it) }).openUri("https://example.org")
        assertEquals(listOf("https://example.org", "opened"), calls)
    }

    @Test
    fun aFailedOpenIsNotAnnounced() {
        var announced = false
        BrowserUriHandler(onOpened = { announced = true }, open = { false }).openUri("https://example.org")
        assertEquals(false, announced)
    }
}
