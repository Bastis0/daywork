package de.daywork.app.desktop.update

import de.daywork.app.update.LinkOnlyInstaller
import de.daywork.app.update.UpdateInstaller
import de.daywork.core.update.UpdatePlatform
import java.nio.file.Files
import java.nio.file.Path

/** Picks how this copy updates itself: AppImage, portable Windows folder, or (unpackaged) only the link. */
fun desktopInstaller(props: Map<String, String?>, env: Map<String, String?>, os: String, pid: Long, exit: () -> Unit): UpdateInstaller {
    val windows = os.startsWith("Windows", ignoreCase = true)
    props["jpackage.app-path"]?.takeIf { windows && it.isNotBlank() }?.let { return WindowsInstaller(Path.of(it), pid, exit = exit) }
    env["APPIMAGE"]?.takeIf { !windows && it.isNotBlank() }?.let { return AppImageInstaller(Path.of(it), pid, exit = exit) }
    return LinkOnlyInstaller(if (windows) UpdatePlatform.WINDOWS else UpdatePlatform.LINUX)
}

/** Marks in [dir]: `gestartet-<v>` (written by the new version), `fehlgeschlagen-<v>` (written by a rollback). */
internal class UpdateMarks(private val dir: Path) {
    fun started(version: String) {
        runCatching { Files.createDirectories(dir); Files.writeString(dir.resolve("gestartet-$version"), "") }
    }

    fun takeFailed(): String? = runCatching {
        if (!Files.isDirectory(dir)) return null
        val f = Files.list(dir).use { s -> s.filter { it.fileName.toString().startsWith("fehlgeschlagen-") }.findFirst().orElse(null) } ?: return null
        Files.deleteIfExists(f)
        f.fileName.toString().removePrefix("fehlgeschlagen-")
    }.getOrNull()
}

/** True if a file can be created and removed in [dir]. */
internal fun writable(dir: Path): Boolean = runCatching {
    val probe = Files.createTempFile(dir, ".dw-probe", null)
    Files.delete(probe)
    true
}.getOrDefault(false)

/** Starts [cmd] without pipes to this process: they close when DayWork ends, and a later write would kill the child. */
internal fun launchDetached(cmd: List<String>) {
    ProcessBuilder(cmd).redirectInput(ProcessBuilder.Redirect.from(java.io.File(if (java.io.File.separatorChar == '\\') "NUL" else "/dev/null")))
        .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
}
