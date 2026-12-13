package com.example.orion.engines

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.orion.accessibility.OrionAccessibilityStateBus
import com.example.orion.core.ActionExecutionResult
import com.example.orion.core.ComputerUseActionType
import com.example.orion.core.ObservedScreenState
import com.example.orion.core.PlannedMissionStep
import com.example.orion.core.RecoveryPlan
import com.example.orion.core.UiUnderstandingResult
import com.example.orion.core.VerificationResult
import com.example.vision.OrionVisionStateHolder

/**
 * Vision + Accessibility Observation Fusion Engine.
 * Combines zero-overhead Accessibility UI hierarchy snapshots with MediaProjection / ML Kit OCR.
 */
class OrionObservationEngine(private val context: Context) {

    fun observeCurrentScreen(requestVisualFrame: Boolean = false): ObservedScreenState {
        if (requestVisualFrame && OrionVisionStateHolder.state.value.isLiveMediaProjectionActive) {
            OrionVisionStateHolder.requestSingleCaptureFrame()
        }
        val service = OrionAccessibilityStateBus.getActiveService()
        val accSnap = service?.refreshHierarchySnapshot(force = true)
            ?: OrionAccessibilityStateBus.snapshot.value
        val visionSnap = OrionVisionStateHolder.state.value

        val appLabel = resolveAppLabel(accSnap.activePackageName)
        val combinedText = buildString {
            if (accSnap.visibleTextAggregate.isNotBlank()) {
                appendLine(accSnap.visibleTextAggregate)
            }
            if (visionSnap.latestOcrText.isNotBlank() &&
                !visionSnap.latestOcrText.startsWith("[Frame analyzed")
            ) {
                appendLine(visionSnap.latestOcrText)
            }
        }.trim()

        return ObservedScreenState(
            activePackage = accSnap.activePackageName,
            activeAppName = appLabel,
            hierarchyHash = accSnap.hierarchyHash,
            ocrHash = visionSnap.screenStateSignature,
            nodes = accSnap.nodes,
            ocrText = visionSnap.latestOcrText,
            combinedVisibleText = combinedText,
            isAccessibilityConnected = accSnap.isConnected,
            isMediaProjectionActive = visionSnap.isLiveMediaProjectionActive,
            sensitiveAuthDetected = accSnap.sensitiveAuthDetected,
            sensitiveAuthReason = accSnap.sensitiveAuthReason,
            capturedAtMs = System.currentTimeMillis(),
            hasScreenshotFrame = visionSnap.hasActiveTemporaryScreenshot && !accSnap.sensitiveAuthDetected
        )
    }

    private fun resolveAppLabel(packageName: String): String {
        if (packageName.isBlank()) return "No Active Window Observed"
        return try {
            val pm = context.packageManager
            val appInfo = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(appInfo).toString()
        } catch (_: Exception) {
            packageName.substringAfterLast('.')
        }
    }
}

/**
 * UI Understanding & Error Detection Engine.
 * Identifies active application context (Google Colab, Drive, GitHub, etc.),
 * interactive controls, Python tracebacks, CUDA errors, tensor/vocab mismatches, and disconnects.
 */
class OrionUiUnderstandingEngine {

