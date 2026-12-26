package de.daywork.app.desktop

import de.daywork.app.platform.FilePort
import de.daywork.app.platform.PickedFile
import de.daywork.app.platform.SaveResult
import de.daywork.core.importer.Csv
import java.awt.EventQueue
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** The platform's file dialog (GTK on Linux, native on Windows). */
class DesktopFilePort : FilePort {
    override suspend fun openCsv(): List<PickedFile> {
        val files = dialog(FileDialog.LOAD) {
            it.isMultipleMode = true
            it.setFilenameFilter { _, name -> name.endsWith(".csv", ignoreCase = true) || name.endsWith(".txt", ignoreCase = true) }
        }
        return withContext(Dispatchers.IO) { files.map { f -> PickedFile(f.name, f.inputStream().use { it.readNBytes(Csv.MAX_BYTES + 1) }) } }
    }

    override suspend fun save(name: String, mime: String, bytes: ByteArray): SaveResult {
        val file = dialog(FileDialog.SAVE) { it.file = name }.firstOrNull() ?: return SaveResult.CANCELLED
        return withContext(Dispatchers.IO) { writeFile(withExtension(file, name), bytes) }
    }

    private suspend fun dialog(mode: Int, setup: (FileDialog) -> Unit): List<File> = suspendCancellableCoroutine { c ->
        EventQueue.invokeLater {
            val files = runCatching {
                FileDialog(Frame.getFrames().firstOrNull { it.isActive } ?: Frame.getFrames().firstOrNull { it.isVisible }, "DayWork", mode).run {
                    setup(this)
                    isVisible = true   // modal: returns when closed
                    this.files.toList().also { dispose() }
                }
            }
            c.resumeWith(files)
        }
    }
}

/** The user may type a name without extension; the suggestion's one is added unless that would hit another file. */
internal fun withExtension(file: File, suggested: String): File {
    val ext = suggested.substringAfterLast('.', "")
    if (ext.isEmpty() || file.extension.equals(ext, ignoreCase = true)) return file
    val named = File(file.parentFile, "${file.name}.$ext")
    return if (named.exists()) file else named   // the dialog only confirmed overwriting the typed name
}

/**
 * Writes next to the target first, so a full disk never leaves a half-written file under its name. A link keeps pointing
 * to its (replaced) target; permissions are those of the old file, or the user's usual ones.
 */
internal fun writeFile(file: File, bytes: ByteArray): SaveResult = try {
    val target = file.absoluteFile.toPath().let { if (Files.exists(it)) it.toRealPath() else it }
    val tmp = target.resolveSibling(".daywork${System.nanoTime()}.tmp")
    try {
        Files.write(tmp, bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
        if (Files.exists(target)) runCatching { Files.setPosixFilePermissions(tmp, Files.getPosixFilePermissions(target)) }
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING)
        SaveResult.SAVED
    } finally {
        Files.deleteIfExists(tmp)
    }
} catch (e: IOException) {
    SaveResult.FAILED
}
