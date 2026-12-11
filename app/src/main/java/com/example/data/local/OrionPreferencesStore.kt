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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.orionDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "orion_operating_preferences"
)

data class OrionUserPreferences(
    val selectedModelId: String = "gemini-2.5-flash",
    val selectedProfile: String = "PRO",
    val safetyPolicy: String = "AUTO_SAFE_CONFIRM_SENSITIVE",
    val autonomousMobileOperatorMode: Boolean = true,
    val voiceAutoSpeak: Boolean = false,
    val voiceSpeechRate: Float = 1.0f,
    val voicePitch: Float = 1.0f,
    val backendGatewayUrl: String = "",
    val optionalCloudSyncEnabled: Boolean = false,
    val memoryAutoCapture: Boolean = true,
    // ORION Autonomous Agent & SPIKE Configuration
    val reasoningProviderId: String = "GEMINI", // GEMINI, OPENAI, ANTHROPIC, OLLAMA, CUSTOM
    val reasoningModelId: String = "gemini-2.5-flash",
    val reasoningEndpointUrl: String = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
    val colabNotebookUrl: String = "https://colab.research.google.com/",
    val spikeDriveRootPath: String = "/content/drive/MyDrive/SPIKE/teacher_student_v2",
    val maxRetryLimit: Int = 3,
    val preserveOriginalWeightsLock: Boolean = true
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
        val COLAB_NOTEBOOK_URL = stringPreferencesKey("colab_notebook_url")
        val SPIKE_DRIVE_ROOT_PATH = stringPreferencesKey("spike_drive_root_path")
        val MAX_RETRY_LIMIT = intPreferencesKey("max_retry_limit")
        val PRESERVE_WEIGHTS_LOCK = booleanPreferencesKey("preserve_weights_lock")
    }

    val preferencesFlow: Flow<OrionUserPreferences> = context.orionDataStore.data.map { prefs ->
        OrionUserPreferences(
            selectedModelId = prefs[Keys.SELECTED_MODEL_ID] ?: "gemini-2.5-flash",
            selectedProfile = prefs[Keys.SELECTED_PROFILE] ?: "PRO",
            safetyPolicy = prefs[Keys.SAFETY_POLICY] ?: "AUTO_SAFE_CONFIRM_SENSITIVE",
            autonomousMobileOperatorMode = prefs[Keys.AUTONOMOUS_OPERATOR_MODE] ?: true,
            voiceAutoSpeak = prefs[Keys.VOICE_AUTO_SPEAK] ?: false,
            voiceSpeechRate = prefs[Keys.VOICE_SPEECH_RATE] ?: 1.0f,
            voicePitch = prefs[Keys.VOICE_PITCH] ?: 1.0f,
            backendGatewayUrl = prefs[Keys.BACKEND_GATEWAY_URL] ?: "",
            optionalCloudSyncEnabled = prefs[Keys.CLOUD_SYNC_ENABLED] ?: false,
            memoryAutoCapture = prefs[Keys.MEMORY_AUTO_CAPTURE] ?: true,
            reasoningProviderId = prefs[Keys.REASONING_PROVIDER_ID] ?: "GEMINI",
            reasoningModelId = prefs[Keys.REASONING_MODEL_ID] ?: "gemini-2.5-flash",
            reasoningEndpointUrl = prefs[Keys.REASONING_ENDPOINT_URL]
                ?: "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
            colabNotebookUrl = prefs[Keys.COLAB_NOTEBOOK_URL] ?: "https://colab.research.google.com/",
            spikeDriveRootPath = prefs[Keys.SPIKE_DRIVE_ROOT_PATH]
                ?: "/content/drive/MyDrive/SPIKE/teacher_student_v2",
            maxRetryLimit = (prefs[Keys.MAX_RETRY_LIMIT] ?: 3).coerceIn(1, 6),
            preserveOriginalWeightsLock = prefs[Keys.PRESERVE_WEIGHTS_LOCK] ?: true
        )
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

    suspend fun setReasoningProvider(providerId: String, modelId: String, endpointUrl: String) {
        context.orionDataStore.edit { prefs ->
            prefs[Keys.REASONING_PROVIDER_ID] = providerId.uppercase().trim()
            prefs[Keys.REASONING_MODEL_ID] = modelId.trim()
            prefs[Keys.REASONING_ENDPOINT_URL] = endpointUrl.trim()
            prefs[Keys.SELECTED_MODEL_ID] = modelId.trim()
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
}