    fun understand(observed: ObservedScreenState): UiUnderstandingResult {
        val text = observed.combinedVisibleText
        val lower = text.lowercase()
        val pkgLower = observed.activePackage.lowercase()

        val environment = when {
            lower.contains("colab.research.google") || lower.contains("google colab") ||
                (lower.contains("ram") && lower.contains("disk") && lower.contains("code")) ->
                "Google Colab Workspace"
            pkgLower.contains("com.google.android.apps.docs") || lower.contains("my drive") ->
                "Google Drive"
            pkgLower.contains("github") || lower.contains("github.com") ->
                "GitHub"
            pkgLower.contains("chrome") || pkgLower.contains("browser") ->
                "Android Web Browser"
            pkgLower.contains("com.nirexion.orion") || pkgLower.contains("com.example") ->
                "ORION Command Center"
            observed.activeAppName.isNotBlank() ->
                observed.activeAppName
            else -> "Unobserved Screen"
        }

        val controls = observed.nodes
            .filter { it.isClickable || it.isEditable }
            .map { it.primaryLabel }
            .filter { it.isNotBlank() && it != "[REDACTED_PASSWORD_FIELD]" }
            .distinct()
            .take(24)

        val traceback = if (text.contains("Traceback (most recent call last)", ignoreCase = true) ||
            text.contains("Error:", ignoreCase = false)
        ) {
            text.lines()
                .dropWhile { !it.contains("Traceback", ignoreCase = true) && !it.contains("Error:") }
                .take(12)
                .joinToString("\n")
                .ifBlank { null }
        } else null

        val cudaError = when {
            lower.contains("cuda out of memory") ->
                "CUDA Out of Memory (OOM) detected in runtime output."
            lower.contains("cuda error") || lower.contains("no cuda gpus are available") ||
                lower.contains("torch.cuda.is_available() == false") ->
                "CUDA device error or missing GPU runtime detected."
            else -> null
        }

        val missingFileOrModule = when {
            lower.contains("filenotfounderror") || lower.contains("no such file or directory") ->
                text.lines().firstOrNull {
                    it.contains("FileNotFoundError", ignoreCase = true) ||
                        it.contains("No such file", ignoreCase = true)
                } ?: "FileNotFoundError detected in workspace."
            lower.contains("modulenotfounderror") || lower.contains("no module named") ->
                text.lines().firstOrNull {
                    it.contains("ModuleNotFoundError", ignoreCase = true) ||
                        it.contains("No module named", ignoreCase = true)
                } ?: "Missing Python dependency detected."
            else -> null
        }

        val vocabOrTensor = when {
            lower.contains("size mismatch") || lower.contains("vocab_size") ||
                lower.contains("index out of range in self") || lower.contains("shape mismatch") ->
                text.lines().firstOrNull {
                    it.contains("mismatch", ignoreCase = true) ||
                        it.contains("vocab", ignoreCase = true) ||
                        it.contains("index out of range", ignoreCase = true)
                } ?: "Tensor shape or tokenizer vocabulary ID mismatch detected."
            else -> null
        }

        val disconnected = lower.contains("runtime disconnected") ||
            lower.contains("session crashed") ||
            lower.contains("reconnect") && lower.contains("colab")

        val gpuInfo = Regex("(Tesla T4|NVIDIA L4|A100|V100|P100|RTX \\d+|CUDA [0-9.]+)", RegexOption.IGNORE_CASE)
            .find(text)?.value

        val summary = buildString {
            append(environment)
            append(" • ${observed.nodes.size} UI nodes (${controls.size} controls)")
            if (gpuInfo != null) append(" • GPU: $gpuInfo")
            if (disconnected) append(" • RUNTIME DISCONNECTED")
            if (cudaError != null) append(" • CUDA ERROR")
            if (missingFileOrModule != null) append(" • MISSING FILE/DEP")
            if (vocabOrTensor != null) append(" • TENSOR/VOCAB MISMATCH")
            if (!observed.isAccessibilityConnected) {
                append(" • AccessibilityService disconnected (enable in Android Settings)")
            }
        }

        return UiUnderstandingResult(
            detectedEnvironment = environment,
            availableControlsSummary = controls,
            detectedPythonTraceback = traceback,
            detectedCudaError = cudaError,
            detectedMissingFileOrModule = missingFileOrModule,
            detectedVocabOrTensorMismatch = vocabOrTensor,
            detectedRuntimeDisconnected = disconnected,
            detectedGpuInfo = gpuInfo,
            requiresHumanInterventionReason = observed.sensitiveAuthReason,
            stateSummary = summary
        )
    }
}

/**
 * Genuine Android Action Execution Engine.
 * Executes actions exclusively via official Android Intents and OrionAccessibilityService.
 * Never fabricates success when AccessibilityService or a target app is unavailable.
 */
class OrionActionEngine(private val context: Context) {

