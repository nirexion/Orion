package com.example.orion.frontend.state

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.local.OrionDatabase
import com.example.data.local.crypto.OrionSqlCipherSupport
import com.example.orion.accessibility.OrionAccessibilityStateBus
import com.example.orion.mcp.McpServerRuntimeState
import com.example.orion.mcp.McpToolCallRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Context.onboardingDataStore by preferencesDataStore(
    name = "orion_onboarding_state",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

object OrionOnboardingStore {
    private val KEY_COMPLETED = booleanPreferencesKey("orion_onboarding_completed")

    fun observeCompleted(context: Context): Flow<Boolean> =
        context.applicationContext.onboardingDataStore.data
            .catch { err ->
                if (err is IOException) emit(emptyPreferences()) else throw err
            }
            .map { prefs ->
                prefs[KEY_COMPLETED] ?: false
            }

    suspend fun setCompleted(context: Context, completed: Boolean) {
        runCatching {
            context.applicationContext.onboardingDataStore.edit { prefs ->
                prefs[KEY_COMPLETED] = completed
            }
        }
    }
}

enum class OrionStatusTone {
    VERIFIED,
    WARNING,
    ERROR,
    NEUTRAL
}

data class OrionDeviceTelemetry(
    val deviceModel: String,
    val androidVersion: String,
    val apiLevel: Int,
    val batteryPercent: Int,
    val isCharging: Boolean,
    val networkLabel: String,
    val isOnline: Boolean,
    val usedRamMb: Long,
    val totalRamMb: Long,
    val overlayGranted: Boolean,
    val accessibilityEnabledInSettings: Boolean,
    val accessibilityConnected: Boolean,
    val notificationsGranted: Boolean,
    val notificationListenerEnabled: Boolean,
    val sqlCipherEncrypted: Boolean,
    val hardwareKeystoreBacked: Boolean,
) {
    val permissionsReadyCount: Int
        get() = listOf(
            accessibilityEnabledInSettings,
            overlayGranted,
            notificationsGranted,
        ).count { it }

    val permissionsTotalCount: Int = 3

    companion object {
        fun read(context: Context, hardwareKeystoreBacked: Boolean): OrionDeviceTelemetry {
            val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            val batteryPct = batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                ?.takeIf { it in 0..100 } ?: -1
            val isCharging = batteryManager?.isCharging ?: false

            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
            val (networkLabel, isOnline) = when {
                caps == null -> "Offline" to false
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi" to true
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular" to true
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet" to true
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN" to true
                else -> "Connected" to true
            }

            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            am?.getMemoryInfo(memInfo)
            val totalMb = memInfo.totalMem / (1024L * 1024L)
            val availMb = memInfo.availMem / (1024L * 1024L)
            val usedMb = (totalMb - availMb).coerceAtLeast(0L)

            val notificationsGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                NotificationManagerCompat.from(context).areNotificationsEnabled()
            }

            val listenerPackages = NotificationManagerCompat.getEnabledListenerPackages(context)
            val notificationListenerEnabled = listenerPackages.contains(context.packageName)

            val accessibilityEnabled = OrionAccessibilityStateBus.isServiceEnabledInSystemSettings(context)
            val accessibilityConnected = OrionAccessibilityStateBus.snapshot.value.isConnected

            val sqlEncrypted = runCatching {
                OrionSqlCipherSupport.isDatabaseEncrypted(context, OrionDatabase.DATABASE_NAME)
            }.getOrDefault(false)

            val model = listOf(Build.MANUFACTURER, Build.MODEL)
                .filter { it.isNotBlank() }
                .joinToString(" ")
                .ifBlank { "Android Device" }

            return OrionDeviceTelemetry(
                deviceModel = model,
                androidVersion = "Android ${Build.VERSION.RELEASE}",
                apiLevel = Build.VERSION.SDK_INT,
                batteryPercent = batteryPct,
                isCharging = isCharging,
                networkLabel = networkLabel,
                isOnline = isOnline,
                usedRamMb = usedMb,
                totalRamMb = totalMb,
                overlayGranted = Settings.canDrawOverlays(context),
                accessibilityEnabledInSettings = accessibilityEnabled,
                accessibilityConnected = accessibilityConnected,
                notificationsGranted = notificationsGranted,
                notificationListenerEnabled = notificationListenerEnabled,
                sqlCipherEncrypted = sqlEncrypted,
                hardwareKeystoreBacked = hardwareKeystoreBacked,
            )
        }
    }
}

enum class AssistantConnectionState {
    CONNECTED,
    GRANTED_STANDBY,
    NOT_CONNECTED
}

data class AssistantConnectionSummary(
    val id: String,
    val name: String,
    val subtitle: String,
    val state: AssistantConnectionState,
    val activeSessionCount: Int,
    val authModeLabel: String,
    val lastSeenLabel: String,
)

