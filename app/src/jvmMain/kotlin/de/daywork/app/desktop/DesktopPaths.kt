package de.daywork.app.desktop

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

private fun isWindows(os: String) = os.startsWith("Windows", ignoreCase = true)

/**
 * Where the data lives: system property `daywork.dataDir` (development) → environment variable `DAYWORK_DATA_DIR`
 * (testing a packaged app without touching real data) → Windows: `data` next to the
 * portable EXE → Linux: `$XDG_DATA_HOME/DayWork`, else `~/.local/share/DayWork`.
 */
fun dataRoot(props: Map<String, String?>, env: Map<String, String?>, os: String, separator: Char = java.io.File.separatorChar): Path {
    props["daywork.dataDir"]?.let { return Path.of(it) }
    env["DAYWORK_DATA_DIR"]?.takeIf { it.isNotBlank() }?.let { return Path.of(it) }
    if (isWindows(os)) {
        val exe = props["jpackage.app-path"]
        if (exe != null) return Path.of(exe.substringBeforeLast(separator), "data")
        return Path.of(env["LOCALAPPDATA"] ?: env["USERPROFILE"] ?: ".", "DayWork")
    }
    env["XDG_DATA_HOME"]?.takeIf { it.isNotBlank() }?.let { return Path.of(it, "DayWork") }
    return Path.of(env["HOME"] ?: ".", ".local", "share", "DayWork")
}

/** [fallback]: the folder next to the portable EXE cannot be used; the app says so. */
data class DataRoot(val path: Path, val fallback: Boolean)

/**
 * [dataRoot], except that on Windows `data` next to the EXE must be writable and must not lie in a build folder (the next
 * build would wipe it); otherwise `%LOCALAPPDATA%/DayWork`.
 */
fun chooseDataRoot(
    props: Map<String, String?>, env: Map<String, String?>, os: String, separator: Char = java.io.File.separatorChar,
    writable: (Path) -> Boolean = ::isWritableFolder,
): DataRoot {
    val root = dataRoot(props, env, os, separator)
    val exe = props["jpackage.app-path"]
    val portable = isWindows(os) && exe != null && props["daywork.dataDir"] == null && env["DAYWORK_DATA_DIR"].isNullOrBlank()
    if (!portable) return DataRoot(root, false)
    val inBuild = exe.replace(separator, '/').contains("/build/compose/binaries/")
    if (!inBuild && writable(root)) return DataRoot(root, false)
    return DataRoot(dataRoot(props - "jpackage.app-path", env, os, separator), true)
}

/** Creates [dir] if needed and tries a file in it. */
internal fun isWritableFolder(dir: Path): Boolean = try {
    Files.createDirectories(dir)
    Files.delete(Files.createTempFile(dir, ".check", ".tmp"))
    true
} catch (_: IOException) {
    false
} catch (_: SecurityException) {
    false
}

/** One lock per user account, independent of the data folder (Bastian: the desktop app runs only once). */
fun lockFile(env: Map<String, String?>, os: String): Path {
    if (isWindows(os)) return Path.of(env["LOCALAPPDATA"] ?: env["USERPROFILE"] ?: ".", "DayWork", "daywork.lock")
    env["XDG_RUNTIME_DIR"]?.takeIf { it.isNotBlank() }?.let { return Path.of(it, "daywork.lock") }
    return Path.of(env["HOME"] ?: ".", ".local", "share", "DayWork", "daywork.lock")
}
