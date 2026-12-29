package com.example.orion.cloud

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Signature
import java.security.spec.ECGenParameterSpec

/**
 * Generates and manages a non-exportable ECDSA P-256 device identity keypair
 * inside the Android Keystore for authenticating outbound WSS bridge handshakes.
 */
object OrionDeviceKeystoreIdentity {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "orion_device_identity_ec_p256"

    fun getOrCreatePublicKeyPem(): String? = runCatching {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        if (!ks.containsAlias(KEY_ALIAS)) {
            val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, KEYSTORE_PROVIDER)
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY,
            )
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .build()
            kpg.initialize(spec)
            kpg.generateKeyPair()
        }
        val cert = ks.getCertificate(KEY_ALIAS) ?: return null
        val encoded = Base64.encodeToString(cert.publicKey.encoded, Base64.NO_WRAP)
        "-----BEGIN PUBLIC KEY-----\n$encoded\n-----END PUBLIC KEY-----".take(1024)
    }.getOrNull()

    fun signChallenge(challenge: ByteArray): ByteArray? = runCatching {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val entry = ks.getEntry(KEY_ALIAS, null) as? KeyStore.PrivateKeyEntry ?: return null
        val sig = Signature.getInstance("SHA256withECDSA")
        sig.initSign(entry.privateKey)
        sig.update(challenge)
        sig.sign()
    }.getOrNull()
}
