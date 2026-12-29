package com.example.orion.engine

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.orion.accessibility.OrionAccessibilityStateBus
import com.example.vision.OrionVisionStateHolder

data class PermissionStatusReport(
    val accessibilityEnabledInSettings: Boolean,
    val accessibilityServiceConnected: Boolean,
    val overlayGranted: Boolean,
    val postNotificationsGranted: Boolean,
    val postNotificationsRequiresRuntimePrompt: Boolean,
    val notificationListenerEnabled: Boolean,
    val mediaProjectionActive: Boolean,
    val authorizedSafFolderCount: Int,
    val apiLevel: Int,
    val restrictions: List<String>,
) {
    fun toMap(): Map<String, String> = mapOf(
        "accessibility_enabled_in_settings" to accessibilityEnabledInSettings.toString(),
        "accessibility_connected" to accessibilityServiceConnected.toString(),
        "overlay_granted" to overlayGranted.toString(),
        "post_notifications_granted" to postNotificationsGranted.toString(),
        "post_notifications_runtime_prompt_supported" to postNotificationsRequiresRuntimePrompt.toString(),
        "notification_listener_enabled" to notificationListenerEnabled.toString(),
        "media_projection_session_active" to mediaProjectionActive.toString(),
        "authorized_saf_folders" to authorizedSafFolderCount.toString(),
        "broad_storage_permission_requested" to "false",
        "query_all_packages_requested" to "false",
        "api_level" to apiLevel.toString(),
        "restrictions_count" to restrictions.size.toString(),
    )
}

/**
 * Transparent permission evaluator and system Settings intent provider.
 * Never requests broad storage permissions or attempts to bypass Android consent flows.
 */
class PermissionManager(private val context: Context) {

    fun getStatusReport(): PermissionStatusReport {
        val accEnabled = runCatching {
            OrionAccessibilityStateBus.isServiceEnabledInSystemSettings(context)
        }.getOrDefault(false)
        val accConnected = OrionAccessibilityStateBus.snapshot.value.isConnected
        val overlayGranted = runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)

        val runtimeNotifSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        val postNotifGranted = if (runtimeNotifSupported) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }

        val listenerEnabled = runCatching {
            NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
        }.getOrDefault(false)

        val mediaProjectionActive = OrionVisionStateHolder.state.value.isLiveMediaProjectionActive

        val safCount = runCatching {
            context.contentResolver.persistedUriPermissions.count { it.isReadPermission }
        }.getOrDefault(0)

        val restrictions = buildList {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                add("GLOBAL_ACTION_TAKE_SCREENSHOT requires Android 9 (API 28+).")
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                add("POST_NOTIFICATIONS runtime prompt only exists on Android 13 (API 33+).")
            }
            if (!accEnabled) {
                add("AccessibilityService must be enabled manually by the user in Android Settings.")
            }
            if (!mediaProjectionActive) {
                add("Screen pixel capture requires explicit per-session MediaProjection consent.")
            }
        }

        return PermissionStatusReport(
            accessibilityEnabledInSettings = accEnabled,
            accessibilityServiceConnected = accConnected,
            overlayGranted = overlayGranted,
            postNotificationsGranted = postNotifGranted,
            postNotificationsRequiresRuntimePrompt = runtimeNotifSupported,
            notificationListenerEnabled = listenerEnabled,
            mediaProjectionActive = mediaProjectionActive,
            authorizedSafFolderCount = safCount,
            apiLevel = Build.VERSION.SDK_INT,
            restrictions = restrictions,
        )
    }

    fun buildSettingsIntent(page: String): Pair<Intent, String>? {
        val pkgUri = Uri.parse("package:${context.packageName}")
        return when (page.lowercase().trim()) {
            "accessibility" -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS) to "Accessibility Settings"
            "overlay", "draw_over_apps" -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkgUri) to "Display Over Other Apps"
            "notifications", "notification" -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName) to "App Notification Settings"
            "notification_listener", "notification_access" -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) to "Notification Access"
            "wifi" -> Intent(Settings.ACTION_WIFI_SETTINGS) to "Wi-Fi Settings"
            "bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS) to "Bluetooth Settings"
            "display" -> Intent(Settings.ACTION_DISPLAY_SETTINGS) to "Display Settings"
            "sound" -> Intent(Settings.ACTION_SOUND_SETTINGS) to "Sound Settings"
            "battery" -> Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) to "Battery Optimization Settings"
            "storage" -> Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS) to "Storage Settings"
            "app_info", "app" -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri) to "Orion App Info"
            "settings", "main" -> Intent(Settings.ACTION_SETTINGS) to "Android Settings"
            else -> null
        }
    }

    fun openSettingsPage(page: String): ExecutionResult {
        val (intent, label) = buildSettingsIntent(page) ?: return ExecutionResult(
            commandId = "settings_${System.currentTimeMillis()}",
            tool = "system.open_settings",
            status = ExecutionStatus.ERROR,
            summary = "Unsupported or disallowed settings page: '$page'.",
            errorCode = "INVALID_SETTINGS_PAGE",
            tier = ToolRiskTier.T1_STANDARD,
        )
        return runCatching {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            ExecutionResult(
                commandId = "settings_${System.currentTimeMillis()}",
                tool = "system.open_settings",
                status = ExecutionStatus.SUCCESS,
                summary = "Opened $label transparently.",
                data = mapOf("page" to page, "label" to label),
                tier = ToolRiskTier.T1_STANDARD,
            )
        }.getOrElse { err ->
            ExecutionResult(
                commandId = "settings_${System.currentTimeMillis()}",
                tool = "system.open_settings",
                status = ExecutionStatus.ERROR,
                summary = "Could not open $label: ${err.localizedMessage ?: "Activity unavailable"}",
                errorCode = "SETTINGS_INTENT_FAILED",
                tier = ToolRiskTier.T1_STANDARD,
            )
        }
    }
}
