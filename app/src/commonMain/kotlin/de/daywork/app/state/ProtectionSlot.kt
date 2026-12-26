package de.daywork.app.state

import de.daywork.app.format.Texts
import de.daywork.app.settings.SecretStore
import de.daywork.app.settings.SecretStoreException
import de.daywork.core.store.AtomicFile
import de.daywork.core.sync.crypto.ProtectionSecret
import de.daywork.core.sync.crypto.StoredProtection
import kotlin.concurrent.Volatile
import kotlinx.io.IOException
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

/**
 * The password lives in the secret store; the seen generation, which is not secret, in `<root>/protection-seen`. So a
 * password slot that cannot be read still leaves a device that knows about protection: it asks for the password and
 * never syncs plain.
 */
internal class ProtectionSlot(private val secrets: SecretStore, root: Path) : ProtectionSecret {
    private val seenFile = Path(root, "protection-seen")

    /** Loading may start a process (Linux): kept once read. */
    @Volatile
    var cached: StoredProtection? = null
        private set

    @Volatile
    private var looked = false

    /**
     * A device that never saw protection asks the store only once. One that did keeps asking while it has nothing (e.g.
     * a keyring still locked at autostart); [save] writes the seen file first, so no password goes unnoticed.
     */
    override fun load(): StoredProtection? {
        cached?.let { return it }
        if (looked && !SystemFileSystem.exists(seenFile)) return null
        return secrets.loadProtection().also { cached = it; looked = true }
    }

    override fun save(p: StoredProtection) {
        // First: if the secret store fails now, the device still knows about protection.
        saveSeenGeneration(p.generation)
        secrets.saveProtection(p)
        cached = p
    }

    override fun seenGeneration(): String? {
        if (!SystemFileSystem.exists(seenFile)) return null
        // There but unreadable or empty: still "has seen protection".
        return runCatching { AtomicFile.readOrNull(seenFile)?.decodeToString()?.trim() }.getOrNull()?.ifEmpty { null } ?: "?"
    }

    override fun saveSeenGeneration(generation: String) = AtomicFile.write(seenFile, generation.encodeToByteArray())

    override fun clear() {
        secrets.clearProtection()
        cached = null
        try {
            SystemFileSystem.delete(seenFile, mustExist = false)
        } catch (e: IOException) {
            throw SecretStoreException(Texts.credentialsNotSaved, e)
        }
    }
}