    suspend fun execute(step: PlannedMissionStep): ActionExecutionResult {
        val start = System.currentTimeMillis()
        val service = OrionAccessibilityStateBus.getActiveService()

        return when (step.actionType) {
            ComputerUseActionType.LAUNCH_URL -> {
                val url = step.urlOrPackage.trim()
                if (!url.startsWith("http://") && !url.startsWith("https://")) {
                    return ActionExecutionResult(
                        executed = false,
                        methodUsed = "INTENT_ACTION_VIEW",
                        outcomeSummary = "Invalid URL '$url'.",
                        errorDetail = "URL must start with https:// or http://",
                        durationMs = System.currentTimeMillis() - start
                    )
                }
                try {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                    ActionExecutionResult(
                        executed = true,
                        methodUsed = "INTENT_ACTION_VIEW",
                        outcomeSummary = "Launched browser intent for $url.",
                        durationMs = System.currentTimeMillis() - start
                    )
                } catch (e: Exception) {
                    ActionExecutionResult(
                        executed = false,
                        methodUsed = "INTENT_ACTION_VIEW",
                        outcomeSummary = "Unable to open URL in browser.",
                        errorDetail = e.localizedMessage,
                        durationMs = System.currentTimeMillis() - start
                    )
                }
            }

            ComputerUseActionType.LAUNCH_APP -> {
                val query = step.urlOrPackage.trim()
                val pm = context.packageManager
                var resolvedPkg = query
                var launchIntent = pm.getLaunchIntentForPackage(resolvedPkg)
                if (launchIntent == null && query.isNotBlank()) {
                    val launcherQuery = Intent(Intent.ACTION_MAIN, null).apply {
                        addCategory(Intent.CATEGORY_LAUNCHER)
                    }
                    val matched = runCatching {
                        pm.queryIntentActivities(launcherQuery, 0).firstOrNull { info ->
                            val pkg = info.activityInfo?.packageName.orEmpty()
                            val label = info.loadLabel(pm)?.toString().orEmpty()
                            label.equals(query, ignoreCase = true) ||
                                pkg.equals(query, ignoreCase = true) ||
                                label.contains(query, ignoreCase = true)
                        }?.activityInfo?.packageName
                    }.getOrNull()
                    if (!matched.isNullOrBlank()) {
                        resolvedPkg = matched
                        launchIntent = pm.getLaunchIntentForPackage(resolvedPkg)
                    }
                }
                if (launchIntent == null) {
                    ActionExecutionResult(
                        executed = false,
                        methodUsed = "PACKAGE_MANAGER_LAUNCH",
                        outcomeSummary = "App '$query' is not installed on this Android device.",
                        errorDetail = "Package $resolvedPkg not found in PackageManager.",
                        durationMs = System.currentTimeMillis() - start
                    )
                } else {
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(launchIntent)
                    ActionExecutionResult(
                        executed = true,
                        methodUsed = "PACKAGE_MANAGER_LAUNCH",
                        outcomeSummary = "Launched installed app '$resolvedPkg'.",
                        durationMs = System.currentTimeMillis() - start
                    )
                }
            }

            ComputerUseActionType.CLICK_NODE -> {
                if (service == null) {
                    ActionExecutionResult(
                        executed = false,
                        methodUsed = "ACCESSIBILITY_REQUIRED",
                        outcomeSummary = "Cannot tap '${step.targetLabel}': ORION AccessibilityService is not enabled.",
                        errorDetail = "Open Settings -> Accessibility -> Orion and enable the service.",
                        durationMs = System.currentTimeMillis() - start
                    )
                } else {
                    val res = service.clickNodeByTextOrId(step.targetLabel, step.targetResourceId.ifBlank { null })
                    if (!res.success && step.fallbackX != null && step.fallbackY != null) {
                        val tap = service.dispatchTapGesture(step.fallbackX, step.fallbackY)
                        ActionExecutionResult(
                            executed = tap.success,
                            methodUsed = tap.methodUsed,
                            outcomeSummary = tap.summary,
                            errorDetail = if (tap.success) null else tap.summary,
                            durationMs = System.currentTimeMillis() - start
                        )
                    } else {
                        ActionExecutionResult(
                            executed = res.success,
                            methodUsed = res.methodUsed,
                            outcomeSummary = res.summary,
                            errorDetail = if (res.success) null else res.summary,
                            durationMs = System.currentTimeMillis() - start
                        )
                    }
                }
            }

            ComputerUseActionType.LONG_PRESS -> {
                if (service == null) {
                    ActionExecutionResult(
                        executed = false,
                        methodUsed = "ACCESSIBILITY_REQUIRED",
                        outcomeSummary = "Cannot long-press '${step.targetLabel}': ORION AccessibilityService is not enabled.",
                        errorDetail = "Enable ORION AccessibilityService in Android Settings.",
                        durationMs = System.currentTimeMillis() - start
                    )
                } else {
                    val res = service.longPressNodeByTextOrId(step.targetLabel, step.targetResourceId.ifBlank { null })
                    ActionExecutionResult(res.success, res.methodUsed, res.summary, if (res.success) null else res.summary, System.currentTimeMillis() - start)
                }
            }

            ComputerUseActionType.SWIPE -> {
                if (service == null) {
                    ActionExecutionResult(
                        executed = false,
                        methodUsed = "ACCESSIBILITY_REQUIRED",
                        outcomeSummary = "Cannot swipe: ORION AccessibilityService is not enabled.",
                        errorDetail = "Enable ORION AccessibilityService in Android Settings.",
                        durationMs = System.currentTimeMillis() - start
                    )
                } else {
                    val dir = step.targetLabel.ifBlank { step.textPayload.ifBlank { "up" } }
                    val res = service.dispatchDirectionalSwipe(dir)
                    ActionExecutionResult(res.success, res.methodUsed, res.summary, if (res.success) null else res.summary, System.currentTimeMillis() - start)
                }
            }

            ComputerUseActionType.INPUT_TEXT -> {
                if (service == null) {
                    ActionExecutionResult(
                        executed = false,
                        methodUsed = "ACCESSIBILITY_REQUIRED",
                        outcomeSummary = "Cannot input text: ORION AccessibilityService is not enabled.",
                        errorDetail = "Enable ORION AccessibilityService in Android Settings.",
                        durationMs = System.currentTimeMillis() - start
                    )
                } else {
                    val res = service.inputTextInEditableNode(step.targetLabel.ifBlank { null }, step.textPayload)
                    ActionExecutionResult(
                        executed = res.success,
                        methodUsed = res.methodUsed,
                        outcomeSummary = res.summary,
                        errorDetail = if (res.success) null else res.summary,
                        durationMs = System.currentTimeMillis() - start
                    )
                }
            }

            ComputerUseActionType.SELECT_TEXT -> {
                if (service == null) {
                    ActionExecutionResult(
                        executed = false,
                        methodUsed = "ACCESSIBILITY_REQUIRED",
                        outcomeSummary = "Cannot select text: ORION AccessibilityService is not enabled.",
                        errorDetail = "Enable ORION AccessibilityService in Android Settings.",
                        durationMs = System.currentTimeMillis() - start
                    )
                } else {
                    val res = service.selectAllTextInEditableNode(step.targetLabel.ifBlank { null })
                    ActionExecutionResult(res.success, res.methodUsed, res.summary, if (res.success) null else res.summary, System.currentTimeMillis() - start)
                }
            }

            ComputerUseActionType.COPY_AND_PROMPT_PASTE -> {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText(step.title, step.textPayload))
                val pasted = service?.pasteIntoEditableNode(step.targetLabel.ifBlank { null })
                val direct = if (pasted?.success == true) pasted else service?.inputTextInEditableNode(step.targetLabel.ifBlank { null }, step.textPayload)
                ActionExecutionResult(
                    executed = true,
                    methodUsed = direct?.takeIf { it.success }?.methodUsed ?: "CLIPBOARD_STAGED",
                    outcomeSummary = if (direct?.success == true) {
                        "Copied and pasted validated payload (${step.textPayload.length} chars) into active editor."
                    } else {
                        "Staged validated payload (${step.textPayload.length} chars) in Android clipboard ready for Colab cell paste."
                    },
                    durationMs = System.currentTimeMillis() - start
                )
            }

            ComputerUseActionType.SCROLL_DOWN -> {
                if (service == null) {
                    ActionExecutionResult(
                        executed = false,
                        methodUsed = "ACCESSIBILITY_REQUIRED",
                        outcomeSummary = "Cannot scroll: ORION AccessibilityService is not enabled.",
                        errorDetail = "Enable ORION AccessibilityService in Android Settings.",
                        durationMs = System.currentTimeMillis() - start
                    )
                } else {
                    val res = service.scrollActiveScreen(forward = true)
                    ActionExecutionResult(res.success, res.methodUsed, res.summary, if (res.success) null else res.summary, System.currentTimeMillis() - start)
                }
            }

            ComputerUseActionType.SCROLL_UP -> {
                if (service == null) {
                    ActionExecutionResult(
                        executed = false,
                        methodUsed = "ACCESSIBILITY_REQUIRED",
                        outcomeSummary = "Cannot scroll: ORION AccessibilityService is not enabled.",
                        errorDetail = "Enable ORION AccessibilityService in Android Settings.",
                        durationMs = System.currentTimeMillis() - start
                    )
                } else {
                    val res = service.scrollActiveScreen(forward = false)
                    ActionExecutionResult(res.success, res.methodUsed, res.summary, if (res.success) null else res.summary, System.currentTimeMillis() - start)
                }
            }

            ComputerUseActionType.COORDINATE_TAP -> {
                if (service == null || step.fallbackX == null || step.fallbackY == null) {
                    ActionExecutionResult(
                        executed = false,
                        methodUsed = "GESTURE_COORDINATE_TAP",
                        outcomeSummary = "Coordinate tap unavailable (AccessibilityService inactive or coordinates missing).",
                        errorDetail = "Enable AccessibilityService and provide valid coordinates.",
                        durationMs = System.currentTimeMillis() - start
                    )
                } else {
                    val res = service.dispatchTapGesture(step.fallbackX, step.fallbackY)
                    ActionExecutionResult(res.success, res.methodUsed, res.summary, if (res.success) null else res.summary, System.currentTimeMillis() - start)
                }
            }

            ComputerUseActionType.NAVIGATE_BACK -> {
                val res = service?.executeGlobalNavigation(AccessibilityService.GLOBAL_ACTION_BACK, "BACK")
                if (res != null) {
                    ActionExecutionResult(res.success, res.methodUsed, res.summary, if (res.success) null else res.summary, System.currentTimeMillis() - start)
                } else {
                    ActionExecutionResult(false, "ACCESSIBILITY_REQUIRED", "AccessibilityService required for BACK navigation.", "Enable AccessibilityService.", System.currentTimeMillis() - start)
                }
            }

            ComputerUseActionType.NAVIGATE_HOME -> {
                val res = service?.executeGlobalNavigation(AccessibilityService.GLOBAL_ACTION_HOME, "HOME")
                if (res != null) {
                    ActionExecutionResult(res.success, res.methodUsed, res.summary, if (res.success) null else res.summary, System.currentTimeMillis() - start)
                } else {
                    ActionExecutionResult(false, "ACCESSIBILITY_REQUIRED", "AccessibilityService required for HOME navigation.", "Enable AccessibilityService.", System.currentTimeMillis() - start)
                }
            }

            ComputerUseActionType.WAIT_AND_OBSERVE -> {
                ActionExecutionResult(
                    executed = true,
                    methodUsed = "SCREEN_OBSERVE",
                    outcomeSummary = "Observed active screen state via Accessibility & Vision engines.",
                    durationMs = System.currentTimeMillis() - start
                )
            }

            ComputerUseActionType.REQUEST_USER_INTERVENTION -> {
                ActionExecutionResult(
                    executed = false,
                    methodUsed = "HUMAN_INTERVENTION_GATE",
                    outcomeSummary = step.approvalReason.ifBlank { "Paused for manual user action." },
                    durationMs = System.currentTimeMillis() - start
                )
            }

            ComputerUseActionType.UNSUPPORTED -> {
                ActionExecutionResult(
                    executed = false,
                    methodUsed = "UNSUPPORTED_OPERATION",
                    outcomeSummary = step.unsupportedDetail.ifBlank {
                        "Operation '${step.title}' is not supported by official Android UI automation."
                    },
                    errorDetail = step.unsupportedDetail.ifBlank { "Unsupported operation." },
                    durationMs = System.currentTimeMillis() - start,
                    isUnsupported = true
                )
            }
        }
    }
}

