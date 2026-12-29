package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.local.crypto.OrionKeystoreCrypto
import com.example.orion.bridge.BridgeProviderType
import com.example.orion.bridge.ConversationOwnershipMode
import com.example.orion.bridge.ObservationCaptureMode
import com.example.orion.bridge.ScreenshotRetentionPolicy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.orionDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "orion_operating_preferences",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

/**
 * Operational settings & opaque provider conversation pointers ONLY.
 * Never stores chat transcripts or plaintext API secrets.
 *
 * Every preference written by [OrionPreferencesStore] is encrypted at rest via
 * [OrionKeystoreCrypto] (Android Keystore AES-256-GCM with per-key AAD binding)
 * inside `enc_<name>` entries. Legacy plaintext keys are read transparently
 * during upgrades and removed as soon as a setting is updated.
 */
data class OrionUserPreferences(
    val selectedModelId: String = BridgeProviderType.OPENAI.defaultModel,
    val selectedProfile: String = "PRO",
    val safetyPolicy: String = "AUTO_SAFE_CONFIRM_SENSITIVE",
    val autonomousMobileOperatorMode: Boolean = true,
    val voiceAutoSpeak: Boolean = false,
    val voiceSpeechRate: Float = 1.0f,
    val voicePitch: Float = 1.0f,
    val backendGatewayUrl: String = "",
    val optionalCloudSyncEnabled: Boolean = false,
    val memoryAutoCapture: Boolean = true,
    // Primary AI Bridge Configuration (ChatGPT / OpenAI primary default)
    val reasoningProviderId: String = BridgeProviderType.OPENAI.id,
    val reasoningModelId: String = BridgeProviderType.OPENAI.defaultModel,
    val reasoningEndpointUrl: String = BridgeProviderType.OPENAI.defaultEndpoint,
    val conversationOwnershipMode: String = ConversationOwnershipMode.PROVIDER_API_MANAGED.name,
    val enableStreamingResponses: Boolean = true,
    val observationCaptureMode: String = ObservationCaptureMode.AFTER_ACTION.code,
    val screenshotRetentionPolicy: String = ScreenshotRetentionPolicy.IMMEDIATE_AFTER_TRANSMIT.code,
    // Opaque provider-owned conversation pointers (preserved across restarts without duplicating history)
    val providerConversationId: String = "",
    val lastProviderResponseId: String = "",
    // Google Colab & SPIKE Configuration
    val colabNotebookUrl: String = "https://colab.research.google.com/",
    val spikeDriveRootPath: String = "/content/drive/MyDrive/SPIKE/teacher_student_v2",
    val maxRetryLimit: Int = 3,
    val preserveOriginalWeightsLock: Boolean = true,
    // Embedded Android MCP Server Configuration (Zero AI API Key Required)
    val mcpServerPort: Int = 8765,
    val mcpAddressName: String = "",
    val mcpPublicTunnelUrl: String = "",
    val mcpPublicBridgeEnabled: Boolean = false,
    val mcpRequireApprovalForSensitive: Boolean = true,
    val mcpScopeMode: String = "ENTIRE_SCREEN", // "ENTIRE_SCREEN" or "SELECTED_APP"
    val mcpTargetAppPackage: String = "",
    val mcpTargetAppLabel: String = "",
    val peerAiMcpServerName: String = "External AI MCP Server",
    val peerAiMcpServerUrl: String = "",
    // Universal Automation Platform: Autonomy, Privacy Consent, Theme & Independent SPIKE LLM
    val autonomyLevel: Int = 2, // 0..4
    val allowExternalScreenTransmission: Boolean = false,
    val themeMode: String = "DARK", // "DARK", "LIGHT", "SYSTEM"
    val spikeEndpointUrl: String = "http://127.0.0.1:8000/v1/chat/completions",
    val spikeModelId: String = "spike-local",
    val spikeContextTokenLimit: Int = 4096
)

class OrionPreferencesStore(private val context: Context) {

