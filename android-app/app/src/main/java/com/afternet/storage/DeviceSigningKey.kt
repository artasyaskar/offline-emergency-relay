package com.afternet.storage

import android.content.Context
import com.afternet.protocol.MessageCrypto
import java.security.KeyPair

/**
 * Persistent per-install ECDSA P-256 signing identity stored in private app SharedPreferences
 * (excluded from OS cloud backups via res/xml rules).
 *
 * Uses pure JDK secp256r1 keys so signing and verification execute deterministically across
 * API 26-36 Android hardware and local JVM/Robolectric test runners.
 */
class DeviceSigningKey private constructor(
    private val keyPair: KeyPair,
    val publicKeyBase64: String,
    val keyFingerprint: String,
) {
    /** Returns `(senderPublicKeyBase64, signatureBase64)` over [immutableDigestHex]. */
    fun signDigest(immutableDigestHex: String): Pair<String, String> =
        publicKeyBase64 to MessageCrypto.signDigest(keyPair.private, immutableDigestHex)

    companion object {
        private const val PREFS_NAME = "afternet_prefs"
        private const val KEY_PUB_B64 = "device_sign_pub_b64"
        private const val KEY_PRIV_B64 = "device_sign_priv_b64"

        fun getOrCreate(context: Context): DeviceSigningKey {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val savedPub = prefs.getString(KEY_PUB_B64, null)
            val savedPriv = prefs.getString(KEY_PRIV_B64, null)
            if (!savedPub.isNullOrBlank() && !savedPriv.isNullOrBlank()) {
                val restored = runCatching {
                    val pub = MessageCrypto.decodePublicKey(savedPub)
                    val priv = MessageCrypto.decodePrivateKey(savedPriv)
                    val kp = KeyPair(pub, priv)
                    val fp = MessageCrypto.keyFingerprint(savedPub) ?: ""
                    DeviceSigningKey(kp, savedPub, fp)
                }.getOrNull()
                if (restored != null) return restored
            }

            val fresh = MessageCrypto.generateKeyPair()
            val pubB64 = MessageCrypto.encodePublicKey(fresh.public)
            val privB64 = MessageCrypto.encodePrivateKey(fresh.private)
            val fp = MessageCrypto.keyFingerprint(pubB64) ?: ""
            prefs.edit()
                .putString(KEY_PUB_B64, pubB64)
                .putString(KEY_PRIV_B64, privB64)
                .apply()
            return DeviceSigningKey(fresh, pubB64, fp)
        }
    }
}