fun deriveAssistantConnections(
    mcpState: McpServerRuntimeState,
): List<AssistantConnectionSummary> {
    fun buildFor(id: String, name: String, keywords: List<String>, subtitle: String): AssistantConnectionSummary {
        val liveSessions = mcpState.connectedClients.filter { client ->
            keywords.any { kw -> client.clientName.contains(kw, ignoreCase = true) }
        }
        val localOauth = mcpState.oauthActiveClients.filter { client ->
            keywords.any { kw -> client.clientName.contains(kw, ignoreCase = true) }
        }
        val sessionCount = liveSessions.size
        val state = when {
            mcpState.isRunning && sessionCount > 0 -> AssistantConnectionState.CONNECTED
            localOauth.isNotEmpty() -> AssistantConnectionState.GRANTED_STANDBY
            else -> AssistantConnectionState.NOT_CONNECTED
        }
        val authMode = when {
            liveSessions.isNotEmpty() -> liveSessions.first().authMode
            localOauth.isNotEmpty() -> "OAuth 2.1 (local)"
            else -> "Not paired"
        }
        val lastSeen = liveSessions.maxOfOrNull { it.lastSeenAtMs }?.let { formatRelativeTime(it) }
            ?: "Never connected"

        return AssistantConnectionSummary(
            id = id,
            name = name,
            subtitle = subtitle,
            state = state,
            activeSessionCount = sessionCount,
            authModeLabel = authMode,
            lastSeenLabel = lastSeen,
        )
    }

    val knownKeywords = listOf("chatgpt", "openai", "gpt", "gemini", "bard", "claude", "anthropic")
    val otherLive = mcpState.connectedClients.filter { client ->
        knownKeywords.none { kw -> client.clientName.contains(kw, ignoreCase = true) }
    }
    val otherState = if (mcpState.isRunning && otherLive.isNotEmpty()) {
        AssistantConnectionState.CONNECTED
    } else {
        AssistantConnectionState.NOT_CONNECTED
    }

    return listOf(
        buildFor(
            id = "chatgpt",
            name = "ChatGPT",
            keywords = listOf("chatgpt", "openai", "gpt"),
            subtitle = "OpenAI custom remote MCP connector (OAuth 2.1 + PKCE)"
        ),
        buildFor(
            id = "gemini",
            name = "Gemini",
            keywords = listOf("gemini", "bard"),
            subtitle = "Google Gemini CLI & remote MCP connector"
        ),
        buildFor(
            id = "claude",
            name = "Claude",
            keywords = listOf("claude", "anthropic"),
            subtitle = "Anthropic custom remote MCP integration"
        ),
        AssistantConnectionSummary(
            id = "other",
            name = "Other MCP Clients",
            subtitle = "Any MCP-compatible desktop, CLI, or agent client",
            state = otherState,
            activeSessionCount = otherLive.size,
            authModeLabel = if (otherLive.isNotEmpty()) otherLive.first().authMode else "Bearer / OAuth 2.1",
            lastSeenLabel = otherLive.maxOfOrNull { it.lastSeenAtMs }?.let { formatRelativeTime(it) }
                ?: "Never connected",
        )
    )
}

data class UnifiedActivityEntry(
    val id: String,
    val source: String, // "Local"
    val toolName: String,
    val clientName: String,
    val status: String, // "VERIFIED", "APPROVAL", "BLOCKED", "ERROR"
    val tier: String,
    val timestampMs: Long,
    val summary: String,
    val durationMs: Long? = null,
)

fun mapLocalActivityEntries(
    localCalls: List<McpToolCallRecord>,
): List<UnifiedActivityEntry> = localCalls.map { rec ->
    val normalizedStatus = when (rec.status.uppercase(Locale.ROOT)) {
        "VERIFIED", "OK", "SUCCESS" -> "VERIFIED"
        "APPROVAL_REQUIRED", "PENDING" -> "APPROVAL"
        "BLOCKED", "DENIED" -> "BLOCKED"
        else -> "ERROR"
    }
    UnifiedActivityEntry(
        id = "local_${rec.id}",
        source = "Local",
        toolName = rec.toolName,
        clientName = rec.clientName,
        status = normalizedStatus,
        tier = inferToolTier(rec.toolName),
        timestampMs = rec.timestampMs,
        summary = rec.summary,
    )
}.sortedByDescending { it.timestampMs }

private fun inferToolTier(toolName: String): String {
    val lower = toolName.lowercase(Locale.ROOT)
    return when {
        lower.contains("tap") || lower.contains("type") || lower.contains("swipe") ||
            lower.contains("sms") || lower.contains("email") || lower.contains("delete") ||
            lower.contains("click") -> "T2"
        lower.contains("launch") || lower.contains("alarm") || lower.contains("timer") ||
            lower.contains("share") || lower.contains("open") || lower.contains("set_") -> "T1"
        else -> "T0"
    }
}

fun formatRelativeTime(timestampMs: Long): String {
    if (timestampMs <= 0L) return "Unknown"
    val diff = (System.currentTimeMillis() - timestampMs).coerceAtLeast(0L)
    val seconds = diff / 1000L
    return when {
        seconds < 60L -> "${seconds}s ago"
        seconds < 3600L -> "${seconds / 60L}m ago"
        seconds < 86400L -> "${seconds / 3600L}h ago"
        else -> SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(timestampMs))
    }
}

fun formatTimestamp(timestampMs: Long): String {
    if (timestampMs <= 0L) return "--:--"
    return SimpleDateFormat("MMM d • HH:mm:ss", Locale.getDefault()).format(Date(timestampMs))
}
