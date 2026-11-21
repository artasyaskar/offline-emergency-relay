package com.afternet.storage

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.afternet.protocol.MessageCrypto
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec

/**
 * Persistent per-install ECDSA P-256 signing identity.
 *
 * On Android hardware (API 26–36), generates a non-exportable keypair inside `AndroidKeyStore`
 * (`afternet_device_ecdsa_p256`), so no private key material is stored in plaintext XML preferences.
 * When `AndroidKeyStore` is unavailable (e.g., local JVM/Robolectric test environments) or an existing
 * software key was already persisted before upgrade, falls back transparently to [MessageCrypto].
 */
class DeviceSigningKey private constructor(
    private val privateKey: PrivateKey,
    val publicKeyBase64: String,
    val keyFingerprint: String,
    val isKeystoreBacked: Boolean,
) {
    /** Returns `(senderPublicKeyBase64, signatureBase64)` over [immutableDigestHex]. */
    fun signDigest(immutableDigestHex: String): Pair<String, String> {
        val sig = Signature.getInstance(MessageCrypto.SIGNATURE_ALG)
        sig.initSign(privateKey)
        sig.update(immutableDigestHex.toByteArray(Charsets.UTF_8))
        val encoded = android.util.Base64.encodeToString(sig.sign(), android.util.Base64.NO_WRAP)
        return publicKeyBase64 to encoded
    }

    companion object {
        private const val PREFS_NAME = "afternet_prefs"
        private const val KEY_PUB_B64 = "device_sign_pub_b64"
        private const val KEY_PRIV_B64 = "device_sign_priv_b64"
        private const val KEY_KEYSTORE_BACKED = "device_sign_hw_keystore"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "afternet_device_ecdsa_p256"

        fun getOrCreate(context: Context): DeviceSigningKey {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val savedPub = prefs.getString(KEY_PUB_B64, null)
            val savedPriv = prefs.getString(KEY_PRIV_B64, null)

            // Preserve existing software keypair cleanly if created on an earlier build or Robolectric test.
            if (!savedPub.isNullOrBlank() && !savedPriv.isNullOrBlank()) {
                val restored = runCatching {
                    val priv = MessageCrypto.decodePrivateKey(savedPriv)
                    val fp = MessageCrypto.keyFingerprint(savedPub) ?: ""
                    DeviceSigningKey(priv, savedPub, fp, isKeystoreBacked = false)
                }.getOrNull()
                if (restored != null) return restored
            }

            // Prefer hardware/OS AndroidKeyStore on real Android devices (non-exportable private key).
            val keystoreBacked = tryGetOrCreateAndroidKeyStore(prefs, savedPub)
            if (keystoreBacked != null) return keystoreBacked

            // Pure-JVM fallback for test runners without AndroidKeyStore provider.
            val fresh: KeyPair = MessageCrypto.generateKeyPair()
            val pubB64 = MessageCrypto.encodePublicKey(fresh.public)
            val privB64 = MessageCrypto.encodePrivateKey(fresh.private)
            val fp = MessageCrypto.keyFingerprint(pubB64) ?: ""
            prefs.edit()
                .putString(KEY_PUB_B64, pubB64)
                .putString(KEY_PRIV_B64, privB64)
                .putBoolean(KEY_KEYSTORE_BACKED, false)
                .apply()
            return DeviceSigningKey(fresh.private, pubB64, fp, isKeystoreBacked = false)
        }

        private fun tryGetOrCreateAndroidKeyStore(
            prefs: android.content.SharedPreferences,
            savedPub: String?,
        ): DeviceSigningKey? = runCatching {
            val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            val kp: KeyPair = if (ks.containsAlias(KEYSTORE_ALIAS)) {
                val entry = ks.getEntry(KEYSTORE_ALIAS, null) as? KeyStore.PrivateKeyEntry
                val priv = entry?.privateKey
                val pub = entry?.certificate?.publicKey
                if (priv != null && pub != null) {
                    KeyPair(pub, priv)
                } else {
                    generateAndroidKeyStorePair()
                }
            } else {
                generateAndroidKeyStorePair()
            }
            val pubB64 = MessageCrypto.encodePublicKey(kp.public)
            val fp = MessageCrypto.keyFingerprint(pubB64) ?: ""
            if (savedPub != pubB64 || !prefs.getBoolean(KEY_KEYSTORE_BACKED, false) || prefs.contains(KEY_PRIV_B64)) {
                prefs.edit()
                    .putString(KEY_PUB_B64, pubB64)
                    .putBoolean(KEY_KEYSTORE_BACKED, true)
                    .remove(KEY_PRIV_B64)
                    .apply()
            }
            DeviceSigningKey(kp.private, pubB64, fp, isKeystoreBacked = true)
        }.getOrNull()

        private fun generateAndroidKeyStorePair(): KeyPair {
            val spec = KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY,
            )
                .setAlgorithmParameterSpec(ECGenParameterSpec(MessageCrypto.CURVE))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .build()
            val gen = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, KEYSTORE_PROVIDER)
            gen.initialize(spec)
            return gen.generateKeyPair()
        }
    }
}
