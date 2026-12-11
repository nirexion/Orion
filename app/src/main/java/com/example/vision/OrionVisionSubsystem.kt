package com.example.vision

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import com.example.agent.IdentifiedUiElement
import com.example.agent.UiElementIdentifierEngine
import com.example.orion.accessibility.OrionAccessibilityStateBus
import com.example.orion.bridge.ObservationCaptureMode
import com.example.orion.bridge.ScreenshotRetentionPolicy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

data class VisionPerceptionState(
    val isLiveMediaProjectionActive: Boolean = false,
    val isProcessingOcr: Boolean = false,
    val observationMode: ObservationCaptureMode = ObservationCaptureMode.AFTER_ACTION,
    val retentionPolicy: ScreenshotRetentionPolicy = ScreenshotRetentionPolicy.IMMEDIATE_AFTER_TRANSMIT,
    val isAutomationSessionActive: Boolean = false,
    val capturedFrameCount: Int = 0,
    val latestOcrText: String = "",
    val latestPreviewJpegBytes: ByteArray? = null,
    val latestScreenshotBase64: String? = null,
    val lastScreenshotCapturedAtMs: Long = 0L,
    val lastScreenshotSuppressedForPrivacy: Boolean = false,
    val detectedUiElements: List<IdentifiedUiElement> = emptyList(),
    val screenStateSignature: String = "0x00000000",
    val stateComparisonSummary: String = "No prior screen frame recorded.",
    val lastCaptureSource: String = "Standby (Awaiting explicit user consent)",
    val statusNotice: String = "MediaProjection requires explicit Android user consent per session.",
    val lastTimestamp: Long = 0L
) {
    val hasActiveTemporaryScreenshot: Boolean
        get() = latestPreviewJpegBytes != null || !latestScreenshotBase64.isNullOrBlank()
}

/**
 * Screen Observation & Temporary Screenshot Cache (screen-observer).
 * - Respects ObservationCaptureMode (On-Demand / After-Action / Event-Triggered / Periodic Active Only).
 * - Suppresses screenshot storage whenever Accessibility detects a password, MFA, or OAuth screen.
 * - Enforces configurable ScreenshotRetentionPolicy (Immediate After Send / 5 Min / Session End).
 */
object OrionVisionStateHolder {
    private val elementIdentifier = UiElementIdentifierEngine()

    private val _state = MutableStateFlow(VisionPerceptionState())
    val state: StateFlow<VisionPerceptionState> = _state.asStateFlow()

    @Volatile
    private var pendingOneShotCaptureRequest: Boolean = false

    @Volatile
    private var lastObservedAccessibilityHash: String = ""

    fun configurePolicies(
        observationMode: ObservationCaptureMode,
        retentionPolicy: ScreenshotRetentionPolicy
    ) {
        _state.value = _state.value.copy(
            observationMode = observationMode,
            retentionPolicy = retentionPolicy
        )
        enforceRetentionExpiryNow()
    }

    fun setAutomationSessionActive(active: Boolean) {
        _state.value = _state.value.copy(isAutomationSessionActive = active)
        if (!active && _state.value.retentionPolicy == ScreenshotRetentionPolicy.SESSION_END) {
            purgeTemporaryScreenshots("Temporary screenshots purged at session end.")
        }
    }

    fun requestSingleCaptureFrame() {
        pendingOneShotCaptureRequest = true
    }

