package de.daywork.app.desktop

import androidx.compose.ui.platform.UriHandler
import java.awt.Desktop
import java.net.URI

/** Opens [url] in the default browser: xdg-open on Linux (java.awt.Desktop is unreliable under Wayland), else the AWT desktop. False if neither started. */
fun openInBrowser(url: String, os: String = System.getProperty("os.name")): Boolean {
    if (os.startsWith("Linux")) {
        runCatching { ProcessBuilder("xdg-open", url).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start() }.onSuccess { return true }
    }
    return runCatching { Desktop.isDesktopSupported().also { if (it) Desktop.getDesktop().browse(URI(url)) } }.getOrDefault(false)
}

/** Links in the UI (LocalUriHandler) open through [openInBrowser] instead of Compose's java.awt.Desktop handler. */
class BrowserUriHandler(private val onOpened: () -> Unit = {}, private val open: (String) -> Boolean = { openInBrowser(it) }) : UriHandler {
    override fun openUri(uri: String) {
        if (open(uri)) onOpened()
    }
}
