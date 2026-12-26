package de.daywork.app.platform

import android.app.KeyguardManager
import android.os.Build
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Fingerprint, face or screen lock; without a screen lock there is nothing to ask. Create it in `onCreate`: after a
 * recreation of the activity the prompt still showing must find its callback again.
 */
class BiometricConfirm(private val activity: FragmentActivity) : ConfirmUser {
    private var waiting: CancellableContinuation<Boolean>? = null

    private val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = answer(true)

        // Final (cancelled, locked out). onAuthenticationFailed is not: the prompt stays for another try.
        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = answer(false)
    })

    private fun answer(ok: Boolean) {
        val c = waiting ?: return
        waiting = null
        c.resume(ok)
    }

    override suspend fun confirm(reason: String): Boolean {
        if (!activity.getSystemService(KeyguardManager::class.java).isDeviceSecure) return true
        answer(false)   // one question at a time
        return suspendCancellableCoroutine { c ->
            waiting = c
            c.invokeOnCancellation { waiting = null; prompt.cancelAuthentication() }
            val info = BiometricPrompt.PromptInfo.Builder().setTitle(reason)
            // Below Android 11 the older switch: not every combination of authenticators is supported there.
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT >= 30) info.setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
            else info.setDeviceCredentialAllowed(true)
            prompt.authenticate(info.build())
        }
    }
}