    private object Keys {
        val SELECTED_MODEL_ID = stringPreferencesKey("selected_model_id")
        val SELECTED_PROFILE = stringPreferencesKey("selected_profile")
        val SAFETY_POLICY = stringPreferencesKey("safety_policy")
        val AUTONOMOUS_OPERATOR_MODE = booleanPreferencesKey("autonomous_operator_mode")
        val VOICE_AUTO_SPEAK = booleanPreferencesKey("voice_auto_speak")
        val VOICE_SPEECH_RATE = floatPreferencesKey("voice_speech_rate")
        val VOICE_PITCH = floatPreferencesKey("voice_pitch")
        val BACKEND_GATEWAY_URL = stringPreferencesKey("backend_gateway_url")
        val CLOUD_SYNC_ENABLED = booleanPreferencesKey("cloud_sync_enabled")
        val MEMORY_AUTO_CAPTURE = booleanPreferencesKey("memory_auto_capture")
        val REASONING_PROVIDER_ID = stringPreferencesKey("reasoning_provider_id")
        val REASONING_MODEL_ID = stringPreferencesKey("reasoning_model_id")
        val REASONING_ENDPOINT_URL = stringPreferencesKey("reasoning_endpoint_url")
        val CONVERSATION_OWNERSHIP_MODE = stringPreferencesKey("conversation_ownership_mode")
        val ENABLE_STREAMING = booleanPreferencesKey("enable_streaming_responses")
        val OBSERVATION_CAPTURE_MODE = stringPreferencesKey("observation_capture_mode")
        val SCREENSHOT_RETENTION_POLICY = stringPreferencesKey("screenshot_retention_policy")
        val PROVIDER_CONVERSATION_ID = stringPreferencesKey("provider_conversation_id")
        val LAST_PROVIDER_RESPONSE_ID = stringPreferencesKey("last_provider_response_id")
        val COLAB_NOTEBOOK_URL = stringPreferencesKey("colab_notebook_url")
        val SPIKE_DRIVE_ROOT_PATH = stringPreferencesKey("spike_drive_root_path")
        val MAX_RETRY_LIMIT = intPreferencesKey("max_retry_limit")
        val PRESERVE_WEIGHTS_LOCK = booleanPreferencesKey("preserve_weights_lock")
        val MCP_SERVER_PORT = intPreferencesKey("mcp_server_port")
        val MCP_ADDRESS_NAME = stringPreferencesKey("mcp_address_name")
        val MCP_PUBLIC_TUNNEL_URL = stringPreferencesKey("mcp_public_tunnel_url")
        val MCP_PUBLIC_BRIDGE_ENABLED = booleanPreferencesKey("mcp_public_bridge_enabled")
        val MCP_REQUIRE_APPROVAL_SENSITIVE = booleanPreferencesKey("mcp_require_approval_sensitive")
        val MCP_SCOPE_MODE = stringPreferencesKey("mcp_scope_mode")
        val MCP_TARGET_APP_PACKAGE = stringPreferencesKey("mcp_target_app_package")
        val MCP_TARGET_APP_LABEL = stringPreferencesKey("mcp_target_app_label")
        val PEER_AI_MCP_SERVER_NAME = stringPreferencesKey("peer_ai_mcp_server_name")
        val PEER_AI_MCP_SERVER_URL = stringPreferencesKey("peer_ai_mcp_server_url")
        val AUTONOMY_LEVEL = intPreferencesKey("autonomy_level")
        val ALLOW_EXTERNAL_SCREEN_TRANSMISSION = booleanPreferencesKey("allow_external_screen_transmission")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val SPIKE_ENDPOINT_URL = stringPreferencesKey("spike_endpoint_url")
        val SPIKE_MODEL_ID = stringPreferencesKey("spike_model_id")
        val SPIKE_CONTEXT_TOKEN_LIMIT = intPreferencesKey("spike_context_token_limit")
    }

