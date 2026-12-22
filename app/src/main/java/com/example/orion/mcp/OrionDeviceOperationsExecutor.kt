package com.example.orion.mcp

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.PowerManager
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.MediaStore
import android.provider.Settings
import com.example.orion.core.AutonomyLevel
import com.example.orion.core.OrionSafetyPolicyEvaluator

/**
 * Real Android System, Hardware Control, and Intent Operational Executor backing ORION's MCP tools.
 *
 * Security & Play Policy invariants:
 * - Zero root hacks, zero broad storage permissions, zero mock data.
 * - Uses safe draft/chooser intents (ACTION_DIAL, ACTION_SENDTO, ACTION_INSERT, ACTION_SEND)
 *   so external AIs cannot silently place phone calls or send unreviewed SMS/emails.
 * - Every action flows through [evaluateAndApprove] using the live [AutonomyLevel] and
 *   [requireApprovalForSensitive] toggle; clipboard contents are redacted in audit logs.
 */
class OrionDeviceOperationsExecutor(
    private val context: Context
) {
    private suspend fun evaluateAndApprove(
        toolName: String,
        clientName: String,
        autonomy: AutonomyLevel,
        requireApprovalForSensitive: Boolean,
        isReadOnly: Boolean,
        isSensitive: Boolean,
        targetSummary: String,
        approvalPrompt: String,
        awaitApproval: suspend (String, String) -> Boolean,
        recordAudit: (String, String, String, String) -> Unit
    ): McpToolResult? {
        val (allowed, needsConfirm, reason) = OrionSafetyPolicyEvaluator.evaluateMcpToolAction(
            autonomyLevel = autonomy,
            isReadOnlyTool = isReadOnly,
            isSensitiveAction = isSensitive,
            toolName = toolName,
            targetSummary = targetSummary,
            requireApprovalForSensitive = requireApprovalForSensitive
        )
        if (!allowed) {
            recordAudit(clientName, toolName, "BLOCKED", reason)
            return McpToolResult(listOf(mapOf("type" to "text", "text" to reason)), isError = true)
        }
        if (needsConfirm && !awaitApproval(reason, approvalPrompt)) {
            val denied = "DENIED BY USER: $toolName was not approved."
            recordAudit(clientName, toolName, "BLOCKED", denied)
            return McpToolResult(listOf(mapOf("type" to "text", "text" to denied)), isError = true)
        }
        return null
    }

    private fun launchIntentSafely(
        intent: Intent,
        clientName: String,
        toolName: String,
        successMessage: String,
        failurePrefix: String,
        recordAudit: (String, String, String, String) -> Unit
    ): McpToolResult {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            recordAudit(clientName, toolName, "VERIFIED", successMessage)
            McpToolResult(listOf(mapOf("type" to "text", "text" to successMessage)), isError = false)
        }.getOrElse { err ->
            val msg = "$failurePrefix: ${err.localizedMessage ?: "No compatible app available on device."}"
            recordAudit(clientName, toolName, "ERROR", msg)
            McpToolResult(listOf(mapOf("type" to "text", "text" to msg)), isError = true)
        }
    }

    fun getDeviceControlsJson(): String {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        fun streamPct(streamType: Int): Int {
            val cur = audio.getStreamVolume(streamType)
            val max = audio.getStreamMaxVolume(streamType).coerceAtLeast(1)
            return (cur * 100) / max
        }

        val ringerMode = when (audio.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> "silent"
            AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
            else -> "normal"
        }

        return """
            {
              "battery_percent": $batteryPct,
              "is_charging": $isCharging,
              "screen_interactive": ${power.isInteractive},
              "power_save_mode": ${power.isPowerSaveMode},
              "ringer_mode": "$ringerMode",
              "volume_percent": {
                "media": ${streamPct(AudioManager.STREAM_MUSIC)},
                "ring": ${streamPct(AudioManager.STREAM_RING)},
                "alarm": ${streamPct(AudioManager.STREAM_ALARM)},
                "notification": ${streamPct(AudioManager.STREAM_NOTIFICATION)}
              }
            }
        """.trimIndent()
    }

    suspend fun handleSetVolume(
        arguments: Map<String, Any?>,
        clientName: String,
        autonomy: AutonomyLevel,
        requireApprovalForSensitive: Boolean,
        awaitApproval: suspend (String, String) -> Boolean,
        recordAudit: (String, String, String, String) -> Unit
    ): McpToolResult {
        val streamName = (arguments["stream"] as? String).orEmpty().lowercase().trim().ifBlank { "media" }
        val percentRaw = (arguments["percent"] as? Number)?.toInt()
            ?: return McpToolResult(
                listOf(mapOf("type" to "text", "text" to "Parameter 'percent' (0-100) is required.")),
                isError = true
            )
        val percent = percentRaw.coerceIn(0, 100)
        val streamType = when (streamName) {
            "media", "music" -> AudioManager.STREAM_MUSIC
            "ring", "ringer" -> AudioManager.STREAM_RING
            "alarm" -> AudioManager.STREAM_ALARM
            "notification", "notif" -> AudioManager.STREAM_NOTIFICATION
            else -> return McpToolResult(
                listOf(mapOf("type" to "text", "text" to "Unsupported stream '$streamName'. Use: media, ring, alarm, notification.")),
                isError = true
            )
        }
        evaluateAndApprove(
            toolName = "set_volume",
            clientName = clientName,
            autonomy = autonomy,
            requireApprovalForSensitive = requireApprovalForSensitive,
            isReadOnly = false,
            isSensitive = false,
            targetSummary = "$streamName=$percent%",
            approvalPrompt = "Set $streamName volume to $percent%?",
            awaitApproval = awaitApproval,
            recordAudit = recordAudit
        )?.let { return it }

        return runCatching {
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = audio.getStreamMaxVolume(streamType).coerceAtLeast(1)
            val targetIndex = ((percent / 100.0) * max).toInt().coerceIn(0, max)
            audio.setStreamVolume(streamType, targetIndex, 0)
            val actualPct = (audio.getStreamVolume(streamType) * 100) / max
            val msg = "Set $streamName volume to $actualPct% ($targetIndex/$max)."
            recordAudit(clientName, "set_volume", "VERIFIED", msg)
            McpToolResult(listOf(mapOf("type" to "text", "text" to msg)), isError = false)
        }.getOrElse { err ->
            val msg = "Could not adjust $streamName volume: ${err.localizedMessage ?: "Permission denied by system (e.g., DND active)."}"
            recordAudit(clientName, "set_volume", "ERROR", msg)
            McpToolResult(listOf(mapOf("type" to "text", "text" to msg)), isError = true)
        }
    }

    suspend fun handleSetRingerMode(
        arguments: Map<String, Any?>,
        clientName: String,
        autonomy: AutonomyLevel,
        requireApprovalForSensitive: Boolean,
        awaitApproval: suspend (String, String) -> Boolean,
        recordAudit: (String, String, String, String) -> Unit
    ): McpToolResult {
        val modeName = (arguments["mode"] as? String).orEmpty().lowercase().trim()
        val mode = when (modeName) {
            "normal" -> AudioManager.RINGER_MODE_NORMAL
            "vibrate" -> AudioManager.RINGER_MODE_VIBRATE
            "silent" -> AudioManager.RINGER_MODE_SILENT
            else -> return McpToolResult(
                listOf(mapOf("type" to "text", "text" to "Parameter 'mode' must be one of: normal, vibrate, silent.")),
                isError = true
            )
        }
        evaluateAndApprove(
            toolName = "set_ringer_mode",
            clientName = clientName,
            autonomy = autonomy,
            requireApprovalForSensitive = requireApprovalForSensitive,
            isReadOnly = false,
            isSensitive = false,
            targetSummary = "ringer=$modeName",
            approvalPrompt = "Switch Android ringer mode to '$modeName'?",
            awaitApproval = awaitApproval,
            recordAudit = recordAudit
        )?.let { return it }

        return runCatching {
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audio.ringerMode = mode
            val actual = when (audio.ringerMode) {
                AudioManager.RINGER_MODE_SILENT -> "silent"
                AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
                else -> "normal"
            }
            val msg = "Ringer mode is now '$actual'."
            recordAudit(clientName, "set_ringer_mode", "VERIFIED", msg)
            McpToolResult(listOf(mapOf("type" to "text", "text" to msg)), isError = false)
        }.getOrElse { err ->
            val msg = "Could not switch ringer mode (grant Do Not Disturb access in Settings if changing silent mode): ${err.localizedMessage ?: "SecurityException"}"
            recordAudit(clientName, "set_ringer_mode", "ERROR", msg)
            McpToolResult(listOf(mapOf("type" to "text", "text" to msg)), isError = true)
        }
    }

    suspend fun handleOpenSystemSettings(
        arguments: Map<String, Any?>,
        clientName: String,
        autonomy: AutonomyLevel,
        requireApprovalForSensitive: Boolean,
        awaitApproval: suspend (String, String) -> Boolean,
        recordAudit: (String, String, String, String) -> Unit
    ): McpToolResult {
        val section = (arguments["section"] as? String).orEmpty().lowercase().trim().ifBlank { "general" }
        val isSensitive = section == "security" ||
            OrionSafetyPolicyEvaluator.detectSensitiveCategory("$section settings") != null

        evaluateAndApprove(
            toolName = "open_system_settings",
            clientName = clientName,
            autonomy = autonomy,
            requireApprovalForSensitive = requireApprovalForSensitive,
            isReadOnly = false,
            isSensitive = isSensitive,
            targetSummary = section,
            approvalPrompt = "Open Android Settings: $section?",
            awaitApproval = awaitApproval,
            recordAudit = recordAudit
        )?.let { return it }

        val intent = when (section) {
            "wifi" -> Intent(Settings.ACTION_WIFI_SETTINGS)
            "bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            "display" -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
            "sound" -> Intent(Settings.ACTION_SOUND_SETTINGS)
            "battery" -> Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)
            "apps" -> Intent(Settings.ACTION_APPLICATION_SETTINGS)
            "storage" -> Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)
            "location" -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            "accessibility" -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            "overlay" -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
            "notifications" -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            "security" -> Intent(Settings.ACTION_SECURITY_SETTINGS)
            "date" -> Intent(Settings.ACTION_DATE_SETTINGS)
            "general", "settings" -> Intent(Settings.ACTION_SETTINGS)
            else -> return McpToolResult(
                listOf(mapOf("type" to "text", "text" to "Unknown settings section '$section'. Use: general, wifi, bluetooth, display, sound, battery, apps, storage, location, accessibility, overlay, notifications, security, date.")),
                isError = true
            )
        }
        return launchIntentSafely(
            intent = intent,
            clientName = clientName,
            toolName = "open_system_settings",
            successMessage = "Opened Android Settings section: $section.",
            failurePrefix = "Could not open Settings '$section'",
            recordAudit = recordAudit
        )
    }

    suspend fun handleGetClipboard(
        clientName: String,
        autonomy: AutonomyLevel,
        requireApprovalForSensitive: Boolean,
        awaitApproval: suspend (String, String) -> Boolean,
        recordAudit: (String, String, String, String) -> Unit
    ): McpToolResult {
        // Properly marked sensitive so L0 blocks and L1-L4 prompt when requireApprovalForSensitive=true
        evaluateAndApprove(
            toolName = "get_clipboard",
            clientName = clientName,
            autonomy = autonomy,
            requireApprovalForSensitive = requireApprovalForSensitive,
            isReadOnly = true,
            isSensitive = true,
            targetSummary = "Read device clipboard",
            approvalPrompt = "Allow $clientName to read the current clipboard text?",
            awaitApproval = awaitApproval,
            recordAudit = recordAudit
        )?.let { return it }

        return runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clipText = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
            recordAudit(clientName, "get_clipboard", "VERIFIED", "Read ${clipText.length} chars from clipboard (content redacted)")
            val out = if (clipText.isBlank()) "Clipboard is empty or restricted while app is backgrounded on Android 10+." else clipText.take(4000)
            McpToolResult(listOf(mapOf("type" to "text", "text" to out)), isError = false)
        }.getOrElse { err ->
            val msg = "Clipboard read unavailable: ${err.localizedMessage ?: "Restricted by OS"}"
            recordAudit(clientName, "get_clipboard", "ERROR", msg)
            McpToolResult(listOf(mapOf("type" to "text", "text" to msg)), isError = true)
        }
    }

    suspend fun handleSetClipboard(
        arguments: Map<String, Any?>,
        clientName: String,
        autonomy: AutonomyLevel,
        requireApprovalForSensitive: Boolean,
        awaitApproval: suspend (String, String) -> Boolean,
        recordAudit: (String, String, String, String) -> Unit
    ): McpToolResult {
        val text = (arguments["text"] as? String).orEmpty()
        if (text.isEmpty()) {
            return McpToolResult(listOf(mapOf("type" to "text", "text" to "Parameter 'text' cannot be empty.")), isError = true)
        }
        evaluateAndApprove(
            toolName = "set_clipboard",
            clientName = clientName,
            autonomy = autonomy,
            requireApprovalForSensitive = requireApprovalForSensitive,
            isReadOnly = false,
            isSensitive = false,
            targetSummary = "Write ${text.length} chars to clipboard",
            approvalPrompt = "Allow $clientName to replace clipboard (${text.length} chars)?",
            awaitApproval = awaitApproval,
            recordAudit = recordAudit
        )?.let { return it }

        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("ORION MCP", text))
        val msg = "Copied ${text.length} characters to Android clipboard."
        recordAudit(clientName, "set_clipboard", "VERIFIED", msg)
        return McpToolResult(listOf(mapOf("type" to "text", "text" to msg)), isError = false)
    }

    suspend fun handleShareContent(
        arguments: Map<String, Any?>,
        clientName: String,
        autonomy: AutonomyLevel,
        requireApprovalForSensitive: Boolean,
        awaitApproval: suspend (String, String) -> Boolean,
        recordAudit: (String, String, String, String) -> Unit
    ): McpToolResult {
        val text = (arguments["text"] as? String).orEmpty().trim()
        val title = (arguments["title"] as? String).orEmpty().trim().ifBlank { "Share via ORION" }
        if (text.isEmpty()) {
            return McpToolResult(listOf(mapOf("type" to "text", "text" to "Parameter 'text' cannot be empty.")), isError = true)
        }
        evaluateAndApprove(
            toolName = "share_content",
            clientName = clientName,
            autonomy = autonomy,
            requireApprovalForSensitive = requireApprovalForSensitive,
            isReadOnly = false,
            isSensitive = false,
            targetSummary = title,
            approvalPrompt = "Open Android Share sheet with '${text.take(80)}'?",
            awaitApproval = awaitApproval,
            recordAudit = recordAudit
        )?.let { return it }

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            putExtra(Intent.EXTRA_SUBJECT, title)
        }
        return launchIntentSafely(
            intent = Intent.createChooser(shareIntent, title),
            clientName = clientName,
            toolName = "share_content",
            successMessage = "Opened Android Share sheet with ${text.length} characters.",
            failurePrefix = "Could not open share sheet",
            recordAudit = recordAudit
        )
    }

    suspend fun handleSetAlarm(
        arguments: Map<String, Any?>,
        clientName: String,
        autonomy: AutonomyLevel,
        requireApprovalForSensitive: Boolean,
        awaitApproval: suspend (String, String) -> Boolean,
        recordAudit: (String, String, String, String) -> Unit
    ): McpToolResult {
        val hour = (arguments["hour"] as? Number)?.toInt()
            ?: return McpToolResult(listOf(mapOf("type" to "text", "text" to "Parameter 'hour' (0-23) is required.")), isError = true)
        val minute = (arguments["minute"] as? Number)?.toInt() ?: 0
        if (hour !in 0..23 || minute !in 0..59) {
            return McpToolResult(listOf(mapOf("type" to "text", "text" to "hour must be 0..23 and minute must be 0..59.")), isError = true)
        }
        val label = (arguments["message"] as? String).orEmpty().trim().ifBlank { "Orion Alarm" }
        val skipUi = (arguments["skip_ui"] as? Boolean) ?: false
        val formatted = "%02d:%02d".format(hour, minute)

        evaluateAndApprove(
            toolName = "set_alarm",
            clientName = clientName,
            autonomy = autonomy,
            requireApprovalForSensitive = requireApprovalForSensitive,
            isReadOnly = false,
            isSensitive = false,
            targetSummary = "$formatted ($label)",
            approvalPrompt = "Set alarm for $formatted ('$label')?",
            awaitApproval = awaitApproval,
            recordAudit = recordAudit
        )?.let { return it }

        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, skipUi)
        }
        return launchIntentSafely(
            intent = intent,
            clientName = clientName,
            toolName = "set_alarm",
            successMessage = "Dispatched alarm for $formatted ('$label').",
            failurePrefix = "Could not set alarm",
            recordAudit = recordAudit
        )
    }

    suspend fun handleSetTimer(
        arguments: Map<String, Any?>,
        clientName: String,
        autonomy: AutonomyLevel,
        requireApprovalForSensitive: Boolean,
        awaitApproval: suspend (String, String) -> Boolean,
        recordAudit: (String, String, String, String) -> Unit
    ): McpToolResult {
        val seconds = (arguments["seconds"] as? Number)?.toInt()
            ?: return McpToolResult(listOf(mapOf("type" to "text", "text" to "Parameter 'seconds' (>0) is required.")), isError = true)
        if (seconds <= 0) {
            return McpToolResult(listOf(mapOf("type" to "text", "text" to "Parameter 'seconds' must be greater than 0.")), isError = true)
        }
        val label = (arguments["message"] as? String).orEmpty().trim().ifBlank { "Orion Timer" }
        val skipUi = (arguments["skip_ui"] as? Boolean) ?: false

        evaluateAndApprove(
            toolName = "set_timer",
            clientName = clientName,
            autonomy = autonomy,
            requireApprovalForSensitive = requireApprovalForSensitive,
            isReadOnly = false,
            isSensitive = false,
            targetSummary = "${seconds}s ($label)",
            approvalPrompt = "Start a ${seconds}s timer ('$label')?",
            awaitApproval = awaitApproval,
            recordAudit = recordAudit
        )?.let { return it }

        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, skipUi)
        }
        return launchIntentSafely(
            intent = intent,
            clientName = clientName,
            toolName = "set_timer",
            successMessage = "Dispatched ${seconds}s timer ('$label').",
            failurePrefix = "Could not start timer",
            recordAudit = recordAudit
        )
    }

    suspend fun handleOpenCamera(
        arguments: Map<String, Any?>,
        clientName: String,
        autonomy: AutonomyLevel,
        requireApprovalForSensitive: Boolean,
        awaitApproval: suspend (String, String) -> Boolean,
        recordAudit: (String, String, String, String) -> Unit
    ): McpToolResult {
        val mode = (arguments["mode"] as? String).orEmpty().lowercase().trim().ifBlank { "photo" }
        evaluateAndApprove(
            toolName = "open_camera",
            clientName = clientName,
            autonomy = autonomy,
            requireApprovalForSensitive = requireApprovalForSensitive,
            isReadOnly = false,
            isSensitive = false,
            targetSummary = mode,
            approvalPrompt = "Open Android camera ($mode mode)?",
            awaitApproval = awaitApproval,
            recordAudit = recordAudit
        )?.let { return it }

        val action = if (mode == "video") MediaStore.INTENT_ACTION_VIDEO_CAMERA else MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA
        return launchIntentSafely(
            intent = Intent(action),
            clientName = clientName,
            toolName = "open_camera",
            successMessage = "Opened Android camera in $mode mode.",
            failurePrefix = "Could not open camera",
            recordAudit = recordAudit
        )
    }

    suspend fun handleOpenDialer(
        arguments: Map<String, Any?>,
        clientName: String,
        autonomy: AutonomyLevel,
        requireApprovalForSensitive: Boolean,
        awaitApproval: suspend (String, String) -> Boolean,
        recordAudit: (String, String, String, String) -> Unit
    ): McpToolResult {
        val phone = (arguments["phone_number"] as? String).orEmpty().trim()
        if (phone.isEmpty()) {
            return McpToolResult(listOf(mapOf("type" to "text", "text" to "Parameter 'phone_number' is required.")), isError = true)
        }
        evaluateAndApprove(
            toolName = "open_dialer",
            clientName = clientName,
            autonomy = autonomy,
            requireApprovalForSensitive = requireApprovalForSensitive,
            isReadOnly = false,
            isSensitive = true,
            targetSummary = "dial $phone",
            approvalPrompt = "Open phone dialer prefilled with '$phone'? (User places the call.)",
            awaitApproval = awaitApproval,
            recordAudit = recordAudit
        )?.let { return it }

        return launchIntentSafely(
            intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(phone)}")),
            clientName = clientName,
            toolName = "open_dialer",
            successMessage = "Opened dialer with prefilled number.",
            failurePrefix = "Could not open dialer",
            recordAudit = recordAudit
        )
    }

    suspend fun handleComposeSms(
        arguments: Map<String, Any?>,
        clientName: String,
        autonomy: AutonomyLevel,
        requireApprovalForSensitive: Boolean,
        awaitApproval: suspend (String, String) -> Boolean,
        recordAudit: (String, String, String, String) -> Unit
    ): McpToolResult {
        val phone = (arguments["phone_number"] as? String).orEmpty().trim()
        val body = (arguments["body"] as? String).orEmpty()
        if (phone.isEmpty() && body.isEmpty()) {
            return McpToolResult(listOf(mapOf("type" to "text", "text" to "Provide 'phone_number' or 'body'.")), isError = true)
        }
        evaluateAndApprove(
            toolName = "compose_sms",
            clientName = clientName,
            autonomy = autonomy,
            requireApprovalForSensitive = requireApprovalForSensitive,
            isReadOnly = false,
            isSensitive = true,
            targetSummary = "draft SMS to ${phone.ifBlank { "(recipient)" }}",
            approvalPrompt = "Open SMS draft to '${phone.ifBlank { "choose contact" }}'?",
            awaitApproval = awaitApproval,
            recordAudit = recordAudit
        )?.let { return it }

        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(phone)}")).apply {
            if (body.isNotEmpty()) putExtra("sms_body", body)
        }
        return launchIntentSafely(
            intent = intent,
            clientName = clientName,
            toolName = "compose_sms",
            successMessage = "Opened SMS draft composer (user must confirm Send).",
            failurePrefix = "Could not open SMS composer",
            recordAudit = recordAudit
        )
    }

    suspend fun handleComposeEmail(
        arguments: Map<String, Any?>,
        clientName: String,
        autonomy: AutonomyLevel,
        requireApprovalForSensitive: Boolean,
        awaitApproval: suspend (String, String) -> Boolean,
        recordAudit: (String, String, String, String) -> Unit
    ): McpToolResult {
        val to = (arguments["to"] as? String).orEmpty().trim()
        val subject = (arguments["subject"] as? String).orEmpty().trim()
        val body = (arguments["body"] as? String).orEmpty()
        evaluateAndApprove(
            toolName = "compose_email",
            clientName = clientName,
            autonomy = autonomy,
            requireApprovalForSensitive = requireApprovalForSensitive,
            isReadOnly = false,
            isSensitive = true,
            targetSummary = "draft email to ${to.ifBlank { "(recipient)" }}",
            approvalPrompt = "Open email draft to '${to.ifBlank { "choose recipient" }}' (${subject.ifBlank { "no subject" }})?",
            awaitApproval = awaitApproval,
            recordAudit = recordAudit
        )?.let { return it }

        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${Uri.encode(to)}")).apply {
            if (subject.isNotEmpty()) putExtra(Intent.EXTRA_SUBJECT, subject)
            if (body.isNotEmpty()) putExtra(Intent.EXTRA_TEXT, body)
        }
        return launchIntentSafely(
            intent = intent,
            clientName = clientName,
            toolName = "compose_email",
            successMessage = "Opened email draft composer (user must confirm Send).",
            failurePrefix = "Could not open email app",
            recordAudit = recordAudit
        )
    }

    suspend fun handleCreateCalendarEvent(
        arguments: Map<String, Any?>,
        clientName: String,
        autonomy: AutonomyLevel,
        requireApprovalForSensitive: Boolean,
        awaitApproval: suspend (String, String) -> Boolean,
        recordAudit: (String, String, String, String) -> Unit
    ): McpToolResult {
        val title = (arguments["title"] as? String).orEmpty().trim()
        if (title.isEmpty()) {
            return McpToolResult(listOf(mapOf("type" to "text", "text" to "Parameter 'title' is required.")), isError = true)
        }
        val location = (arguments["location"] as? String).orEmpty().trim()
        val description = (arguments["description"] as? String).orEmpty().trim()
        val beginMs = (arguments["begin_ms"] as? Number)?.toLong()
        val endMs = (arguments["end_ms"] as? Number)?.toLong()

        evaluateAndApprove(
            toolName = "create_calendar_event",
            clientName = clientName,
            autonomy = autonomy,
            requireApprovalForSensitive = requireApprovalForSensitive,
            isReadOnly = false,
            isSensitive = false,
            targetSummary = title,
            approvalPrompt = "Open Calendar to add event '$title'?",
            awaitApproval = awaitApproval,
            recordAudit = recordAudit
        )?.let { return it }

        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, title)
            if (location.isNotEmpty()) putExtra(CalendarContract.Events.EVENT_LOCATION, location)
            if (description.isNotEmpty()) putExtra(CalendarContract.Events.DESCRIPTION, description)
            if (beginMs != null) putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, beginMs)
            if (endMs != null) putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMs)
        }
        return launchIntentSafely(
            intent = intent,
            clientName = clientName,
            toolName = "create_calendar_event",
            successMessage = "Opened Calendar event draft for '$title'.",
            failurePrefix = "Could not open Calendar app",
            recordAudit = recordAudit
        )
    }

    suspend fun handleOpenMaps(
        arguments: Map<String, Any?>,
        clientName: String,
        autonomy: AutonomyLevel,
        requireApprovalForSensitive: Boolean,
        awaitApproval: suspend (String, String) -> Boolean,
        recordAudit: (String, String, String, String) -> Unit
    ): McpToolResult {
        val query = (arguments["query"] as? String).orEmpty().trim()
        val lat = (arguments["lat"] as? Number)?.toDouble()
        val lng = (arguments["lng"] as? Number)?.toDouble()
        if (query.isEmpty() && (lat == null || lng == null)) {
            return McpToolResult(listOf(mapOf("type" to "text", "text" to "Provide 'query' or both 'lat' and 'lng'.")), isError = true)
        }
        val uriString = if (lat != null && lng != null) {
            if (query.isNotEmpty()) "geo:$lat,$lng?q=$lat,$lng(${Uri.encode(query)})" else "geo:$lat,$lng"
        } else {
            "geo:0,0?q=${Uri.encode(query)}"
        }

        evaluateAndApprove(
            toolName = "open_maps",
            clientName = clientName,
            autonomy = autonomy,
            requireApprovalForSensitive = requireApprovalForSensitive,
            isReadOnly = false,
            isSensitive = false,
            targetSummary = query.ifBlank { "$lat,$lng" },
            approvalPrompt = "Open Maps for '${query.ifBlank { "$lat,$lng" }}'?",
            awaitApproval = awaitApproval,
            recordAudit = recordAudit
        )?.let { return it }

        return launchIntentSafely(
            intent = Intent(Intent.ACTION_VIEW, Uri.parse(uriString)),
            clientName = clientName,
            toolName = "open_maps",
            successMessage = "Opened Maps for '${query.ifBlank { "$lat,$lng" }}'.",
            failurePrefix = "Could not open Maps app",
            recordAudit = recordAudit
        )
    }
}
