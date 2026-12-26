package de.daywork.app.desktop

import de.daywork.app.secrets.ProcessResult
import de.daywork.app.secrets.runProcess
import java.nio.file.Files
import java.nio.file.Path

/** Linux: `~/.config/autostart/daywork.desktop`; only for the AppImage (its path is stable, `$APPIMAGE`). */
class LinuxAutostart(private val configHome: Path, private val appImage: String?) : Autostart {
    private val file = configHome.resolve("autostart").resolve("daywork.desktop")
    override val supported get() = appImage != null
    override fun enabled() = Files.exists(file)

    override fun set(enabled: Boolean): Result<Unit> = runCatching {
        val exe = requireNotNull(appImage) { "not started from the AppImage" }
        if (enabled) {
            Files.createDirectories(file.parent)
            Files.writeString(
                file,
                "[Desktop Entry]\nType=Application\nName=DayWork\nExec=\"$exe\" --autostart\nX-GNOME-Autostart-enabled=true\n",
            )
        } else Files.deleteIfExists(file)
    }
}

/**
 * Windows: value `DayWork` under HKCU\…\Run via reg.exe. Java quotes arguments with spaces but does not escape
 * inner quotes, so they are passed as `\"` (MS C runtime rules) to store `"C:\…\DayWork.exe" --autostart`.
 */
class WindowsAutostart(private val exe: String?, private val run: (List<String>) -> ProcessResult = { runProcess(it, null) }) : Autostart {
    private val key = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run"
    override val supported get() = exe != null
    override fun enabled() = runCatching { run(listOf("reg", "query", key, "/v", "DayWork")).exitCode == 0 }.getOrDefault(false)

    override fun set(enabled: Boolean): Result<Unit> = runCatching {
        val path = requireNotNull(exe) { "no exe path" }
        val r = if (enabled) run(listOf("reg", "add", key, "/v", "DayWork", "/t", "REG_SZ", "/d", "\\\"$path\\\" --autostart", "/f"))
        else run(listOf("reg", "delete", key, "/v", "DayWork", "/f"))
        check(r.exitCode == 0 || !enabled) { "reg.exe failed (${r.exitCode})" }
    }
}

/** The autostart for this OS, from the environment. */
fun systemAutostart(os: String, env: Map<String, String?>, props: Map<String, String?>): Autostart =
    if (os.startsWith("Windows", ignoreCase = true)) WindowsAutostart(props["jpackage.app-path"])
    else LinuxAutostart(Path.of(env["XDG_CONFIG_HOME"]?.takeIf { it.isNotBlank() } ?: "${env["HOME"]}/.config"), env["APPIMAGE"])