    private fun encKey(name: String): Preferences.Key<String> = stringPreferencesKey("enc_$name")
    private fun aadFor(name: String): String = "orion.prefs.$name.v2"

    private fun MutablePreferences.putEncryptedString(legacyKey: Preferences.Key<String>, value: String) {
        val ciphertext = OrionKeystoreCrypto.encryptString(value, aadFor(legacyKey.name))
            ?: throw IllegalStateException("Failed to encrypt preference '${legacyKey.name}' with Android Keystore.")
        this[encKey(legacyKey.name)] = ciphertext
        this.remove(legacyKey)
    }

    private fun MutablePreferences.putEncryptedBoolean(legacyKey: Preferences.Key<Boolean>, value: Boolean) {
        val ciphertext = OrionKeystoreCrypto.encryptString(value.toString(), aadFor(legacyKey.name))
            ?: throw IllegalStateException("Failed to encrypt preference '${legacyKey.name}' with Android Keystore.")
        this[encKey(legacyKey.name)] = ciphertext
        this.remove(legacyKey)
    }

    private fun MutablePreferences.putEncryptedInt(legacyKey: Preferences.Key<Int>, value: Int) {
        val ciphertext = OrionKeystoreCrypto.encryptString(value.toString(), aadFor(legacyKey.name))
            ?: throw IllegalStateException("Failed to encrypt preference '${legacyKey.name}' with Android Keystore.")
        this[encKey(legacyKey.name)] = ciphertext
        this.remove(legacyKey)
    }

    private fun MutablePreferences.putEncryptedFloat(legacyKey: Preferences.Key<Float>, value: Float) {
        val ciphertext = OrionKeystoreCrypto.encryptString(value.toString(), aadFor(legacyKey.name))
            ?: throw IllegalStateException("Failed to encrypt preference '${legacyKey.name}' with Android Keystore.")
        this[encKey(legacyKey.name)] = ciphertext
        this.remove(legacyKey)
    }

    private fun Preferences.getEncryptedString(legacyKey: Preferences.Key<String>): String? {
        val encrypted = this[encKey(legacyKey.name)]
        if (encrypted != null) {
            return OrionKeystoreCrypto.decryptString(encrypted, aadFor(legacyKey.name))
        }
        return this[legacyKey]
    }

    private fun Preferences.getEncryptedBoolean(legacyKey: Preferences.Key<Boolean>): Boolean? {
        val encrypted = this[encKey(legacyKey.name)]
        if (encrypted != null) {
            return OrionKeystoreCrypto.decryptString(encrypted, aadFor(legacyKey.name))?.toBooleanStrictOrNull()
        }
        return this[legacyKey]
    }

    private fun Preferences.getEncryptedInt(legacyKey: Preferences.Key<Int>): Int? {
        val encrypted = this[encKey(legacyKey.name)]
        if (encrypted != null) {
            return OrionKeystoreCrypto.decryptString(encrypted, aadFor(legacyKey.name))?.toIntOrNull()
        }
        return this[legacyKey]
    }

    private fun Preferences.getEncryptedFloat(legacyKey: Preferences.Key<Float>): Float? {
        val encrypted = this[encKey(legacyKey.name)]
        if (encrypted != null) {
            return OrionKeystoreCrypto.decryptString(encrypted, aadFor(legacyKey.name))?.toFloatOrNull()
        }
        return this[legacyKey]
    }

