package de.daywork.app.update

import de.daywork.core.update.UpdateFile
import de.daywork.core.update.UpdatePlatform
import kotlinx.io.files.Path

/** What a platform can do with a verified package. Android and unpackaged runs: [canInstall] false, only the link. */
interface UpdateInstaller {
    val platform: UpdatePlatform

    /** True if this copy can replace itself (packaged and its folder writable). */
    val canInstall: Boolean

    /** Where the package for [file] is downloaded to. */
    fun downloadTarget(file: UpdateFile): Path

    /** Puts the verified package in place; false leaves the running version untouched. */
    suspend fun install(downloaded: Path, version: String): Boolean

    /** Starts the new version and ends this one. */
    fun restart()

    /** Marks that [version] started (the Windows helper waits for it). */
    fun confirmStarted(version: String)

    /** Version of an update that was rolled back because it did not start; returned once. */
    fun failedUpdate(): String?
}

/** Android and unpackaged desktop runs: check and link only. */
class LinkOnlyInstaller(override val platform: UpdatePlatform) : UpdateInstaller {
    override val canInstall = false
    override fun downloadTarget(file: UpdateFile) = Path(file.name)
    override suspend fun install(downloaded: Path, version: String) = false
    override fun restart() = Unit
    override fun confirmStarted(version: String) = Unit
    override fun failedUpdate(): String? = null
}
