package de.daywork.app.platform

import android.accounts.Account
import android.content.Context
import android.content.IntentSender
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import de.daywork.app.settings.SyncCredentials
import de.daywork.core.sync.RemoteException
import de.daywork.core.sync.google.DRIVE_FILE_SCOPE
import de.daywork.core.sync.google.SignInRequired
import de.daywork.core.sync.google.driveAccountEmail
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Android [GoogleSignIn] with Google Play services (`AuthorizationClient`): no refresh token in DayWork, Play services keep the
 * grant and hand out access tokens, also in the background (spike 9.9). The consent screen needs an activity: [consent].
 */
class AndroidGoogleSignIn(private val app: Context) : GoogleSignIn {
    /** Shows Google's consent screen and returns its result intent (null = cancelled); set by the visible activity. */
    @Volatile var consent: (suspend (IntentSender) -> android.content.Intent?)? = null

    private val scopes = listOf(Scope(DRIVE_FILE_SCOPE))
    private fun request(account: String?) = AuthorizationRequest.builder().setRequestedScopes(scopes)
        .apply { account?.let { setAccount(Account(it, "com.google")) } }.build()
    private val client get() = Identity.getAuthorizationClient(app)

    override val unavailable: SignInProblem?
        get() = if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(app) == ConnectionResult.SUCCESS) null else SignInProblem.NO_PLAY_SERVICES

    override suspend fun signIn(): SignInResult = try {
        var r = client.authorize(request(null)).await()
        if (r.hasResolution()) {
            val show = consent ?: return SignInResult.Failed(SignInProblem.REFUSED)
            val data = show(r.pendingIntent!!.intentSender) ?: return SignInResult.Cancelled
            r = client.getAuthorizationResultFromIntent(data)
        }
        val token = r.accessToken ?: return SignInResult.Failed(SignInProblem.REFUSED)
        SignInResult.Ok(SyncCredentials.GoogleDrive(driveAccountEmail(token), refreshToken = null))
    } catch (e: CancellationException) {
        throw e
    } catch (e: RemoteException) {
        SignInResult.Failed(if (e.offline) SignInProblem.OFFLINE else SignInProblem.REFUSED)
    } catch (e: ApiException) {
        // Status 16 = cancelled by the user; network problems come as 7.
        when (e.statusCode) {
            16 -> SignInResult.Cancelled
            7 -> SignInResult.Failed(SignInProblem.OFFLINE)
            else -> SignInResult.Failed(SignInProblem.REFUSED)
        }
    } catch (e: SignInRequired) {
        SignInResult.Failed(SignInProblem.REFUSED)
    }

    override suspend fun accessToken(c: SyncCredentials.GoogleDrive, forceNew: Boolean): String {
        val r = authorizeSilently(c)
        val token = r.accessToken ?: throw SignInRequired()
        if (!forceNew) return token
        // A token Google refused: drop it from the cache and ask again.
        runCatching { client.clearToken(ClearTokenRequest.builder().setToken(token).build()).await() }
        return authorizeSilently(c).accessToken ?: throw SignInRequired()
    }

    private suspend fun authorizeSilently(c: SyncCredentials.GoogleDrive): AuthorizationResult {
        val r = try {
            client.authorize(request(c.account)).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            throw if (e.statusCode == 7) RemoteException("google: no connection", offline = true, cause = e) else SignInRequired()
        }
        // Consent needed again (withdrawn in the Google account, or the account is gone): only in the app, not silently.
        if (r.hasResolution()) throw SignInRequired()
        return r
    }

    override suspend fun signOut(c: SyncCredentials.GoogleDrive) {
        runCatching { client.revokeAccess(RevokeAccessRequest.builder().setAccount(Account(c.account, "com.google")).setScopes(scopes).build()).await() }
    }
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}
