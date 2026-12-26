package de.daywork.app.ui.settings.sync

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import de.daywork.app.generated.resources.*
import de.daywork.app.platform.GoogleSignIn
import de.daywork.app.platform.SignInProblem
import de.daywork.app.platform.SignInResult
import de.daywork.app.settings.SyncCredentials
import de.daywork.app.state.SyncUi
import de.daywork.app.ui.theme.colors
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** The platform's sign-in, provided by the sync section (null: Google Drive cannot be used in this build). */
val LocalGoogleSignIn = staticCompositionLocalOf<GoogleSignIn?> { null }

/** Google Drive: "Mit Google anmelden", then Speichern as with the other targets. No password field, nothing typed. */
class GoogleDriveFields(sync: SyncUi, private val onEdit: () -> Unit) : TargetFields {
    private val stored = sync.saved as? SyncCredentials.GoogleDrive
    private var signedIn by mutableStateOf<SyncCredentials.GoogleDrive?>(null)
    private var busy by mutableStateOf(false)
    private var outcome by mutableStateOf<StringResource?>(null)

    override val authMessage get() = Res.string.sync_result_auth_google

    override fun draft(): (SyncCredentials?) -> SyncCredentials? {
        val fresh = signedIn
        return { s -> fresh ?: (s as? SyncCredentials.GoogleDrive) }
    }

    override fun saved() { signedIn = null }

    @Composable
    override fun Content() {
        val google = LocalGoogleSignIn.current
        val scope = rememberCoroutineScope()
        val why = if (google == null) SignInProblem.NOT_CONFIGURED else google.unavailable
        if (why != null) {
            Text(stringResource(problemText(why)), color = colors.negative)
            return
        }
        (signedIn ?: stored)?.let { Text(stringResource(Res.string.google_signed_in_as, it.account)) }
        OutlinedButton(enabled = !busy, onClick = {
            busy = true; outcome = null
            scope.launch {
                try {
                    when (val r = google!!.signIn()) {
                        is SignInResult.Ok -> { signedIn = r.credentials; onEdit() }
                        SignInResult.Cancelled -> outcome = Res.string.google_cancelled
                        is SignInResult.Failed -> outcome = problemText(r.problem)
                    }
                } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Unexpected (port busy, activity gone): say so, never crash the app or keep the button disabled.
                    outcome = problemText(SignInProblem.REFUSED)
                } finally {
                    busy = false
                }
            }
        }) { Text(stringResource(if (busy) Res.string.google_waiting else Res.string.google_sign_in)) }
        outcome?.let { Text(stringResource(it), color = colors.negative) }
        if (signedIn != null) Text(stringResource(Res.string.google_save_hint), color = colors.ink2, style = MaterialTheme.typography.bodySmall)
        Text(stringResource(Res.string.google_hint), color = colors.ink2, style = MaterialTheme.typography.bodySmall)
    }

    private fun problemText(p: SignInProblem) = when (p) {
        SignInProblem.NOT_CONFIGURED -> Res.string.google_not_configured
        SignInProblem.NO_PLAY_SERVICES -> Res.string.google_no_play
        SignInProblem.OFFLINE -> Res.string.google_offline
        SignInProblem.TIMEOUT -> Res.string.google_timeout
        SignInProblem.REFUSED -> Res.string.google_refused
    }
}