    val preferencesFlow: Flow<OrionUserPreferences> = context.orionDataStore.data
        .catch { err ->
            if (err is IOException) emit(emptyPreferences()) else throw err
        }
        .map { prefs ->
        OrionUserPreferences(
            selectedModelId = prefs.getEncryptedString(Keys.SELECTED_MODEL_ID)
                ?: BridgeProviderType.OPENAI.defaultModel,
            selectedProfile = prefs.getEncryptedString(Keys.SELECTED_PROFILE) ?: "PRO",
            safetyPolicy = prefs.getEncryptedString(Keys.SAFETY_POLICY) ?: "AUTO_SAFE_CONFIRM_SENSITIVE",
            autonomousMobileOperatorMode = prefs.getEncryptedBoolean(Keys.AUTONOMOUS_OPERATOR_MODE) ?: true,
            voiceAutoSpeak = prefs.getEncryptedBoolean(Keys.VOICE_AUTO_SPEAK) ?: false,
            voiceSpeechRate = prefs.getEncryptedFloat(Keys.VOICE_SPEECH_RATE) ?: 1.0f,
            voicePitch = prefs.getEncryptedFloat(Keys.VOICE_PITCH) ?: 1.0f,
            backendGatewayUrl = prefs.getEncryptedString(Keys.BACKEND_GATEWAY_URL) ?: "",
            optionalCloudSyncEnabled = prefs.getEncryptedBoolean(Keys.CLOUD_SYNC_ENABLED) ?: false,
            memoryAutoCapture = prefs.getEncryptedBoolean(Keys.MEMORY_AUTO_CAPTURE) ?: true,
            reasoningProviderId = prefs.getEncryptedString(Keys.REASONING_PROVIDER_ID)
                ?: BridgeProviderType.OPENAI.id,
            reasoningModelId = prefs.getEncryptedString(Keys.REASONING_MODEL_ID)
                ?: BridgeProviderType.OPENAI.defaultModel,
            reasoningEndpointUrl = prefs.getEncryptedString(Keys.REASONING_ENDPOINT_URL)
                ?: BridgeProviderType.OPENAI.defaultEndpoint,
            conversationOwnershipMode = prefs.getEncryptedString(Keys.CONVERSATION_OWNERSHIP_MODE)
                ?: ConversationOwnershipMode.PROVIDER_API_MANAGED.name,
            enableStreamingResponses = prefs.getEncryptedBoolean(Keys.ENABLE_STREAMING) ?: true,
            observationCaptureMode = prefs.getEncryptedString(Keys.OBSERVATION_CAPTURE_MODE)
                ?: ObservationCaptureMode.AFTER_ACTION.code,
            screenshotRetentionPolicy = prefs.getEncryptedString(Keys.SCREENSHOT_RETENTION_POLICY)
                ?: ScreenshotRetentionPolicy.IMMEDIATE_AFTER_TRANSMIT.code,
            providerConversationId = prefs.getEncryptedString(Keys.PROVIDER_CONVERSATION_ID) ?: "",
            lastProviderResponseId = prefs.getEncryptedString(Keys.LAST_PROVIDER_RESPONSE_ID) ?: "",
            colabNotebookUrl = prefs.getEncryptedString(Keys.COLAB_NOTEBOOK_URL)
                ?: "https://colab.research.google.com/",
            spikeDriveRootPath = prefs.getEncryptedString(Keys.SPIKE_DRIVE_ROOT_PATH)
                ?: "/content/drive/MyDrive/SPIKE/teacher_student_v2",
            maxRetryLimit = (prefs.getEncryptedInt(Keys.MAX_RETRY_LIMIT) ?: 3).coerceIn(1, 6),
            preserveOriginalWeightsLock = prefs.getEncryptedBoolean(Keys.PRESERVE_WEIGHTS_LOCK) ?: true,
            mcpServerPort = (prefs.getEncryptedInt(Keys.MCP_SERVER_PORT) ?: 8765).coerceIn(1024, 65535),
            mcpAddressName = prefs.getEncryptedString(Keys.MCP_ADDRESS_NAME) ?: "",
            mcpPublicTunnelUrl = prefs.getEncryptedString(Keys.MCP_PUBLIC_TUNNEL_URL) ?: "",
            mcpPublicBridgeEnabled = prefs.getEncryptedBoolean(Keys.MCP_PUBLIC_BRIDGE_ENABLED) ?: false,
            mcpRequireApprovalForSensitive = prefs.getEncryptedBoolean(Keys.MCP_REQUIRE_APPROVAL_SENSITIVE) ?: true,
            mcpScopeMode = prefs.getEncryptedString(Keys.MCP_SCOPE_MODE) ?: "ENTIRE_SCREEN",
            mcpTargetAppPackage = prefs.getEncryptedString(Keys.MCP_TARGET_APP_PACKAGE) ?: "",
            mcpTargetAppLabel = prefs.getEncryptedString(Keys.MCP_TARGET_APP_LABEL) ?: "",
            peerAiMcpServerName = prefs.getEncryptedString(Keys.PEER_AI_MCP_SERVER_NAME)
                ?: "External AI MCP Server",
            peerAiMcpServerUrl = prefs.getEncryptedString(Keys.PEER_AI_MCP_SERVER_URL) ?: "",
            autonomyLevel = (prefs.getEncryptedInt(Keys.AUTONOMY_LEVEL) ?: 2).coerceIn(0, 4),
            allowExternalScreenTransmission = prefs.getEncryptedBoolean(Keys.ALLOW_EXTERNAL_SCREEN_TRANSMISSION) ?: false,
            themeMode = prefs.getEncryptedString(Keys.THEME_MODE) ?: "DARK",
            spikeEndpointUrl = prefs.getEncryptedString(Keys.SPIKE_ENDPOINT_URL)
                ?: "http://127.0.0.1:8000/v1/chat/completions",
            spikeModelId = prefs.getEncryptedString(Keys.SPIKE_MODEL_ID) ?: "spike-local",
            spikeContextTokenLimit = (prefs.getEncryptedInt(Keys.SPIKE_CONTEXT_TOKEN_LIMIT) ?: 4096).coerceIn(512, 32768)
        )
    }

