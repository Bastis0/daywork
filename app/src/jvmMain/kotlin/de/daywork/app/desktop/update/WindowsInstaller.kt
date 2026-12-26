package de.daywork.app.desktop.update

import de.daywork.app.update.UpdateInstaller
import de.daywork.core.update.UpdateFile
import de.daywork.core.update.UpdatePlatform
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path as IoPath

/**
 * Portable Windows copy (`DayWork.exe`, `app`, `runtime`, `data` in one folder): unpacks the verified ZIP to
 * `.update\neu\`, and on restart a helper script swaps the program files while DayWork is closed. `data` is never touched.
 */
class WindowsInstaller(
    private val exe: Path,
    private val pid: Long,
    private val launch: (List<String>) -> Unit = ::launchDetached,
    private val exit: () -> Unit,
) : UpdateInstaller {
    private val prog: Path = exe.toAbsolutePath().parent
    private val work = prog.resolve(".update")
    private val staged = work.resolve("neu")
    private val script = work.resolve("update.cmd")
    private val marks = UpdateMarks(work)
    override val platform = UpdatePlatform.WINDOWS
    override val canInstall: Boolean get() = writable(prog)

    override fun downloadTarget(file: UpdateFile) = IoPath(work.resolve(file.name).toString())

    override suspend fun install(downloaded: IoPath, version: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            staged.toFile().deleteRecursively()
            Files.createDirectories(staged)
            val root = staged.toRealPath()
            ZipInputStream(Files.newInputStream(Path.of(downloaded.toString()))).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    val target = root.resolve(e.name).normalize()
                    require(target.startsWith(root) && target != root) { "entry outside the folder: ${e.name}" }
                    if (e.isDirectory) Files.createDirectories(target)
                    else { Files.createDirectories(target.parent); Files.copy(z, target) }
                }
            }
            val app = root.resolve("DayWork")
            require(Files.isRegularFile(app.resolve("DayWork.exe")) && Files.isDirectory(app.resolve("app")) && Files.isDirectory(app.resolve("runtime"))) { "unexpected ZIP layout" }
            Files.writeString(script, windowsUpdateScript(prog.toString(), app.toString(), version, pid).replace("\n", "\r\n"))
            true
        }.getOrElse {
            staged.toFile().deleteRecursively()
            false
        }.also { runCatching { Files.deleteIfExists(Path.of(downloaded.toString())) } }
    }

    /** Hands over to the helper script (it waits for this process to end) and ends DayWork. */
    override fun restart() {
        launch(listOf("cmd", "/c", "start", "\"DayWork-Update\"", "/min", "cmd", "/c", script.toString()))
        exit()
    }

    override fun confirmStarted(version: String) = marks.started(version)

    override fun failedUpdate(): String? = marks.takeFailed()
}

/**
 * The helper: waits for [pid] to end, keeps the old program files as `*.vorher`, copies the new ones from [staged],
 * starts DayWork and waits up to 90 s for its start mark (first starts on a scanned notebook are slow); without it
 * (or if copying fails) the old files come back and a `fehlgeschlagen-<v>` mark tells the old version.
 */
fun windowsUpdateScript(prog: String, staged: String, version: String, pid: Long): String {
    val marks = "$prog\\.update"
    return """
@echo off
chcp 65001 >nul
setlocal
set "PROG=$prog"
set "NEU=$staged"
set "MARKS=$marks"
:wait
tasklist /FI "PID eq $pid" 2>nul | find "$pid" >nul
if not errorlevel 1 (
  timeout /t 1 /nobreak >nul
  goto wait
)
del /f /q "%MARKS%\gestartet-$version" 2>nul
if exist "%PROG%\DayWork.exe.vorher" del /f /q "%PROG%\DayWork.exe.vorher"
if exist "%PROG%\DayWork-Handbuch.html.vorher" del /f /q "%PROG%\DayWork-Handbuch.html.vorher"
if exist "%PROG%\app.vorher" rmdir /s /q "%PROG%\app.vorher"
if exist "%PROG%\runtime.vorher" rmdir /s /q "%PROG%\runtime.vorher"
ren "%PROG%\DayWork.exe" DayWork.exe.vorher || goto failed
ren "%PROG%\app" app.vorher || goto restore
ren "%PROG%\runtime" runtime.vorher || goto restore
if exist "%PROG%\DayWork-Handbuch.html" ren "%PROG%\DayWork-Handbuch.html" DayWork-Handbuch.html.vorher
copy /y "%NEU%\DayWork.exe" "%PROG%\DayWork.exe" >nul || goto restore
robocopy "%NEU%\app" "%PROG%\app" /E /NFL /NDL /NJH /NJS /NP >nul
if errorlevel 8 goto restore
robocopy "%NEU%\runtime" "%PROG%\runtime" /E /NFL /NDL /NJH /NJS /NP >nul
if errorlevel 8 goto restore
if exist "%NEU%\DayWork-Handbuch.html" copy /y "%NEU%\DayWork-Handbuch.html" "%PROG%\DayWork-Handbuch.html" >nul
start "" "%PROG%\DayWork.exe"
set /a N=0
:check
if exist "%MARKS%\gestartet-$version" goto done
set /a N+=1
if %N% geq 90 goto rollback
timeout /t 1 /nobreak >nul
goto check
:rollback
taskkill /f /im DayWork.exe >nul 2>&1
timeout /t 2 /nobreak >nul
:restore
if exist "%PROG%\DayWork.exe.vorher" (
  del /f /q "%PROG%\DayWork.exe" 2>nul
  ren "%PROG%\DayWork.exe.vorher" DayWork.exe
)
if exist "%PROG%\app.vorher" (
  if exist "%PROG%\app" rmdir /s /q "%PROG%\app"
  ren "%PROG%\app.vorher" app
)
if exist "%PROG%\runtime.vorher" (
  if exist "%PROG%\runtime" rmdir /s /q "%PROG%\runtime"
  ren "%PROG%\runtime.vorher" runtime
)
if exist "%PROG%\DayWork-Handbuch.html.vorher" (
  del /f /q "%PROG%\DayWork-Handbuch.html" 2>nul
  ren "%PROG%\DayWork-Handbuch.html.vorher" DayWork-Handbuch.html
)
:failed
echo.>"%MARKS%\fehlgeschlagen-$version"
start "" "%PROG%\DayWork.exe"
goto end
:done
if exist "%MARKS%\neu" rmdir /s /q "%MARKS%\neu"
:end
endlocal
""".trimStart()
}
