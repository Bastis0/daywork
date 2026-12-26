package de.daywork.core.sync

/** An SMB share; [host] may carry a port ("nas:1445"). */
data class SmbTarget(val host: String, val share: String, val domain: String, val user: String, val password: String, val folder: String = "DayWork") {
    /** Never shows the password. */
    override fun toString() = "SmbTarget(host=$host, share=$share, domain=$domain, user=$user, folder=$folder)"
}

/** [RemoteFs] over SMB 2.1 or newer. */
expect fun smbRemoteFs(target: SmbTarget): RemoteFs
