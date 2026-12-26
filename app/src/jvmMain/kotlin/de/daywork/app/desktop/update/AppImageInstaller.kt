package de.daywork.app.desktop.update

import de.daywork.app.update.UpdateInstaller
import de.daywork.core.update.UpdateFile
import de.daywork.core.update.UpdatePlatform
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path as IoPath

/**
 * Replaces the running AppImage under the same name (autostart and menu keep working); the old file stays as
 * `<name>.vorher`. Downloads and marks live in `.DayWork-update/` next to it.
 */
class AppImageInstaller(
    private val appImage: Path,
    private val pid: Long,
    private val launch: (List<String>) -> Unit = ::launchDetached,
    private val exit: () -> Unit,
) : UpdateInstaller {
    private val folder: Path = appImage.toAbsolutePath().parent
    private val work = folder.resolve(".DayWork-update")
    private val marks = UpdateMarks(work)
    override val platform = UpdatePlatform.LINUX
    override val canInstall: Boolean get() = Files.isWritable(appImage) && writable(folder)

    override fun downloadTarget(file: UpdateFile) = IoPath(work.resolve(file.name).toString())

    override suspend fun install(downloaded: IoPath, version: String): Boolean = withContext(Dispatchers.IO) {
        val new = Path.of(downloaded.toString())
        val backup = folder.resolve(appImage.fileName.toString() + ".vorher")
        runCatching {
            new.toFile().setExecutable(true, false)
            Files.move(appImage, backup, REPLACE_EXISTING, ATOMIC_MOVE)
            try {
                Files.move(new, appImage, ATOMIC_MOVE)
            } catch (e: Exception) {
                Files.move(backup, appImage, ATOMIC_MOVE)
                throw e
            }
            true
        }.getOrDefault(false)
    }

    /** Starts the new file once this process has ended (one DayWork per account), then ends this one. */
    override fun restart() {
        launch(listOf("sh", "-c", "while kill -0 $pid 2>/dev/null; do sleep 0.5; done; exec \"$1\"", "sh", appImage.toString()))
        exit()
    }

    override fun confirmStarted(version: String) = marks.started(version)

    override fun failedUpdate(): String? = marks.takeFailed()
}
