package com.example.orion.engine

import android.content.Context
import android.os.Build
import com.example.orion.accessibility.OrionAccessibilityStateBus
import com.example.vision.OrionVisionStateHolder

/**
 * Captures authorized screen information WITHOUT secret or background recording.
 * Uses AccessibilityService UI metadata and, strictly when the user consented to
 * a per-session MediaProjection capture, surfaces the latest OCR summary.
 */
class ScreenInteractionController(
    private val context: Context,
    private val accessibilityController: AccessibilityController,
) {

    fun captureScreenInfo(): ExecutionResult {
        val accSnap = OrionAccessibilityStateBus.snapshot.value
        val vision = OrionVisionStateHolder.state.value

        if (!accSnap.isConnected && !vision.isLiveMediaProjectionActive) {
            return ExecutionResult(
                commandId = "screen_capture_info",
                tool = "screen.capture_info",
                status = ExecutionStatus.PERMISSION_REQUIRED,
                summary = "Screen info unavailable: enable AccessibilityService or grant per-session MediaProjection consent. Orion never secretly records the screen.",
                errorCode = "SCREEN_CONSENT_REQUIRED",
                data = mapOf(
                    "accessibility_connected" to "false",
                    "media_projection_active" to "false",
                    "api_level" to Build.VERSION.SDK_INT.toString(),
                    "take_screenshot_supported" to (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P).toString(),
                ),
                tier = ToolRiskTier.T0_READ_ONLY,
            )
        }

        if (accSnap.sensitiveAuthDetected || vision.lastScreenshotSuppressedForPrivacy) {
            return ExecutionResult(
                commandId = "screen_capture_info",
                tool = "screen.capture_info",
                status = ExecutionStatus.DENIED_POLICY,
                summary = "Screen capture suppressed for privacy (password, MFA, or authentication screen detected).",
                errorCode = "PRIVACY_SUPPRESSED",
                data = mapOf(
                    "active_package" to accSnap.activePackageName,
                    "sensitive_auth_detected" to "true",
                ),
                tier = ToolRiskTier.T0_READ_ONLY,
            )
        }

        val dm = context.resources.displayMetrics
        val data = buildMap {
            put("screen_width_px", dm.widthPixels.toString())
            put("screen_height_px", dm.heightPixels.toString())
            put("density_dpi", dm.densityDpi.toString())
            put("accessibility_connected", accSnap.isConnected.toString())
            put("active_package", accSnap.activePackageName)
            put("window_class", accSnap.activeWindowClass)
            put("ui_node_count", accSnap.nodes.size.toString())
            put("interactive_node_count", accSnap.interactiveNodesCount.toString())
            put("hierarchy_hash", accSnap.hierarchyHash)
            put("media_projection_active", vision.isLiveMediaProjectionActive.toString())
            put("ocr_available", vision.latestOcrText.isNotBlank().toString())
            if (vision.latestOcrText.isNotBlank()) {
                put("ocr_excerpt", vision.latestOcrText.take(1200))
            }
            put("last_capture_source", vision.lastCaptureSource)
            put("secret_recording", "never")
        }

        val treeSummary = if (accSnap.isConnected) {
            accessibilityController.readVisibleUiTree(maxNodes = 25).items
        } else {
            emptyList()
        }

        return ExecutionResult(
            commandId = "screen_capture_info",
            tool = "screen.capture_info",
            status = ExecutionStatus.SUCCESS,
            summary = "Captured authorized screen info (${accSnap.nodes.size} UI nodes, MediaProjection=${vision.isLiveMediaProjectionActive}).",
            data = data,
            items = treeSummary,
            tier = ToolRiskTier.T0_READ_ONLY,
        )
    }
}
