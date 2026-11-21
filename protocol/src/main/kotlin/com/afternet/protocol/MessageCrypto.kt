package com.afternet.protocol

import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * Pure JVM ECDSA P-256 (secp256r1) cryptographic identity and message signing helpers.
 * Zero Android dependencies so the same verification rules execute on protocol JVM tests and Android devices.
 *
 * Signatures sign the UTF-8 lowercase hex string of [MessagePolicy.immutableDigest].
 * Unsigned v1 messages remain accepted for backward compatibility unless a key/signature pair is present,
 * in which case both must be valid.
 */
object MessageCrypto {
    const val ALGORITHM = "EC"
    const val CURVE = "secp256r1"
    const val SIGNATURE_ALG = "SHA256withECDSA"
    const val MAX_PUBLIC_KEY_B64_LEN = 256
    const val MAX_SIGNATURE_B64_LEN = 256
    private const val FINGERPRINT_HEX_LEN = 16

    fun generateKeyPair(): KeyPair {
        val gen = KeyPairGenerator.getInstance(ALGORITHM)
        gen.initialize(ECGenParameterSpec(CURVE))
        return gen.generateKeyPair()
    }

    fun encodePublicKey(publicKey: PublicKey): String =
        Base64.getEncoder().encodeToString(publicKey.encoded)

    fun encodePrivateKey(privateKey: PrivateKey): String =
        Base64.getEncoder().encodeToString(privateKey.encoded)

    fun decodePublicKey(base64: String): PublicKey {
        val bytes = Base64.getDecoder().decode(base64.trim())
        return KeyFactory.getInstance(ALGORITHM).generatePublic(X509EncodedKeySpec(bytes))
    }

    fun decodePrivateKey(base64: String): PrivateKey {
        val bytes = Base64.getDecoder().decode(base64.trim())
        return KeyFactory.getInstance(ALGORITHM).generatePrivate(PKCS8EncodedKeySpec(bytes))
    }

    /** Signs the canonical lowercase hex string from [MessagePolicy.immutableDigest] using SHA256withECDSA. */
    fun signDigest(privateKey: PrivateKey, immutableDigestHex: String): String {
        val sig = Signature.getInstance(SIGNATURE_ALG)
        sig.initSign(privateKey)
        sig.update(immutableDigestHex.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(sig.sign())
    }

    /** Verifies a signature over [immutableDigestHex]; returns false on any malformed input or mismatch. */
    fun verifySignature(publicKeyBase64: String, immutableDigestHex: String, signatureBase64: String): Boolean =
        runCatching {
            val trimmedKey = publicKeyBase64.trim()
            val trimmedSig = signatureBase64.trim()
            if (trimmedKey.isEmpty() || trimmedSig.isEmpty()) return false
            if (trimmedKey.length > MAX_PUBLIC_KEY_B64_LEN || trimmedSig.length > MAX_SIGNATURE_B64_LEN) return false
            val publicKey = decodePublicKey(trimmedKey)
            val sigBytes = Base64.getDecoder().decode(trimmedSig)
            val verifier = Signature.getInstance(SIGNATURE_ALG)
            verifier.initVerify(publicKey)
            verifier.update(immutableDigestHex.toByteArray(Charsets.UTF_8))
            verifier.verify(sigBytes)
        }.getOrDefault(false)

    /** 64-bit lowercase hex fingerprint of the decoded X.509 SPKI public key bytes, or null if invalid Base64. */
    fun keyFingerprint(publicKeyBase64: String): String? = runCatching {
        val trimmed = publicKeyBase64.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_PUBLIC_KEY_B64_LEN) return null
        val raw = Base64.getDecoder().decode(trimmed)
        if (raw.isEmpty()) return null
        val digest = MessageDigest.getInstance("SHA-256").digest(raw)
        digest.joinToString("") { "%02x".format(it) }.take(FINGERPRINT_HEX_LEN)
    }.getOrNull()
}