    fun shouldProcessIncomingProjectionFrame(nowMs: Long, lastProcessedAtMs: Long): Boolean {
        val current = _state.value
        val accSnap = OrionAccessibilityStateBus.snapshot.value

        // Never capture screenshots while a password, MFA, or sensitive OAuth prompt is visible
        if (accSnap.sensitiveAuthDetected) {
            if (!current.lastScreenshotSuppressedForPrivacy) {
                _state.value = current.copy(
                    latestPreviewJpegBytes = null,
                    latestScreenshotBase64 = null,
                    lastScreenshotSuppressedForPrivacy = true,
                    statusNotice = "Screen capture paused automatically on protected authentication/password screen."
                )
            }
            return false
        }

        if (pendingOneShotCaptureRequest) {
            pendingOneShotCaptureRequest = false
            return true
        }

        return when (current.observationMode) {
            ObservationCaptureMode.ON_DEMAND -> false
            ObservationCaptureMode.AFTER_ACTION -> {
                // Capture once immediately when projection starts so preview is populated, then only on demand/after actions
                current.capturedFrameCount == 0
            }
            ObservationCaptureMode.EVENT_TRIGGERED -> {
                val changed = accSnap.hierarchyHash != lastObservedAccessibilityHash
                if (changed && nowMs - lastProcessedAtMs >= 1500L) {
                    lastObservedAccessibilityHash = accSnap.hierarchyHash
                    true
                } else {
                    current.capturedFrameCount == 0
                }
            }
            ObservationCaptureMode.PERIODIC_ACTIVE -> {
                // Never capture continuously while idle — only while automation session is active!
                (current.isAutomationSessionActive && nowMs - lastProcessedAtMs >= 4000L) ||
                    current.capturedFrameCount == 0
            }
        }
    }

    fun setLiveCaptureStatus(active: Boolean, notice: String) {
        _state.value = _state.value.copy(
            isLiveMediaProjectionActive = active,
            statusNotice = notice
        )
        if (!active && _state.value.retentionPolicy == ScreenshotRetentionPolicy.SESSION_END) {
            purgeTemporaryScreenshots("Live screen capture ended; temporary screenshots purged.")
        }
    }

    fun enforceRetentionExpiryNow(nowMs: Long = System.currentTimeMillis()) {
        val current = _state.value
        val ttl = current.retentionPolicy.ttlMs
        if (ttl > 0L && current.lastScreenshotCapturedAtMs > 0L &&
            nowMs - current.lastScreenshotCapturedAtMs >= ttl
        ) {
            purgeTemporaryScreenshots("Temporary screenshot expired per ${current.retentionPolicy.label} policy.")
        }
    }

    /**
     * Returns the current sanitized base64 JPEG screenshot for transmission to the selected AI provider,
     * and immediately purges the in-memory copy if retention policy is IMMEDIATE_AFTER_TRANSMIT.
     */
    fun consumeScreenshotBase64ForAiTransmission(): String? {
        enforceRetentionExpiryNow()
        val accSnap = OrionAccessibilityStateBus.snapshot.value
        if (accSnap.sensitiveAuthDetected) return null

        val current = _state.value
        val payload = current.latestScreenshotBase64
        if (payload != null && current.retentionPolicy == ScreenshotRetentionPolicy.IMMEDIATE_AFTER_TRANSMIT) {
            _state.value = current.copy(
                latestScreenshotBase64 = null,
                statusNotice = "Screenshot transmitted to selected AI provider and temporary payload purged immediately."
            )
        }
        return payload
    }

    fun purgeTemporaryScreenshots(reason: String = "Temporary screenshots manually purged.") {
        _state.value = _state.value.copy(
            latestPreviewJpegBytes = null,
            latestScreenshotBase64 = null,
            lastScreenshotCapturedAtMs = 0L,
            statusNotice = reason
        )
    }

    fun recordOcrResult(
        recognizedText: String,
        textBlocks: List<String>,
        sourceLabel: String
    ) {
        val current = _state.value
        val cleanText = recognizedText.trim()
        val elements = elementIdentifier.extractElementsFromOcr(cleanText, textBlocks)
        val newHash = "0x" + Integer.toHexString(cleanText.hashCode()).uppercase()
        val diffSummary = when {
            current.screenStateSignature == "0x00000000" ->
                "Initial baseline frame indexed (${elements.size} UI elements)."
            current.screenStateSignature == newHash ->
                "Screen state unchanged (hash $newHash matches previous frame)."
            else ->
                "Screen state transition detected (${current.screenStateSignature} -> $newHash, ${elements.size} UI nodes)."
        }

        _state.value = current.copy(
            isProcessingOcr = false,
            capturedFrameCount = current.capturedFrameCount + 1,
            latestOcrText = if (cleanText.isNotEmpty()) cleanText else "[Frame analyzed: 0 text blocks detected]",
            detectedUiElements = elements,
            screenStateSignature = newHash,
            stateComparisonSummary = diffSummary,
            lastCaptureSource = sourceLabel,
            lastScreenshotSuppressedForPrivacy = false,
            statusNotice = "Observed $sourceLabel (${elements.size} UI elements).",
            lastTimestamp = System.currentTimeMillis()
        )
    }

