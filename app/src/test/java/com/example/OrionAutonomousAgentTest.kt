package com.example

import com.example.orion.core.ActionExecutionResult
import com.example.orion.core.ActionRiskLevel
import com.example.orion.core.ComputerUseActionType
import com.example.orion.core.ObservedScreenState
import com.example.orion.core.PlannedMissionStep
import com.example.orion.engines.OrionRecoveryEngine
import com.example.orion.engines.OrionUiUnderstandingEngine
import com.example.orion.engines.OrionVerificationEngine
import com.example.orion.spike.SpikeAutonomousWorkflow
import com.example.orion.spike.WorkspaceNodeStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionAutonomousAgentTest {

    @Test
    fun spikeWorkflow_definesCanonicalDirectoriesAndProtectsWeights() {
        val dirs = SpikeAutonomousWorkflow.canonicalDirectories()
        val paths = dirs.map { it.relativePath }
        assertTrue(paths.contains("SPIKE/teacher_student_v2/teacher/"))
        assertTrue(paths.contains("SPIKE/teacher_student_v2/dataset/raw/"))
        assertTrue(paths.contains("SPIKE/teacher_student_v2/dataset/processed/"))
        assertTrue(paths.contains("SPIKE/teacher_student_v2/tokenizer/"))
        assertTrue(paths.contains("SPIKE/teacher_student_v2/student/"))
        assertTrue(paths.contains("SPIKE/teacher_student_v2/checkpoints/"))
        assertTrue(paths.contains("SPIKE/teacher_student_v2/reports/"))
        assertTrue(paths.contains("SPIKE/teacher_student_v2/config/"))

        assertTrue(dirs.first { it.relativePath.endsWith("teacher/") }.protectFromOverwrite)
        assertTrue(dirs.first { it.relativePath.endsWith("checkpoints/") }.protectFromOverwrite)
    }

    @Test
    fun spikeMissionPlan_requiresUserApprovalForDriveMountAndTraining() {
        val plan = SpikeAutonomousWorkflow.buildSpikeMissionPlan(
            colabNotebookUrl = "https://colab.research.google.com/drive/sample",
            driveRootPath = "/content/drive/MyDrive/SPIKE/teacher_student_v2"
        )
        assertEquals(8, plan.size)
        val driveStep = plan.first { it.title.contains("Drive", ignoreCase = true) }
        assertEquals(ActionRiskLevel.APPROVAL_REQUIRED, driveStep.riskLevel)

        val trainingStep = plan.last()
        assertEquals(ActionRiskLevel.APPROVAL_REQUIRED, trainingStep.riskLevel)
    }

    @Test
    fun uiUnderstandingAndSpikeDiagnosis_detectsCudaAndVocabErrors() {
        val understandingEngine = OrionUiUnderstandingEngine()
        val cudaScreen = ObservedScreenState(
            activePackage = "com.android.chrome",
            activeAppName = "Chrome",
            hierarchyHash = "0x1111",
            ocrHash = "0x2222",
            nodes = emptyList(),
            ocrText = "Google Colab\nTesla T4\nRuntimeError: CUDA out of memory. Tried to allocate 2.00 GiB",
            combinedVisibleText = "Google Colab\nTesla T4\nRuntimeError: CUDA out of memory. Tried to allocate 2.00 GiB",
            isAccessibilityConnected = true,
            isMediaProjectionActive = true,
            sensitiveAuthDetected = false,
            sensitiveAuthReason = null,
            capturedAtMs = 1000L
        )

        val understood = understandingEngine.understand(cudaScreen)
        assertEquals("Google Colab Workspace", understood.detectedEnvironment)
        assertEquals("Tesla T4", understood.detectedGpuInfo)
        assertNotNull(understood.detectedCudaError)

        val diagnosis = SpikeAutonomousWorkflow.diagnoseObservedErrors(
            understood,
            "/content/drive/MyDrive/SPIKE/teacher_student_v2"
        )
        assertNotNull(diagnosis)
        assertTrue(diagnosis!!.category.contains("CUDA"))
        assertTrue(diagnosis.validatedFixCode.contains("torch.cuda.empty_cache"))
    }

    @Test
    fun verificationAndRecovery_neverAssumesSuccessAndPausesOnCaptcha() {
        val verifier = OrionVerificationEngine()
        val recovery = OrionRecoveryEngine()
        val understandingEngine = OrionUiUnderstandingEngine()

        val before = ObservedScreenState(
            activePackage = "com.android.chrome",
            activeAppName = "Chrome",
            hierarchyHash = "0xAAAA",
            ocrHash = "0xBBBB",
            nodes = emptyList(),
            ocrText = "Google Colab",
            combinedVisibleText = "Google Colab",
            isAccessibilityConnected = true,
            isMediaProjectionActive = false,
            sensitiveAuthDetected = false,
            sensitiveAuthReason = null,
            capturedAtMs = 1000L
        )
        val afterCaptcha = before.copy(
            hierarchyHash = "0xCCCC",
            combinedVisibleText = "Verify you are human - reCAPTCHA",
            sensitiveAuthDetected = true,
            sensitiveAuthReason = "CAPTCHA challenge detected on screen — manual human verification required."
        )

        val step = PlannedMissionStep(
            stepOrder = 2,
            title = "Connect Runtime",
            rationale = "Tap Connect",
            actionType = ComputerUseActionType.CLICK_NODE,
            targetLabel = "Connect",
            expectedPostCondition = "RAM"
        )
        val actionOutcome = ActionExecutionResult(
            executed = true,
            methodUsed = "ACCESSIBILITY_NODE_CLICK",
            outcomeSummary = "Clicked Connect"
        )

        val afterUnderstanding = understandingEngine.understand(afterCaptcha)
        val verification = verifier.verify(step, actionOutcome, before, afterCaptcha, afterUnderstanding)
        assertFalse(verification.verified)

        val recoveryPlan = recovery.diagnoseAndRecover(step, verification, afterUnderstanding, attemptNumber = 1, maxRetries = 3)
        assertTrue(recoveryPlan.shouldPauseForUser)
        assertFalse(recoveryPlan.shouldRetry)
    }

    @Test
    fun spikeWorkspaceUpdater_tracksVerifiedAndMissingFolders() {
        val initial = com.example.orion.spike.SpikeWorkspaceSnapshot()
        val understood = OrionUiUnderstandingEngine().understand(
            ObservedScreenState(
                activePackage = "com.android.chrome",
                activeAppName = "Chrome",
                hierarchyHash = "0x1",
                ocrHash = "0x2",
                nodes = emptyList(),
                ocrText = "VERIFIED: teacher\nMISSING: checkpoints\nSPIKE_AUDIT_COMPLETE",
                combinedVisibleText = "VERIFIED: teacher\nMISSING: checkpoints\nSPIKE_AUDIT_COMPLETE",
                isAccessibilityConnected = true,
                isMediaProjectionActive = false,
                sensitiveAuthDetected = false,
                sensitiveAuthReason = null,
                capturedAtMs = 1000L
            )
        )
        val updated = SpikeAutonomousWorkflow.updateWorkspaceStatusFromObservation(
            initial,
            "VERIFIED: teacher\nMISSING: checkpoints\nSPIKE_AUDIT_COMPLETE",
            understood
        )
        assertEquals(
            WorkspaceNodeStatus.MISSING,
            updated.directories.first { it.relativePath.endsWith("checkpoints/") }.status
        )
    }
}
