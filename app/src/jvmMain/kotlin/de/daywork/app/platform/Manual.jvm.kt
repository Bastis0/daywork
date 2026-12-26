package de.daywork.app.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import de.daywork.app.desktop.openInBrowser
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object ManualFiles {
    /** The bundled manual from the classpath (see the handbuch task in app/build.gradle.kts). */
    fun html(): String = requireNotNull(ManualFiles::class.java.getResourceAsStream("/daywork/handbuch.html")) { "manual not bundled" }
        .use { it.readBytes().decodeToString() }

    /** Writes the manual where a browser can open it (a temp folder; it holds no user data). */
    fun write(html: String, dir: File): File {
        dir.mkdirs()
        return File(dir, "DayWork-Handbuch.html").also { it.writeText(html) }
    }

    /** Replaced in tests, so no browser opens. */
    var opener: (File) -> Unit = { openInBrowser(it.toURI().toString()) }
}

@Composable
actual fun ManualHost(onClose: () -> Unit) {
    LaunchedEffect(Unit) {
        val file = withContext(Dispatchers.IO) { ManualFiles.write(ManualFiles.html(), File(System.getProperty("java.io.tmpdir"), "daywork-handbuch")) }
        ManualFiles.opener(file)
        onClose()
    }
}
