package com.example.orion.engine

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.MediaStore
import com.example.orion.cloud.OrionDeviceSecurityPolicy

/**
 * Application listing, launching, and safe allowlisted Android Intent controller.
 * Uses scoped <queries> package visibility (never QUERY_ALL_PACKAGES).
 */
class AppController(private val context: Context) {

    fun listLaunchableApps(queryFilter: String = ""): List<Map<String, String>> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }
        val filter = queryFilter.trim().lowercase()
        return resolved
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                val label = info.loadLabel(pm)?.toString().orEmpty().ifBlank { pkg }
                if (filter.isNotEmpty() &&
                    !label.lowercase().contains(filter) &&
                    !pkg.lowercase().contains(filter)
                ) {
                    return@mapNotNull null
                }
                mapOf(
                    "label" to label,
                    "package" to pkg,
                    "denylisted" to OrionDeviceSecurityPolicy.isDenylistedPackage(pkg).toString(),
                )
            }
            .distinctBy { it["package"] }
            .sortedBy { it["label"]?.lowercase() }
    }

    fun launchApp(packageName: String): ExecutionResult {
        val pkg = packageName.trim()
        if (pkg.isBlank()) {
            return ExecutionResult(
                commandId = "app_launch",
                tool = "app.launch",
                status = ExecutionStatus.ERROR,
                summary = "Missing package name.",
                errorCode = "INVALID_ARGUMENTS",
                tier = ToolRiskTier.T1_STANDARD,
            )
        }
        if (OrionDeviceSecurityPolicy.isDenylistedPackage(pkg)) {
            return ExecutionResult(
                commandId = "app_launch",
                tool = "app.launch",
                status = ExecutionStatus.DENIED_POLICY,
                summary = "Blocked launching restricted package '$pkg' by security policy.",
                errorCode = "DENYLISTED_APP",
                tier = ToolRiskTier.T1_STANDARD,
            )
        }
        val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)
            ?: return ExecutionResult(
                commandId = "app_launch",
                tool = "app.launch",
                status = ExecutionStatus.ERROR,
                summary = "No launchable Activity found for '$pkg' (not installed or hidden by Android 11+ <queries>).",
                errorCode = "APP_NOT_FOUND",
                data = mapOf("package" to pkg, "launched" to "false"),
                tier = ToolRiskTier.T1_STANDARD,
            )
        return runCatching {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            ExecutionResult(
                commandId = "app_launch",
                tool = "app.launch",
                status = ExecutionStatus.SUCCESS,
                summary = "Launched application '$pkg'.",
                data = mapOf("package" to pkg, "launched" to "true"),
                tier = ToolRiskTier.T1_STANDARD,
            )
        }.getOrElse { err ->
            ExecutionResult(
                commandId = "app_launch",
                tool = "app.launch",
                status = ExecutionStatus.ERROR,
                summary = "Failed to launch '$pkg': ${err.localizedMessage ?: "Unknown error"}",
                errorCode = "LAUNCH_FAILED",
                data = mapOf("package" to pkg, "launched" to "false"),
                tier = ToolRiskTier.T1_STANDARD,
            )
        }
    }

    /**
     * Opens an allowlisted Android intent safely.
     * Supports: view_url (https only), open_map (geo:), dial (ACTION_DIAL), sms_draft (smsto:),
     * email_draft (mailto:), share_text (ACTION_SEND), set_alarm, set_timer, calendar_insert, camera.
     * Auto-send SMS and direct CALL placement are intentionally blocked.
     */
    fun openAllowedIntent(
        action: String,
        target: String,
        extras: Map<String, String> = emptyMap(),
    ): ExecutionResult {
        val kind = action.lowercase().trim()
        val intent: Intent = when (kind) {
            "view_url", "open_url" -> {
                if (!OrionDeviceSecurityPolicy.isAllowedHttpsUrl(target)) {
                    return deniedIntent("Only valid https:// URLs are permitted.")
                }
                Intent(Intent.ACTION_VIEW, Uri.parse(target.trim()))
            }
            "open_map", "geo" -> {
                val trimmedTarget = target.trim()
                if (trimmedTarget.isBlank() || trimmedTarget.any { it.code < 0x20 }) {
                    return deniedIntent("Provide a valid map query or coordinates.")
                }
                val uri = if (trimmedTarget.startsWith("geo:", ignoreCase = true)) {
                    val body = trimmedTarget.substring(4)
                    if (!Regex("^-?\\d+(\\.\\d+)?,-?\\d+(\\.\\d+)?(\\?.*)?$").matches(body)) {
                        Uri.parse("geo:0,0?q=${Uri.encode(body)}")
                    } else {
                        Uri.parse(trimmedTarget)
                    }
                } else {
                    Uri.parse("geo:0,0?q=${Uri.encode(trimmedTarget)}")
                }
                Intent(Intent.ACTION_VIEW, uri)
            }
            "dial" -> {
                if (target.contains('*') || target.contains('#')) {
                    return deniedIntent("USSD codes (* or #) are blocked for security.")
                }
                val clean = target.filter { it.isDigit() || it == '+' }
                if (clean.isBlank()) return deniedIntent("Provide a valid phone number for dial draft.")
                Intent(Intent.ACTION_DIAL, Uri.parse("tel:$clean"))
            }
            "sms_draft" -> {
                val clean = target.filter { it.isDigit() || it == '+' }
                Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$clean")).apply {
                    extras["body"]?.let { putExtra("sms_body", it) }
                }
            }
            "email_draft" -> {
                Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${Uri.encode(target.trim())}")).apply {
                    extras["subject"]?.let { putExtra(Intent.EXTRA_SUBJECT, it) }
                    extras["body"]?.let { putExtra(Intent.EXTRA_TEXT, it) }
                }
            }
            "share_text" -> {
                val text = extras["text"].orEmpty().ifBlank { target }
                if (text.isBlank()) return deniedIntent("Provide non-empty text to share.")
                Intent.createChooser(
                    Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, text)
                    },
                    extras["title"] ?: "Share via Orion"
                )
            }
            "set_alarm" -> {
                val hour = extras["hour"]?.toIntOrNull()?.coerceIn(0, 23) ?: return deniedIntent("Alarm requires hour (0-23).")
                val minute = extras["minute"]?.toIntOrNull()?.coerceIn(0, 59) ?: 0
                Intent(AlarmClock.ACTION_SET_ALARM).apply {
                    putExtra(AlarmClock.EXTRA_HOUR, hour)
                    putExtra(AlarmClock.EXTRA_MINUTES, minute)
                    extras["message"]?.let { putExtra(AlarmClock.EXTRA_MESSAGE, it) }
                }
            }
            "set_timer" -> {
                val seconds = extras["seconds"]?.toIntOrNull()?.coerceAtLeast(1)
                    ?: return deniedIntent("Timer requires positive seconds.")
                Intent(AlarmClock.ACTION_SET_TIMER).apply {
                    putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                    extras["message"]?.let { putExtra(AlarmClock.EXTRA_MESSAGE, it) }
                }
            }
            "calendar_insert" -> {
                Intent(Intent.ACTION_INSERT).apply {
                    data = CalendarContract.Events.CONTENT_URI
                    extras["title"]?.let { putExtra(CalendarContract.Events.TITLE, it) }
                    extras["description"]?.let { putExtra(CalendarContract.Events.DESCRIPTION, it) }
                    extras["location"]?.let { putExtra(CalendarContract.Events.EVENT_LOCATION, it) }
                }
            }
            "camera" -> Intent(MediaStore.ACTION_IMAGE_CAPTURE)
            else -> return deniedIntent("Unsupported or disallowed intent action '$action'.")
        }

        return runCatching {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            ExecutionResult(
                commandId = "intent_open",
                tool = "app.open_intent",
                status = ExecutionStatus.SUCCESS,
                summary = "Opened Android intent '$kind'.",
                data = mapOf("action" to kind, "launched" to "true"),
                tier = ToolRiskTier.T1_STANDARD,
            )
        }.getOrElse { err ->
            ExecutionResult(
                commandId = "intent_open",
                tool = "app.open_intent",
                status = ExecutionStatus.ERROR,
                summary = "No handler available for intent '$kind': ${err.localizedMessage ?: "Unresolved"}",
                errorCode = "INTENT_UNRESOLVED",
                data = mapOf("action" to kind, "launched" to "false"),
                tier = ToolRiskTier.T1_STANDARD,
            )
        }
    }

    private fun deniedIntent(reason: String) = ExecutionResult(
        commandId = "intent_open",
        tool = "app.open_intent",
        status = ExecutionStatus.DENIED_POLICY,
        summary = reason,
        errorCode = "INTENT_POLICY_BLOCKED",
        tier = ToolRiskTier.T1_STANDARD,
    )
}
