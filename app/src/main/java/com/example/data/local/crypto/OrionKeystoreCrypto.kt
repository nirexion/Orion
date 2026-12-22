package com.example.data.local.crypto

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed Android Keystore AES-256-GCM helper shared across Orion's
 * encrypted local storage layer (SQLCipher passphrase, encrypted preferences,
 * and credential vault).
 *
 * Uses the existing key alias (`orion_agent_vault_aes256_v1`) so credentials
 * stored by earlier app versions remain accessible during upgrades.
 *
 * Fails closed: if Keystore encryption/decryption fails, methods return null
 * or false rather than falling back to plaintext storage.
 */
object OrionKeystoreCrypto {

    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    internal const val MASTER_KEY_ALIAS = "orion_agent_vault_aes256_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_IV_LENGTH = 12
    private const val GCM_TAG_BITS = 128
    private const val ENVELOPE_PREFIX_V2 = "v2:"

    private val secureRandom = SecureRandom()

    @Synchronized
    private fun getOrCreateMasterKey(): SecretKey? {
        return try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = keyStore.getKey(MASTER_KEY_ALIAS, null) as? SecretKey
            if (existing != null) return existing

            val keyGenerator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES,
                ANDROID_KEYSTORE
            )
            val builder = KeyGenParameterSpec.Builder(
                MASTER_KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)

            keyGenerator.init(builder.build())
            keyGenerator.generateKey()
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Encrypts [plaintext] bytes using AES-256-GCM with optional associated
     * authenticated data ([aad]) so ciphertexts cannot be transplanted between
     * different preference keys or storage domains.
     *
     * Returns Base64(`iv || ciphertext || tag`), prefixed with `v2:` when using AAD.
     */
    fun encryptBytes(plaintext: ByteArray, aad: String): String? {
        val key = getOrCreateMasterKey() ?: return null
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(plaintext)
            val combined = ByteArray(iv.size + ciphertext.size)
            System.arraycopy(iv, 0, combined, 0, iv.size)
            System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
            ENVELOPE_PREFIX_V2 + Base64.encodeToString(combined, Base64.NO_WRAP)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Decrypts an envelope produced by [encryptBytes] (v2 with AAD).
     * When [allowLegacyNoAad] is true, also attempts to decrypt pre-upgrade v1
     * Base64 envelopes stored without AAD (used strictly for vault upgrades).
     */
    fun decryptBytes(
        encoded: String,
        aad: String,
        allowLegacyNoAad: Boolean = false
    ): ByteArray? {
        val key = getOrCreateMasterKey() ?: return null
        return try {
            val isV2 = encoded.startsWith(ENVELOPE_PREFIX_V2)
            if (!isV2 && !allowLegacyNoAad) return null

            val b64Payload = if (isV2) encoded.removePrefix(ENVELOPE_PREFIX_V2) else encoded
            val combined = Base64.decode(b64Payload, Base64.NO_WRAP)
            if (combined.size <= GCM_IV_LENGTH) return null

            val iv = combined.copyOfRange(0, GCM_IV_LENGTH)
            val ciphertext = combined.copyOfRange(GCM_IV_LENGTH, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            if (isV2) {
                cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
            }
            cipher.doFinal(ciphertext)
        } catch (_: Exception) {
            null
        }
    }

    fun encryptString(plaintext: String, aad: String): String? =
        encryptBytes(plaintext.toByteArray(Charsets.UTF_8), aad)

    fun decryptString(
        encoded: String,
        aad: String,
        allowLegacyNoAad: Boolean = false
    ): String? {
        val bytes = decryptBytes(encoded, aad, allowLegacyNoAad) ?: return null
        return try {
            String(bytes, Charsets.UTF_8)
        } finally {
            bytes.fill(0)
        }
    }

    fun isLegacyEnvelope(encoded: String): Boolean = !encoded.startsWith(ENVELOPE_PREFIX_V2)

    fun generateRandomBytes(length: Int = 32): ByteArray {
        val bytes = ByteArray(length)
        secureRandom.nextBytes(bytes)
        return bytes
    }

    /**
     * Reports whether the master key resides inside secure hardware (TEE / StrongBox)
     * without exposing any key material.
     */
    fun isHardwareBacked(): Boolean {
        val key = getOrCreateMasterKey() ?: return false
        return try {
            val factory = SecretKeyFactory.getInstance(key.algorithm, ANDROID_KEYSTORE)
            val info = factory.getKeySpec(key, KeyInfo::class.java) as KeyInfo
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                info.securityLevel == KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT ||
                    info.securityLevel == KeyProperties.SECURITY_LEVEL_STRONGBOX
            } else {
                @Suppress("DEPRECATION")
                info.isInsideSecureHardware
            }
        } catch (_: Exception) {
            false
        }
    }
}
