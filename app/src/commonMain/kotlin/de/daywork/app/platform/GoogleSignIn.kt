package de.daywork.app.platform

import de.daywork.app.settings.SyncCredentials

enum class SignInProblem {
    /** This build has no Google client (desktop: built without the client file). */
    NOT_CONFIGURED,

    /** Android without Google Play services. */
    NO_PLAY_SERVICES,
    OFFLINE,
    TIMEOUT,

    /** Google or the browser answer did not fit (wrong state, no refresh token, refused). */
    REFUSED,
}

sealed interface SignInResult {
    data class Ok(val credentials: SyncCredentials.GoogleDrive) : SignInResult
    data object Cancelled : SignInResult
    data class Failed(val problem: SignInProblem) : SignInResult
}

/** "Mit Google anmelden" per platform: browser with loopback on the desktop, Google Play services on Android. */
interface GoogleSignIn {
    /** Null if Google Drive can be offered, else why not. */
    val unavailable: SignInProblem?

    suspend fun signIn(): SignInResult

    /** @throws de.daywork.core.sync.google.SignInRequired if the grant is gone; RemoteException (offline) without network. */
    suspend fun accessToken(c: SyncCredentials.GoogleDrive, forceNew: Boolean = false): String

    /**
     * Ends the grant at Google – for ALL devices of this account (one grant per account and app). Not used when the credentials
     * are removed on one device; kept for a deliberate "withdraw everywhere".
     */
    suspend fun signOut(c: SyncCredentials.GoogleDrive)
}
