package de.daywork.core.sync

import io.ktor.http.encodeURLPathPart

/** Where to sync. [baseUrl] is the user's WebDAV root, e.g. Nextcloud `…/remote.php/dav/files/<user>/`. */
data class SyncConfig(val baseUrl: String, val user: String, val appPassword: String, val folder: String = "DayWork") {
    /** Never shows the password. */
    override fun toString() = "SyncConfig(baseUrl=$baseUrl, user=$user, folder=$folder)"

    companion object {
        /** Prefilled example for the settings screen: only domain and user need changing. */
        const val EXAMPLE_URL = "https://cloud.example.com/remote.php/dav/files/BENUTZER/"

        fun nextcloudUrl(domain: String, user: String): String =
            "https://${domain.trim().trimEnd('/')}/remote.php/dav/files/${user.trim().encodeURLPathPart()}/"
    }
}