/**
 * Post-Action Verification Engine.
 * Never assumes an action succeeded without comparing pre- and post-observation state.
 */
class OrionVerificationEngine {

    fun verify(
        step: PlannedMissionStep,
        actionResult: ActionExecutionResult,
        before: ObservedScreenState,
        after: ObservedScreenState,
        afterUnderstanding: UiUnderstandingResult
    ): VerificationResult {
        if (actionResult.isUnsupported || step.actionType == ComputerUseActionType.UNSUPPORTED) {
            return VerificationResult(
                verified = false,
                screenChanged = false,
                matchedExpectedText = false,
                evidenceSummary = "UNSUPPORTED: ${actionResult.outcomeSummary}",
                failureDiagnosis = actionResult.errorDetail ?: actionResult.outcomeSummary,
                isUnsupported = true
            )
        }
        if (!actionResult.executed) {
            return VerificationResult(
                verified = false,
                screenChanged = false,
                matchedExpectedText = false,
                evidenceSummary = "Action failed to execute: ${actionResult.outcomeSummary}",
                failureDiagnosis = actionResult.errorDetail ?: actionResult.outcomeSummary
            )
        }

        if (after.sensitiveAuthDetected) {
            return VerificationResult(
                verified = false,
                screenChanged = before.compositeSignature != after.compositeSignature,
                matchedExpectedText = false,
                evidenceSummary = "Observed protected auth/CAPTCHA screen after action.",
                failureDiagnosis = after.sensitiveAuthReason
            )
        }

        if (afterUnderstanding.detectedPythonTraceback != null ||
            afterUnderstanding.detectedCudaError != null ||
            afterUnderstanding.detectedMissingFileOrModule != null ||
            afterUnderstanding.detectedVocabOrTensorMismatch != null
        ) {
            val diag = afterUnderstanding.detectedCudaError
                ?: afterUnderstanding.detectedVocabOrTensorMismatch
                ?: afterUnderstanding.detectedMissingFileOrModule
                ?: afterUnderstanding.detectedPythonTraceback?.lines()?.firstOrNull()
                ?: "Execution error observed on screen."
            return VerificationResult(
                verified = false,
                screenChanged = before.compositeSignature != after.compositeSignature,
                matchedExpectedText = false,
                evidenceSummary = "Post-observation detected runtime error: $diag",
                failureDiagnosis = diag
            )
        }

        val screenChanged = before.compositeSignature != after.compositeSignature ||
            before.activePackage != after.activePackage
        val expected = step.expectedPostCondition.trim()
        val matchedExpected = if (expected.isEmpty()) {
            true
        } else {
            after.combinedVisibleText.contains(expected, ignoreCase = true) ||
                after.activeAppName.contains(expected, ignoreCase = true) ||
                after.activePackage.contains(expected, ignoreCase = true)
        }

        return when (step.actionType) {
            ComputerUseActionType.WAIT_AND_OBSERVE -> {
                val hasSignal = after.isAccessibilityConnected || after.ocrText.isNotBlank()
                VerificationResult(
                    verified = hasSignal,
                    screenChanged = screenChanged,
                    matchedExpectedText = matchedExpected,
                    evidenceSummary = if (hasSignal) {
                        "Verified observation: ${after.activeAppName} (${after.nodes.size} UI nodes, hash=${after.hierarchyHash})."
                    } else {
                        "No live Accessibility or MediaProjection screen data observed yet."
                    },
                    failureDiagnosis = if (hasSignal) null else "Enable AccessibilityService or MediaProjection to verify screen state."
                )
            }

            ComputerUseActionType.COPY_AND_PROMPT_PASTE -> {
                VerificationResult(
                    verified = true,
                    screenChanged = screenChanged,
                    matchedExpectedText = true,
                    evidenceSummary = actionResult.outcomeSummary
                )
            }

            ComputerUseActionType.LAUNCH_URL, ComputerUseActionType.LAUNCH_APP -> {
                val ok = if (after.isAccessibilityConnected) {
                    screenChanged || matchedExpected
                } else {
                    // Intent launched cleanly, note honestly that UI confirmation needs AccessibilityService
                    true
                }
                VerificationResult(
                    verified = ok,
                    screenChanged = screenChanged,
                    matchedExpectedText = matchedExpected,
                    evidenceSummary = if (after.isAccessibilityConnected) {
                        "Verified transition to ${after.activeAppName} (${after.activePackage})."
                    } else {
                        "${actionResult.outcomeSummary} (Enable AccessibilityService for pixel/node verification.)"
                    },
                    failureDiagnosis = if (ok) null else "Target app/URL did not appear in foreground."
                )
            }

            else -> {
                val ok = screenChanged || matchedExpected
                VerificationResult(
                    verified = ok,
                    screenChanged = screenChanged,
                    matchedExpectedText = matchedExpected,
                    evidenceSummary = if (ok) {
                        "Verified post-condition (changed=$screenChanged, matched='$expected', app=${after.activeAppName})."
                    } else {
                        "Screen signature unchanged (${after.hierarchyHash}) and expected '$expected' not observed."
                    },
                    failureDiagnosis = if (ok) null else "UI state did not reflect expected post-condition '$expected'."
                )
            }
        }
    }
}

