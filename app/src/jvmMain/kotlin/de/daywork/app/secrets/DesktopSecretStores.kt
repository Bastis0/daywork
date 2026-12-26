package de.daywork.app.secrets

import de.daywork.app.settings.SecretStore
import de.daywork.core.sync.sha256Hex
import java.nio.file.Path

/**
 * Windows → DPAPI; Linux with `secret-tool` → Secret Service; otherwise the fallback file (with notice in the UI).
 * The keyring is shared by all data folders: only [standardRoot] uses the plain entry, any other folder (development,
 * tests) its own one. Otherwise a test would sync into the real share.
 */
fun desktopSecretStore(root: Path, os: String, standardRoot: Path, hasSecretTool: () -> Boolean = ::hasSecretTool): SecretStore = when {
    os.startsWith("Windows", ignoreCase = true) -> WindowsDpapiStore(root)
    hasSecretTool() -> LinuxSecretToolStore(entry = keyringEntry(root, standardRoot))
    else -> FallbackFileStore(root)
}

internal fun keyringEntry(root: Path, standardRoot: Path): String {
    fun real(p: Path) = runCatching { p.toRealPath() }.getOrElse { p.toAbsolutePath().normalize() }
    val folder = real(root)
    return if (folder == real(standardRoot)) "sync" else "sync-" + sha256Hex(folder.toString().encodeToByteArray()).take(16)
}
