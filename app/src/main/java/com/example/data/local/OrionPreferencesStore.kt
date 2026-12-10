package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.orionDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "orion_operating_preferences"
)

data class OrionUserPreferences(
    val selectedModelId: String = "gemini-4-hydrogen",
    val selectedProfile: String = "PRO", // "FLASH" or "PRO"
    val safetyPolicy: String = "AUTO_SAFE_CONFIRM_SENSITIVE", // "AUTO_SAFE_CONFIRM_SENSITIVE", "CONFIRM_ALL", "DRY_RUN"
    val autonomousMobileOperatorMode: Boolean = true,
    val voiceAutoSpeak: Boolean = false,
    val voiceSpeechRate: Float = 1.0f,
    val voicePitch: Float = 1.0f,
    val backendGatewayUrl: String = "",
    val optionalCloudSyncEnabled: Boolean = false,
    val memoryAutoCapture: Boolean = true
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
    }

    val preferencesFlow: Flow<OrionUserPreferences> = context.orionDataStore.data.map { prefs ->
        OrionUserPreferences(
            selectedModelId = prefs[Keys.SELECTED_MODEL_ID] ?: "gemini-4-hydrogen",
            selectedProfile = prefs[Keys.SELECTED_PROFILE] ?: "PRO",
            safetyPolicy = prefs[Keys.SAFETY_POLICY] ?: "AUTO_SAFE_CONFIRM_SENSITIVE",
            autonomousMobileOperatorMode = prefs[Keys.AUTONOMOUS_OPERATOR_MODE] ?: true,
            voiceAutoSpeak = prefs[Keys.VOICE_AUTO_SPEAK] ?: false,
            voiceSpeechRate = prefs[Keys.VOICE_SPEECH_RATE] ?: 1.0f,
            voicePitch = prefs[Keys.VOICE_PITCH] ?: 1.0f,
            backendGatewayUrl = prefs[Keys.BACKEND_GATEWAY_URL] ?: "",
            optionalCloudSyncEnabled = prefs[Keys.CLOUD_SYNC_ENABLED] ?: false,
            memoryAutoCapture = prefs[Keys.MEMORY_AUTO_CAPTURE] ?: true
        )
    }

    suspend fun setAutonomousMobileOperatorMode(enabled: Boolean) {
        context.orionDataStore.edit { prefs ->
            prefs[Keys.AUTONOMOUS_OPERATOR_MODE] = enabled
        }
    }

    suspend fun setSelectedModel(modelId: String) {
        context.orionDataStore.edit { prefs ->
            prefs[Keys.SELECTED_MODEL_ID] = modelId
        }
    }

    suspend fun setSelectedProfile(profile: String) {
        context.orionDataStore.edit { prefs ->
            prefs[Keys.SELECTED_PROFILE] = profile
        }
    }

    suspend fun setSafetyPolicy(policy: String) {
        context.orionDataStore.edit { prefs ->
            prefs[Keys.SAFETY_POLICY] = policy
        }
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
        context.orionDataStore.edit { prefs ->
            prefs[Keys.MEMORY_AUTO_CAPTURE] = enabled
        }
    }
}
