package de.daywork.core.update

import java.util.Base64
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer

/**
 * Ed25519 check of `latest.json` against the public key built into the app (see core/build.gradle.kts).
 * Bouncy Castle: Android 8 has no Ed25519 and the bundled desktop runtime lacks jdk.crypto.ec.
 */
object UpdateSignature {
    fun verify(data: ByteArray, signatureBase64: String, publicKeyBase64: String = UPDATE_PUBLIC_KEY): Boolean = runCatching {
        val key = Base64.getDecoder().decode(publicKeyBase64.trim())
        val sig = Base64.getDecoder().decode(signatureBase64.trim())
        if (key.size != Ed25519PublicKeyParameters.KEY_SIZE) return false
        Ed25519Signer().run {
            init(false, Ed25519PublicKeyParameters(key, 0))
            update(data, 0, data.size)
            verifySignature(sig)
        }
    }.getOrDefault(false)
}
