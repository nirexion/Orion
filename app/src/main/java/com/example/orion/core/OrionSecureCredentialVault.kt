package com.example.orion.core

import android.content.Context
import com.example.data.local.crypto.OrionKeystoreCrypto

/**
 * Hardware-backed AndroidKeyStore AES-256-GCM credential vault for ORION.
 * Stores user-entered AI model API keys, custom endpoint keys, and MCP bridge
 * secrets securely on-device using purpose-bound AAD envelopes (v2), while
 * transparently decrypting and upgrading any legacy v1 entries.
 */
class OrionSecureCredentialVault(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    fun saveApiKey(providerId: String, rawSecret: String): Boolean {
        val cleaned = rawSecret.trim()
        if (cleaned.isEmpty()) {
            clearApiKey(providerId)
            return true
        }
        val keyName = keyForProvider(providerId)
        val encoded = OrionKeystoreCrypto.encryptString(cleaned, aadForProvider(providerId))
            ?: return false
        return prefs.edit().putString(keyName, encoded).commit()
    }

    fun getApiKey(providerId: String): String? {
        val keyName = keyForProvider(providerId)
        val encoded = prefs.getString(keyName, null) ?: return null
        val aad = aadForProvider(providerId)
        val decrypted = OrionKeystoreCrypto.decryptString(
            encoded = encoded,
            aad = aad,
            allowLegacyNoAad = true
        ) ?: return null

        // Transparently re-encrypt legacy non-AAD entries to v2 envelope format
        if (OrionKeystoreCrypto.isLegacyEnvelope(encoded)) {
            val upgraded = OrionKeystoreCrypto.encryptString(decrypted, aad)
            if (upgraded != null) {
                prefs.edit().putString(keyName, upgraded).apply()
            }
        }
        return decrypted
    }

    fun hasApiKey(providerId: String): Boolean = !getApiKey(providerId).isNullOrBlank()

    fun getMaskedApiKey(providerId: String): String {
        val raw = getApiKey(providerId) ?: return "Not configured"
        if (raw.length <= 8) return "••••••••"
        return "${raw.take(4)}••••••${raw.takeLast(4)}"
    }

    fun clearApiKey(providerId: String) {
        prefs.edit().remove(keyForProvider(providerId)).apply()
    }

    fun listConfiguredProviders(): Set<String> {
        return prefs.all.keys
            .filter { it.startsWith(KEY_PREFIX) }
            .map { it.removePrefix(KEY_PREFIX) }
            .filter { hasApiKey(it) }
            .toSet()
    }

    /**
     * Returns whether the Android Keystore master key protecting this vault
     * is backed by secure hardware (TEE / StrongBox).
     */
    fun isHardwareBackedKeystore(): Boolean = OrionKeystoreCrypto.isHardwareBacked()

    private fun normalizeProvider(providerId: String): String =
        providerId.uppercase().trim()

    private fun keyForProvider(providerId: String): String =
        KEY_PREFIX + normalizeProvider(providerId)

    private fun aadForProvider(providerId: String): String =
        "orion.vault.${normalizeProvider(providerId)}.v2"

    companion object {
        private const val PREFS_NAME = "orion_encrypted_vault_prefs"
        private const val KEY_PREFIX = "enc_api_key_"
    }
}
