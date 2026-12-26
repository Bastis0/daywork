package de.daywork.core.update

import java.io.File
import java.nio.file.Files
import java.security.SecureRandom
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer

class UpdateSignatureTest {
    private val b64 = Base64.getEncoder()
    private val pair = Ed25519KeyPairGenerator().apply { init(Ed25519KeyGenerationParameters(SecureRandom())) }.generateKeyPair()
    private val pub = b64.encodeToString((pair.public as Ed25519PublicKeyParameters).encoded)

    private fun sign(data: ByteArray) = Ed25519Signer().run {
        init(true, pair.private as Ed25519PrivateKeyParameters); update(data, 0, data.size); b64.encodeToString(generateSignature())
    }

    @Test
    fun acceptsOnlyTheSignedBytes() {
        val data = "latest".encodeToByteArray()
        val sig = sign(data)
        assertTrue(UpdateSignature.verify(data, sig, pub))
        assertFalse(UpdateSignature.verify("latesT".encodeToByteArray(), sig, pub))
        assertFalse(UpdateSignature.verify(data, sign("other".encodeToByteArray()), pub))
        assertFalse(UpdateSignature.verify(data, sig, ""))
        assertFalse(UpdateSignature.verify(data, "not base64!", pub))
        assertFalse(UpdateSignature.verify(data, sig, b64.encodeToString(ByteArray(5))))
        assertTrue(UpdateSignature.verify(data, "$sig\n", pub), "trailing newline of the .sig file")
    }

    @Test
    fun builtInKeyIsTheCommittedOne() {
        val committed = File("../packaging/release/update-public-key.txt").takeIf { it.exists() }?.readText()?.trim() ?: return
        kotlin.test.assertEquals(committed, UPDATE_PUBLIC_KEY)
    }

    /** The release script signs with openssl; the app must accept that. */
    @Test
    fun opensslSignatureVerifies() {
        val dir = Files.createTempDirectory("dw-sig").toFile()
        fun run(vararg cmd: String): ByteArray? = runCatching {
            val p = ProcessBuilder(*cmd).directory(dir).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            val out = p.inputStream.readBytes()
            if (p.waitFor() == 0) out else null
        }.getOrNull()
        try {
            if (run("openssl", "genpkey", "-algorithm", "ed25519", "-out", "k.pem") == null) { println("openssl missing: skipped"); return }
            File(dir, "m").writeBytes("{\"version\":\"9.9.9\"}".encodeToByteArray())
            assertTrue(run("openssl", "pkeyutl", "-sign", "-rawin", "-inkey", "k.pem", "-in", "m", "-out", "s") != null)
            val der = run("openssl", "pkey", "-in", "k.pem", "-pubout", "-outform", "DER")!!
            val raw = b64.encodeToString(der.copyOfRange(der.size - 32, der.size))
            assertTrue(UpdateSignature.verify(File(dir, "m").readBytes(), b64.encodeToString(File(dir, "s").readBytes()), raw))
        } finally {
            dir.deleteRecursively()
        }
    }
}