    suspend fun analyzeImageUriWithMlKit(context: Context, uri: Uri) {
        _state.value = _state.value.copy(
            isProcessingOcr = true,
            statusNotice = "Encoding imported screenshot and running ML Kit OCR…"
        )
        try {
            val decodedBitmap = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            }
            if (decodedBitmap != null) {
                try {
                    analyzeBitmapWithMlKit(decodedBitmap, "Imported Screenshot")
                } finally {
                    if (!decodedBitmap.isRecycled) decodedBitmap.recycle()
                }
            } else {
                val inputImage = withContext(Dispatchers.IO) { InputImage.fromFilePath(context, uri) }
                runMlKitOnInputImage(inputImage, "Imported Screenshot")
            }
        } catch (e: Exception) {
            _state.value = _state.value.copy(
                isProcessingOcr = false,
                statusNotice = "Image decode error: ${e.localizedMessage ?: "unable to read image"}"
            )
        }
    }

    suspend fun analyzeBitmapWithMlKit(bitmap: Bitmap, sourceLabel: String) {
        val accSnap = OrionAccessibilityStateBus.snapshot.value
        if (accSnap.sensitiveAuthDetected) {
            _state.value = _state.value.copy(
                isProcessingOcr = false,
                lastScreenshotSuppressedForPrivacy = true,
                statusNotice = "Suppressed screenshot capture on protected auth/password screen."
            )
            return
        }

        _state.value = _state.value.copy(isProcessingOcr = true)
        try {
            // Create compact downscaled JPEG for live preview & multimodal AI bridge payload (memory-safe)
            val jpegBytes = withContext(Dispatchers.Default) {
                encodeCompactJpeg(bitmap, maxEdgePx = 768, quality = 72)
            }
            val base64Jpeg = withContext(Dispatchers.Default) {
                Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
            }
            _state.value = _state.value.copy(
                latestPreviewJpegBytes = jpegBytes,
                latestScreenshotBase64 = base64Jpeg,
                lastScreenshotCapturedAtMs = System.currentTimeMillis(),
                lastScreenshotSuppressedForPrivacy = false
            )

            val inputImage = InputImage.fromBitmap(bitmap, 0)
            runMlKitOnInputImage(inputImage, sourceLabel)
        } catch (e: Exception) {
            _state.value = _state.value.copy(
                isProcessingOcr = false,
                statusNotice = "Screen frame analysis error: ${e.localizedMessage}"
            )
        }
    }

    private fun encodeCompactJpeg(source: Bitmap, maxEdgePx: Int, quality: Int): ByteArray {
        val w = source.width.coerceAtLeast(1)
        val h = source.height.coerceAtLeast(1)
        val scale = minOf(1f, maxEdgePx.toFloat() / maxOf(w, h).toFloat())
        val targetW = (w * scale).toInt().coerceAtLeast(1)
        val targetH = (h * scale).toInt().coerceAtLeast(1)
        val scaled = if (scale < 0.99f) {
            Bitmap.createScaledBitmap(source, targetW, targetH, true)
        } else {
            source
        }
        return try {
            ByteArrayOutputStream().use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
                out.toByteArray()
            }
        } finally {
            if (scaled !== source && !scaled.isRecycled) {
                scaled.recycle()
            }
        }
    }

    private suspend fun runMlKitOnInputImage(inputImage: InputImage, sourceLabel: String) {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val result = suspendCancellableCoroutine { continuation ->
            recognizer.process(inputImage)
                .addOnSuccessListener { visionText ->
                    if (continuation.isActive) {
                        val blocks = visionText.textBlocks.map { it.text }
                        continuation.resume(visionText.text to blocks)
                    }
                }
                .addOnFailureListener {
                    if (continuation.isActive) {
                        continuation.resume(null)
                    }
                }
        }
        if (result != null && result.first.isNotBlank()) {
            recordOcrResult(
                recognizedText = result.first,
                textBlocks = result.second,
                sourceLabel = sourceLabel
            )
        } else {
            recordOcrResult(
                recognizedText = "",
                textBlocks = emptyList(),
                sourceLabel = "$sourceLabel (Visual frame captured)"
            )
        }
    }
}