    /**
     * Eagerly migrates any pre-upgrade plaintext DataStore keys into AES-256-GCM
     * Keystore-encrypted `enc_<name>` entries and removes the plaintext copies
     * in a single atomic transaction. Safe to call repeatedly on startup.
     */
    suspend fun migrateLegacyPlaintextEntries() {
        val stringKeys = listOf(
            Keys.SELECTED_MODEL_ID,
            Keys.SELECTED_PROFILE,
            Keys.SAFETY_POLICY,
            Keys.BACKEND_GATEWAY_URL,
            Keys.REASONING_PROVIDER_ID,
            Keys.REASONING_MODEL_ID,
            Keys.REASONING_ENDPOINT_URL,
            Keys.CONVERSATION_OWNERSHIP_MODE,
            Keys.OBSERVATION_CAPTURE_MODE,
            Keys.SCREENSHOT_RETENTION_POLICY,
            Keys.PROVIDER_CONVERSATION_ID,
            Keys.LAST_PROVIDER_RESPONSE_ID,
            Keys.COLAB_NOTEBOOK_URL,
            Keys.SPIKE_DRIVE_ROOT_PATH,
            Keys.MCP_ADDRESS_NAME,
            Keys.MCP_PUBLIC_TUNNEL_URL,
            Keys.MCP_SCOPE_MODE,
            Keys.MCP_TARGET_APP_PACKAGE,
            Keys.MCP_TARGET_APP_LABEL,
            Keys.PEER_AI_MCP_SERVER_NAME,
            Keys.PEER_AI_MCP_SERVER_URL,
            Keys.THEME_MODE,
            Keys.SPIKE_ENDPOINT_URL,
            Keys.SPIKE_MODEL_ID
        )
        val booleanKeys = listOf(
            Keys.AUTONOMOUS_OPERATOR_MODE,
            Keys.VOICE_AUTO_SPEAK,
            Keys.CLOUD_SYNC_ENABLED,
            Keys.MEMORY_AUTO_CAPTURE,
            Keys.ENABLE_STREAMING,
            Keys.PRESERVE_WEIGHTS_LOCK,
            Keys.MCP_PUBLIC_BRIDGE_ENABLED,
            Keys.MCP_REQUIRE_APPROVAL_SENSITIVE,
            Keys.ALLOW_EXTERNAL_SCREEN_TRANSMISSION
        )
        val intKeys = listOf(
            Keys.MAX_RETRY_LIMIT,
            Keys.MCP_SERVER_PORT,
            Keys.AUTONOMY_LEVEL,
            Keys.SPIKE_CONTEXT_TOKEN_LIMIT
        )
        val floatKeys = listOf(
            Keys.VOICE_SPEECH_RATE,
            Keys.VOICE_PITCH
        )

        context.orionDataStore.edit { prefs ->
            stringKeys.forEach { key ->
                val legacy = prefs[key] ?: return@forEach
                if (prefs[encKey(key.name)] == null) {
                    prefs.putEncryptedString(key, legacy)
                } else {
                    prefs.remove(key)
                }
            }
            booleanKeys.forEach { key ->
                val legacy = prefs[key] ?: return@forEach
                if (prefs[encKey(key.name)] == null) {
                    prefs.putEncryptedBoolean(key, legacy)
                } else {
                    prefs.remove(key)
                }
            }
            intKeys.forEach { key ->
                val legacy = prefs[key] ?: return@forEach
                if (prefs[encKey(key.name)] == null) {
                    prefs.putEncryptedInt(key, legacy)
                } else {
                    prefs.remove(key)
                }
            }
            floatKeys.forEach { key ->
                val legacy = prefs[key] ?: return@forEach
                if (prefs[encKey(key.name)] == null) {
                    prefs.putEncryptedFloat(key, legacy)
                } else {
                    prefs.remove(key)
                }
            }
        }
    }