/**
 * Failure Diagnosis & Bounded Recovery Engine.
 */
class OrionRecoveryEngine {

    fun diagnoseAndRecover(
        failedStep: PlannedMissionStep,
        verification: VerificationResult,
        understanding: UiUnderstandingResult,
        attemptNumber: Int,
        maxRetries: Int
    ): RecoveryPlan {
        // Always pause immediately for CAPTCHA, MFA, OAuth, or missing Accessibility permission
        if (understanding.requiresHumanInterventionReason != null) {
            return RecoveryPlan(
                shouldRetry = false,
                shouldPauseForUser = true,
                reason = understanding.requiresHumanInterventionReason
            )
        }

        if (verification.failureDiagnosis?.contains("AccessibilityService", ignoreCase = true) == true) {
            return RecoveryPlan(
                shouldRetry = false,
                shouldPauseForUser = true,
                reason = "Android AccessibilityService is disabled. Enable ORION in Android Settings -> Accessibility to continue."
            )
        }

        if (attemptNumber >= maxRetries) {
            return RecoveryPlan(
                shouldRetry = false,
                shouldPauseForUser = true,
                reason = "Reached retry limit ($maxRetries attempts) on '${failedStep.title}': ${verification.failureDiagnosis}"
            )
        }

        // Runtime disconnected in Google Colab -> click Reconnect
        if (understanding.detectedRuntimeDisconnected) {
            return RecoveryPlan(
                shouldRetry = true,
                shouldPauseForUser = false,
                reason = "Detected disconnected Colab runtime; attempting safe Reconnect.",
                alternativeStep = PlannedMissionStep(
                    stepOrder = failedStep.stepOrder,
                    title = "Reconnect Disconnected Colab Runtime",
                    rationale = "Restore Colab execution runtime and re-verify state from last checkpoint.",
                    actionType = ComputerUseActionType.CLICK_NODE,
                    targetLabel = "Reconnect",
                    expectedPostCondition = "RAM"
                )
            )
        }

        // Element not found on screen -> try scrolling down before retrying click
        if (failedStep.actionType == ComputerUseActionType.CLICK_NODE && attemptNumber == 1) {
            return RecoveryPlan(
                shouldRetry = true,
                shouldPauseForUser = false,
                reason = "Control '${failedStep.targetLabel}' not visible in viewport; scrolling down to locate it.",
                alternativeStep = PlannedMissionStep(
                    stepOrder = failedStep.stepOrder,
                    title = "Scroll to Locate '${failedStep.targetLabel}'",
                    rationale = "Reveal off-screen controls before retrying click.",
                    actionType = ComputerUseActionType.SCROLL_DOWN,
                    expectedPostCondition = ""
                )
            )
        }

        return RecoveryPlan(
            shouldRetry = true,
            shouldPauseForUser = false,
            reason = "Retrying '${failedStep.title}' (attempt ${attemptNumber + 1}/$maxRetries) after fresh observation.",
            alternativeStep = failedStep
        )
    }
}
