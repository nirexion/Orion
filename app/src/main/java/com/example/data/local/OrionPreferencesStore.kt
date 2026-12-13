package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.orion.bridge.BridgeProviderType
import com.example.orion.bridge.ConversationOwnershipMode
import com.example.orion.bridge.ObservationCaptureMode
import com.example.orion.bridge.ScreenshotRetentionPolicy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.orionDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "orion_operating_preferences"
)

/**
 * Operational settings & opaque provider conversation pointers ONLY.
 * Never stores chat transcripts or plaintext API secrets.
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
    val mcpAddressName: String = "orion.open",
    val mcpPublicTunnelUrl: String = "",
    val mcpRequireApprovalForSensitive: Boolean = false,
    val mcpScopeMode: String = "ENTIRE_SCREEN", // "ENTIRE_SCREEN" or "SELECTED_APP"
    val mcpTargetAppPackage: String = "",
    val mcpTargetAppLabel: String = ""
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
        val MCP_REQUIRE_APPROVAL_SENSITIVE = booleanPreferencesKey("mcp_require_approval_sensitive")
        val MCP_SCOPE_MODE = stringPreferencesKey("mcp_scope_mode")
        val MCP_TARGET_APP_PACKAGE = stringPreferencesKey("mcp_target_app_package")
        val MCP_TARGET_APP_LABEL = stringPreferencesKey("mcp_target_app_label")
    }

    val preferencesFlow: Flow<OrionUserPreferences> = context.orionDataStore.data.map { prefs ->
        OrionUserPreferences(
            selectedModelId = prefs[Keys.SELECTED_MODEL_ID] ?: BridgeProviderType.OPENAI.defaultModel,
            selectedProfile = prefs[Keys.SELECTED_PROFILE] ?: "PRO",
            safetyPolicy = prefs[Keys.SAFETY_POLICY] ?: "AUTO_SAFE_CONFIRM_SENSITIVE",
            autonomousMobileOperatorMode = prefs[Keys.AUTONOMOUS_OPERATOR_MODE] ?: true,
            voiceAutoSpeak = prefs[Keys.VOICE_AUTO_SPEAK] ?: false,
            voiceSpeechRate = prefs[Keys.VOICE_SPEECH_RATE] ?: 1.0f,
            voicePitch = prefs[Keys.VOICE_PITCH] ?: 1.0f,
            backendGatewayUrl = prefs[Keys.BACKEND_GATEWAY_URL] ?: "",
            optionalCloudSyncEnabled = prefs[Keys.CLOUD_SYNC_ENABLED] ?: false,
            memoryAutoCapture = prefs[Keys.MEMORY_AUTO_CAPTURE] ?: true,
            reasoningProviderId = prefs[Keys.REASONING_PROVIDER_ID] ?: BridgeProviderType.OPENAI.id,
            reasoningModelId = prefs[Keys.REASONING_MODEL_ID] ?: BridgeProviderType.OPENAI.defaultModel,
            reasoningEndpointUrl = prefs[Keys.REASONING_ENDPOINT_URL]
                ?: BridgeProviderType.OPENAI.defaultEndpoint,
            conversationOwnershipMode = prefs[Keys.CONVERSATION_OWNERSHIP_MODE]
                ?: ConversationOwnershipMode.PROVIDER_API_MANAGED.name,
            enableStreamingResponses = prefs[Keys.ENABLE_STREAMING] ?: true,
            observationCaptureMode = prefs[Keys.OBSERVATION_CAPTURE_MODE]
                ?: ObservationCaptureMode.AFTER_ACTION.code,
            screenshotRetentionPolicy = prefs[Keys.SCREENSHOT_RETENTION_POLICY]
                ?: ScreenshotRetentionPolicy.IMMEDIATE_AFTER_TRANSMIT.code,
            providerConversationId = prefs[Keys.PROVIDER_CONVERSATION_ID] ?: "",
            lastProviderResponseId = prefs[Keys.LAST_PROVIDER_RESPONSE_ID] ?: "",
            colabNotebookUrl = prefs[Keys.COLAB_NOTEBOOK_URL] ?: "https://colab.research.google.com/",
            spikeDriveRootPath = prefs[Keys.SPIKE_DRIVE_ROOT_PATH]
                ?: "/content/drive/MyDrive/SPIKE/teacher_student_v2",
            maxRetryLimit = (prefs[Keys.MAX_RETRY_LIMIT] ?: 3).coerceIn(1, 6),
            preserveOriginalWeightsLock = prefs[Keys.PRESERVE_WEIGHTS_LOCK] ?: true,
            mcpServerPort = (prefs[Keys.MCP_SERVER_PORT] ?: 8765).coerceIn(1024, 65535),
            mcpAddressName = prefs[Keys.MCP_ADDRESS_NAME] ?: "orion.open",
            mcpPublicTunnelUrl = prefs[Keys.MCP_PUBLIC_TUNNEL_URL] ?: "",
            mcpRequireApprovalForSensitive = prefs[Keys.MCP_REQUIRE_APPROVAL_SENSITIVE] ?: false,
            mcpScopeMode = prefs[Keys.MCP_SCOPE_MODE] ?: "ENTIRE_SCREEN",
            mcpTargetAppPackage = prefs[Keys.MCP_TARGET_APP_PACKAGE] ?: "",
            mcpTargetAppLabel = prefs[Keys.MCP_TARGET_APP_LABEL] ?: ""
        )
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
            val previousProvider = prefs[Keys.REASONING_PROVIDER_ID]
            prefs[Keys.REASONING_PROVIDER_ID] = normalizedProvider
            prefs[Keys.REASONING_MODEL_ID] = modelId.trim()
            prefs[Keys.REASONING_ENDPOINT_URL] = endpointUrl.trim()
            prefs[Keys.SELECTED_MODEL_ID] = modelId.trim()
            prefs[Keys.CONVERSATION_OWNERSHIP_MODE] = ownershipMode.name
            prefs[Keys.ENABLE_STREAMING] = enableStreaming
            // Reset opaque conversation pointer only when the user explicitly switches AI providers
            if (previousProvider != null && previousProvider != normalizedProvider) {
                prefs[Keys.PROVIDER_CONVERSATION_ID] = ""
                prefs[Keys.LAST_PROVIDER_RESPONSE_ID] = ""
            }
        }
    }

    suspend fun setConversationOwnershipMode(mode: ConversationOwnershipMode) {
        context.orionDataStore.edit { prefs ->
            prefs[Keys.CONVERSATION_OWNERSHIP_MODE] = mode.name
        }
    }

    suspend fun saveProviderConversationPointer(
        providerId: String,
        conversationId: String,
        lastResponseId: String
    ) {
        context.orionDataStore.edit { prefs ->
            val active = prefs[Keys.REASONING_PROVIDER_ID] ?: BridgeProviderType.OPENAI.id
            if (active.equals(providerId, ignoreCase = true)) {
                prefs[Keys.PROVIDER_CONVERSATION_ID] = conversationId.trim()
                prefs[Keys.LAST_PROVIDER_RESPONSE_ID] = lastResponseId.trim()
            }
        }
    }

    suspend fun setObservationPolicies(
        captureMode: ObservationCaptureMode,
        retentionPolicy: ScreenshotRetentionPolicy
    ) {
        context.orionDataStore.edit { prefs ->
            prefs[Keys.OBSERVATION_CAPTURE_MODE] = captureMode.code
            prefs[Keys.SCREENSHOT_RETENTION_POLICY] = retentionPolicy.code
        }
    }

    suspend fun setSpikeConfiguration(
        colabNotebookUrl: String,
        driveRootPath: String,
        maxRetries: Int,
        preserveWeightsLock: Boolean
    ) {
        context.orionDataStore.edit { prefs ->
            prefs[Keys.COLAB_NOTEBOOK_URL] = colabNotebookUrl.trim().ifBlank { "https://colab.research.google.com/" }
            prefs[Keys.SPIKE_DRIVE_ROOT_PATH] = driveRootPath.trim()
                .ifBlank { "/content/drive/MyDrive/SPIKE/teacher_student_v2" }
            prefs[Keys.MAX_RETRY_LIMIT] = maxRetries.coerceIn(1, 6)
            prefs[Keys.PRESERVE_WEIGHTS_LOCK] = preserveWeightsLock
        }
    }

    suspend fun setAutonomousMobileOperatorMode(enabled: Boolean) {
        context.orionDataStore.edit { prefs -> prefs[Keys.AUTONOMOUS_OPERATOR_MODE] = enabled }
    }

    suspend fun setSelectedModel(modelId: String) {
        context.orionDataStore.edit { prefs -> prefs[Keys.SELECTED_MODEL_ID] = modelId }
    }

    suspend fun setSelectedProfile(profile: String) {
        context.orionDataStore.edit { prefs -> prefs[Keys.SELECTED_PROFILE] = profile }
    }

    suspend fun setSafetyPolicy(policy: String) {
        context.orionDataStore.edit { prefs -> prefs[Keys.SAFETY_POLICY] = policy }
    }

    suspend fun setVoiceSettings(autoSpeak: Boolean, speechRate: Float, pitch: Float) {
        context.orionDataStore.edit { prefs ->
            prefs[Keys.VOICE_AUTO_SPEAK] = autoSpeak
            prefs[Keys.VOICE_SPEECH_RATE] = speechRate.coerceIn(0.5f, 2.0f)
            prefs[Keys.VOICE_PITCH] = pitch.coerceIn(0.5f, 2.0f)
        }
    }

    suspend fun setBackendConfiguration(gatewayUrl: String, cloudSyncEnabled: Boolean) {
        context.orionDataStore.edit { prefs ->
            prefs[Keys.BACKEND_GATEWAY_URL] = gatewayUrl.trim()
            prefs[Keys.CLOUD_SYNC_ENABLED] = cloudSyncEnabled
        }
    }

    suspend fun setMemoryAutoCapture(enabled: Boolean) {
        context.orionDataStore.edit { prefs -> prefs[Keys.MEMORY_AUTO_CAPTURE] = enabled }
    }

    suspend fun setMcpServerConfiguration(
        port: Int,
        publicTunnelUrl: String,
        requireApprovalForSensitive: Boolean,
        addressName: String? = null
    ) {
        context.orionDataStore.edit { prefs ->
            prefs[Keys.MCP_SERVER_PORT] = port.coerceIn(1024, 65535)
            if (addressName != null) {
                prefs[Keys.MCP_ADDRESS_NAME] = addressName.trim()
            }
            prefs[Keys.MCP_PUBLIC_TUNNEL_URL] = publicTunnelUrl.trim()
            prefs[Keys.MCP_REQUIRE_APPROVAL_SENSITIVE] = requireApprovalForSensitive
        }
    }

    suspend fun setMcpAddressAndLink(
        addressName: String,
        publicTunnelUrl: String
    ) {
        context.orionDataStore.edit { prefs ->
            prefs[Keys.MCP_ADDRESS_NAME] = addressName.trim()
            prefs[Keys.MCP_PUBLIC_TUNNEL_URL] = publicTunnelUrl.trim()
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
            prefs[Keys.MCP_SCOPE_MODE] = normalized
            prefs[Keys.MCP_TARGET_APP_PACKAGE] = if (normalized == "SELECTED_APP") targetAppPackage.trim() else ""
            prefs[Keys.MCP_TARGET_APP_LABEL] = if (normalized == "SELECTED_APP") targetAppLabel.trim() else ""
        }
    }
}