    suspend fun setReasoningProvider(
        providerId: String,
        modelId: String,
        endpointUrl: String,
        ownershipMode: ConversationOwnershipMode = ConversationOwnershipMode.PROVIDER_API_MANAGED,
        enableStreaming: Boolean = true
    ) {
        context.orionDataStore.edit { prefs ->
            val normalizedProvider = providerId.uppercase().trim()
            val previousProvider = prefs.getEncryptedString(Keys.REASONING_PROVIDER_ID)
            prefs.putEncryptedString(Keys.REASONING_PROVIDER_ID, normalizedProvider)
            prefs.putEncryptedString(Keys.REASONING_MODEL_ID, modelId.trim())
            prefs.putEncryptedString(Keys.REASONING_ENDPOINT_URL, endpointUrl.trim())
            prefs.putEncryptedString(Keys.SELECTED_MODEL_ID, modelId.trim())
            prefs.putEncryptedString(Keys.CONVERSATION_OWNERSHIP_MODE, ownershipMode.name)
            prefs.putEncryptedBoolean(Keys.ENABLE_STREAMING, enableStreaming)
            if (previousProvider != null && previousProvider != normalizedProvider) {
                prefs.putEncryptedString(Keys.PROVIDER_CONVERSATION_ID, "")
                prefs.putEncryptedString(Keys.LAST_PROVIDER_RESPONSE_ID, "")
            }
        }
    }

    suspend fun setConversationOwnershipMode(mode: ConversationOwnershipMode) {
        context.orionDataStore.edit { prefs ->
            prefs.putEncryptedString(Keys.CONVERSATION_OWNERSHIP_MODE, mode.name)
        }
    }

    suspend fun saveProviderConversationPointer(
        providerId: String,
        conversationId: String,
        lastResponseId: String
    ) {
        context.orionDataStore.edit { prefs ->
            val active = prefs.getEncryptedString(Keys.REASONING_PROVIDER_ID) ?: BridgeProviderType.OPENAI.id
            if (active.equals(providerId, ignoreCase = true)) {
                prefs.putEncryptedString(Keys.PROVIDER_CONVERSATION_ID, conversationId.trim())
                prefs.putEncryptedString(Keys.LAST_PROVIDER_RESPONSE_ID, lastResponseId.trim())
            }
        }
    }

