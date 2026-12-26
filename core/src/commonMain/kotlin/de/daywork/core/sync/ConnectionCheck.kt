package de.daywork.core.sync

import kotlin.coroutines.cancellation.CancellationException

enum class ConnectionResult { OK, AUTH_FAILED, NOT_FOUND, OFFLINE, ERROR }

/** "Verbindung testen" in the settings. */
object ConnectionCheck {
    /**
     * Lists the WebDAV base itself ([baseRemote] built with an empty folder), so a sync folder that does not exist yet
     * is no error: the first sync creates it.
     */
    suspend fun check(baseRemote: RemoteFs): ConnectionResult = try {
        if (baseRemote.list("") == null) ConnectionResult.NOT_FOUND else ConnectionResult.OK
    } catch (e: CancellationException) {
        throw e
    } catch (e: RemoteException) {
        when {
            e.offline -> ConnectionResult.OFFLINE
            e.status == 404 -> ConnectionResult.NOT_FOUND
            e.status == 401 || e.status == 403 -> ConnectionResult.AUTH_FAILED
            else -> ConnectionResult.ERROR
        }
    } catch (e: Exception) {
        ConnectionResult.ERROR
    }
}
