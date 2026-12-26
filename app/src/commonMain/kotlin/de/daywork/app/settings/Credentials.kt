package de.daywork.app.settings

import de.daywork.app.format.Texts
import de.daywork.core.sync.SmbTarget
import de.daywork.core.sync.SyncConfig
import de.daywork.core.sync.crypto.StoredProtection
import de.daywork.core.sync.sha256Hex
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Where to sync; exactly one at a time. */
enum class SyncTarget { WEBDAV, SMB, GOOGLE_DRIVE }

/** Target and login; only ever kept in a [SecretStore]. `toString()` never shows secrets. */
@Serializable
sealed interface SyncCredentials {
    val target: SyncTarget

    /** Identifies the place (server, share, account) without naming it; secrets do not matter. */
    fun placeId(): String = sha256Hex(place().encodeToByteArray()).take(16)

    /** For the settings screen. */
    fun withoutSecrets(): SyncCredentials

    fun encode(): ByteArray = json.encodeToString(serializer(), this).encodeToByteArray()

    @Serializable
    @SerialName("webdav")
    data class WebDav(val baseUrl: String, val user: String, val appPassword: String) : SyncCredentials {
        override val target get() = SyncTarget.WEBDAV
        override fun withoutSecrets() = copy(appPassword = "")
        override fun toString() = "WebDav(baseUrl=$baseUrl, user=$user)"

        fun toConfig(folder: String) = SyncConfig(baseUrl, user, appPassword, folder)
    }

    /** [share] may name folders below the share ("daten/team"). */
    @Serializable
    @SerialName("smb")
    data class Smb(val host: String, val share: String, val domain: String, val user: String, val password: String) : SyncCredentials {
        override val target get() = SyncTarget.SMB
        override fun withoutSecrets() = copy(password = "")

        fun toTarget(folder: String): SmbTarget {
            val parts = share.split('/', '\\').filter { it.isNotBlank() }
            return SmbTarget(host, parts.firstOrNull().orEmpty(), domain, user, password, (parts.drop(1) + folder).filter { it.isNotEmpty() }.joinToString("/"))
        }

        override fun toString() = "Smb(host=$host, share=$share, domain=$domain, user=$user)"
    }

    /** [refreshToken] is null on Android, where Google Play services hold the grant. */
    @Serializable
    @SerialName("google-drive")
    data class GoogleDrive(val account: String, val refreshToken: String?) : SyncCredentials {
        override val target get() = SyncTarget.GOOGLE_DRIVE
        override fun withoutSecrets() = copy(refreshToken = null)
        override fun toString() = "GoogleDrive(account=$account)"
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val kinds = setOf("webdav", "smb", "google-drive")

        /** Files of 1.0.x carry no type: they are WebDAV. */
        fun decode(bytes: ByteArray): CredentialsResult = try {
            val o = json.parseToJsonElement(bytes.decodeToString().trim()).jsonObject
            val type = o["type"]?.jsonPrimitive?.content
            when {
                type == null -> CredentialsResult.Found(json.decodeFromJsonElement(WebDav.serializer(), o))
                type in kinds -> CredentialsResult.Found(json.decodeFromJsonElement(serializer(), o))
                else -> CredentialsResult.Unknown
            }
        } catch (e: IllegalArgumentException) {   // includes SerializationException
            CredentialsResult.Damaged
        }
    }
}

sealed interface CredentialsResult {
    data class Found(val credentials: SyncCredentials) : CredentialsResult

    /** A target this version does not know; the stored entry stays untouched. */
    data object Unknown : CredentialsResult
    data object Damaged : CredentialsResult

    /** For the stores; null if damaged. */
    fun secretResult(): SecretResult? = when (this) {
        is Found -> SecretResult.Found(credentials)
        Unknown -> SecretResult.Unavailable(Texts.credentialsNewer)
        Damaged -> null
    }
}

private fun SyncCredentials.place(): String = when (this) {
    is SyncCredentials.WebDav -> "webdav " + baseUrl.trim().trimEnd('/').let { u ->
        // Scheme and host do not depend on upper and lower case, the path does.
        val path = u.indexOf('/', u.indexOf("://").let { if (it < 0) 0 else it + 3 })
        if (path < 0) u.lowercase() else u.take(path).lowercase() + u.drop(path)
    }
    is SyncCredentials.Smb -> "smb ${host.trim().lowercase()} ${share.split('/', '\\').filter { it.isNotBlank() }.joinToString("/").lowercase()}"
    is SyncCredentials.GoogleDrive -> "google-drive ${account.trim().lowercase()}"
}

enum class SecretStoreKind { ANDROID_KEYSTORE, LINUX_SECRET_SERVICE, WINDOWS_DPAPI, FALLBACK_FILE }

sealed interface SecretResult {
    data class Found(val credentials: SyncCredentials) : SecretResult
    data object Empty : SecretResult

    /** [reason] never contains secrets. */
    data class Unavailable(val reason: String) : SecretResult
}

/** Thrown by [SecretStore.save]/[SecretStore.clear]; the message never contains secrets. */
class SecretStoreException(message: String, cause: Throwable? = null) : Exception(message, cause)

internal fun StoredProtection.encode(): ByteArray = buildJsonObject {
    put("password", password)
    put("generation", generation)
}.toString().encodeToByteArray()

/** Null if damaged; the parser's message could quote the password and is dropped. */
internal fun decodeProtection(bytes: ByteArray): StoredProtection? = try {
    val o = Json.parseToJsonElement(bytes.decodeToString().trim()).jsonObject
    StoredProtection(o.getValue("password").jsonPrimitive.content, o.getValue("generation").jsonPrimitive.content)
} catch (e: IllegalArgumentException) {
    null
} catch (e: NoSuchElementException) {
    null
}

/**
 * Platform storage (Android Keystore, Secret Service, DPAPI, fallback file) for [SyncCredentials] and, in a slot of
 * its own, the sync encryption password.
 */
interface SecretStore {
    val kind: SecretStoreKind
    fun load(): SecretResult
    fun save(c: SyncCredentials)

    /** Forgets the login, not the encryption password. */
    fun clear()

    /** Null if there is none or it cannot be read. */
    fun loadProtection(): StoredProtection?

    /** Throws [SecretStoreException] like [save]. */
    fun saveProtection(p: StoredProtection)
    fun clearProtection()
}