    suspend fun setObservationPolicies(
        captureMode: ObservationCaptureMode,
        retentionPolicy: ScreenshotRetentionPolicy
    ) {
        context.orionDataStore.edit { prefs ->
            prefs.putEncryptedString(Keys.OBSERVATION_CAPTURE_MODE, captureMode.code)
            prefs.putEncryptedString(Keys.SCREENSHOT_RETENTION_POLICY, retentionPolicy.code)
        }
    }

    suspend fun setSpikeConfiguration(
        colabNotebookUrl: String,
        driveRootPath: String,
        maxRetries: Int,
        preserveWeightsLock: Boolean
    ) {
        context.orionDataStore.edit { prefs ->
            prefs.putEncryptedString(
                Keys.COLAB_NOTEBOOK_URL,
                colabNotebookUrl.trim().ifBlank { "https://colab.research.google.com/" }
            )
            prefs.putEncryptedString(
                Keys.SPIKE_DRIVE_ROOT_PATH,
                driveRootPath.trim().ifBlank { "/content/drive/MyDrive/SPIKE/teacher_student_v2" }
            )
            prefs.putEncryptedInt(Keys.MAX_RETRY_LIMIT, maxRetries.coerceIn(1, 6))
            prefs.putEncryptedBoolean(Keys.PRESERVE_WEIGHTS_LOCK, preserveWeightsLock)
        }
    }

    suspend fun setAutonomousMobileOperatorMode(enabled: Boolean) {
        context.orionDataStore.edit { prefs -> prefs.putEncryptedBoolean(Keys.AUTONOMOUS_OPERATOR_MODE, enabled) }
    }

    suspend fun setSelectedModel(modelId: String) {
        context.orionDataStore.edit { prefs -> prefs.putEncryptedString(Keys.SELECTED_MODEL_ID, modelId) }
    }

    suspend fun setSelectedProfile(profile: String) {
        context.orionDataStore.edit { prefs -> prefs.putEncryptedString(Keys.SELECTED_PROFILE, profile) }
    }

    suspend fun setSafetyPolicy(policy: String) {
        context.orionDataStore.edit { prefs -> prefs.putEncryptedString(Keys.SAFETY_POLICY, policy) }
    }

    suspend fun setVoiceSettings(autoSpeak: Boolean, speechRate: Float, pitch: Float) {
        context.orionDataStore.edit { prefs ->
            prefs.putEncryptedBoolean(Keys.VOICE_AUTO_SPEAK, autoSpeak)
            prefs.putEncryptedFloat(Keys.VOICE_SPEECH_RATE, speechRate.coerceIn(0.5f, 2.0f))
            prefs.putEncryptedFloat(Keys.VOICE_PITCH, pitch.coerceIn(0.5f, 2.0f))
        }
    }

    suspend fun setBackendConfiguration(gatewayUrl: String, cloudSyncEnabled: Boolean) {
        context.orionDataStore.edit { prefs ->
            prefs.putEncryptedString(Keys.BACKEND_GATEWAY_URL, gatewayUrl.trim())
            prefs.putEncryptedBoolean(Keys.CLOUD_SYNC_ENABLED, cloudSyncEnabled)
        }
    }

    suspend fun setMemoryAutoCapture(enabled: Boolean) {
        context.orionDataStore.edit { prefs -> prefs.putEncryptedBoolean(Keys.MEMORY_AUTO_CAPTURE, enabled) }
    }

    suspend fun setMcpServerConfiguration(
        port: Int,
        publicTunnelUrl: String,
        requireApprovalForSensitive: Boolean,
        addressName: String? = null
    ) {
        context.orionDataStore.edit { prefs ->
            prefs.putEncryptedInt(Keys.MCP_SERVER_PORT, port.coerceIn(1024, 65535))
            if (addressName != null) {
                prefs.putEncryptedString(Keys.MCP_ADDRESS_NAME, addressName.trim())
            }
            prefs.putEncryptedString(Keys.MCP_PUBLIC_TUNNEL_URL, publicTunnelUrl.trim())
            prefs.putEncryptedBoolean(Keys.MCP_REQUIRE_APPROVAL_SENSITIVE, requireApprovalForSensitive)
        }
    }

    suspend fun setMcpAddressAndLink(
        addressName: String,
        publicTunnelUrl: String
    ) {
        context.orionDataStore.edit { prefs ->
            prefs.putEncryptedString(Keys.MCP_ADDRESS_NAME, addressName.trim())
            prefs.putEncryptedString(Keys.MCP_PUBLIC_TUNNEL_URL, publicTunnelUrl.trim())
        }
    }

    suspend fun setMcpPublicBridgeEnabled(enabled: Boolean) {
        context.orionDataStore.edit { prefs ->
            prefs.putEncryptedBoolean(Keys.MCP_PUBLIC_BRIDGE_ENABLED, enabled)
        }
    }

    suspend fun setMcpWorkScope(
        scopeMode: String,
        targetAppPackage: String = "",
        targetAppLabel: String = ""
    ) {
        context.orionDataStore.edit { prefs ->
            val normalized = if (scopeMode == "SELECTED_APP" && targetAppPackage.isNotBlank()) {
                "SELECTED_APP"
            } else {
                "ENTIRE_SCREEN"
            }
            prefs.putEncryptedString(Keys.MCP_SCOPE_MODE, normalized)
            prefs.putEncryptedString(
                Keys.MCP_TARGET_APP_PACKAGE,
                if (normalized == "SELECTED_APP") targetAppPackage.trim() else ""
            )
            prefs.putEncryptedString(
                Keys.MCP_TARGET_APP_LABEL,
                if (normalized == "SELECTED_APP") targetAppLabel.trim() else ""
            )
        }
    }

    suspend fun setPeerAiMcpServer(serverName: String, serverUrl: String) {
        context.orionDataStore.edit { prefs ->
            prefs.putEncryptedString(
                Keys.PEER_AI_MCP_SERVER_NAME,
                serverName.trim().ifBlank { "External AI MCP Server" }
            )
            prefs.putEncryptedString(Keys.PEER_AI_MCP_SERVER_URL, serverUrl.trim())
        }
    }

    suspend fun setAutonomyLevel(level: Int) {
        context.orionDataStore.edit { prefs ->
            prefs.putEncryptedInt(Keys.AUTONOMY_LEVEL, level.coerceIn(0, 4))
        }
    }

    suspend fun setAllowExternalScreenTransmission(allowed: Boolean) {
        context.orionDataStore.edit { prefs ->
            prefs.putEncryptedBoolean(Keys.ALLOW_EXTERNAL_SCREEN_TRANSMISSION, allowed)
        }
    }

    suspend fun setThemeMode(mode: String) {
        val normalized = when (mode.uppercase().trim()) {
            "LIGHT" -> "LIGHT"
            "SYSTEM" -> "SYSTEM"
            else -> "DARK"
        }
        context.orionDataStore.edit { prefs ->
            prefs.putEncryptedString(Keys.THEME_MODE, normalized)
        }
    }

    suspend fun setSpikeInferenceSettings(
        endpointUrl: String,
        modelId: String,
        contextTokenLimit: Int
    ) {
        context.orionDataStore.edit { prefs ->
            prefs.putEncryptedString(
                Keys.SPIKE_ENDPOINT_URL,
                endpointUrl.trim().ifBlank { "http://127.0.0.1:8000/v1/chat/completions" }
            )
            prefs.putEncryptedString(Keys.SPIKE_MODEL_ID, modelId.trim().ifBlank { "spike-local" })
            prefs.putEncryptedInt(Keys.SPIKE_CONTEXT_TOKEN_LIMIT, contextTokenLimit.coerceIn(512, 32768))
        }
    }
}
