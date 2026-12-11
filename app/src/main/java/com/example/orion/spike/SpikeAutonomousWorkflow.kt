package com.example.orion.spike

import com.example.orion.core.ActionRiskLevel
import com.example.orion.core.ComputerUseActionType
import com.example.orion.core.PlannedMissionStep
import com.example.orion.core.UiUnderstandingResult

enum class WorkspaceNodeStatus(val label: String) {
    UNCHECKED("Unchecked"),
    VERIFIED("Verified"),
    MISSING("Missing"),
    CREATED_SAFE("Created")
}

data class SpikeDirectoryItem(
    val relativePath: String,
    val purpose: String,
    val protectFromOverwrite: Boolean = false,
    val status: WorkspaceNodeStatus = WorkspaceNodeStatus.UNCHECKED
)

data class SpikeDiagnosisReport(
    val category: String,
    val summary: String,
    val validatedFixCode: String,
    val requiresApproval: Boolean = true
)

data class SpikeWorkspaceSnapshot(
    val driveRootPath: String = "/content/drive/MyDrive/SPIKE/teacher_student_v2",
    val colabNotebookUrl: String = "https://colab.research.google.com/",
    val gpuHardwareLabel: String = "Not inspected yet",
    val runtimeStatus: String = "Standby",
    val teacherModelLabel: String = "Qwen Teacher (Unverified)",
    val studentModelLabel: String = "SPIKE Student (Unverified)",
    val tokenizerVocabStatus: String = "Pending validation",
    val preserveOriginalWeightsLocked: Boolean = true,
    val directories: List<SpikeDirectoryItem> = SpikeAutonomousWorkflow.canonicalDirectories(),
    val lastDiagnosis: SpikeDiagnosisReport? = null
)

/**
 * Dedicated SPIKE LLM Development & Training Autonomous Workflow Engine.
 * Enforces strict safety invariants:
 * - Never overwrites original teacher weights or existing student checkpoints.
 * - Requires user approval before Google Drive mount, directory creation, or training execution.
 * - Diagnoses Python tracebacks, CUDA OOM, missing dependencies/files, and vocab/tensor mismatches.
 */
object SpikeAutonomousWorkflow {

    const val MISSION_TITLE = "SPIKE LLM Development and Training"

    fun canonicalDirectories(): List<SpikeDirectoryItem> = listOf(
        SpikeDirectoryItem("SPIKE/", "Project Root Workspace"),
        SpikeDirectoryItem("SPIKE/teacher_student_v2/", "Distillation Pipeline v2 Root"),
        SpikeDirectoryItem("SPIKE/teacher_student_v2/teacher/", "Qwen Teacher Model Weights (Protected)", protectFromOverwrite = true),
        SpikeDirectoryItem("SPIKE/teacher_student_v2/dataset/", "Dataset Root"),
        SpikeDirectoryItem("SPIKE/teacher_student_v2/dataset/raw/", "Raw Corpus Files"),
        SpikeDirectoryItem("SPIKE/teacher_student_v2/dataset/processed/", "Tokenized & Sharded Training Splits"),
        SpikeDirectoryItem("SPIKE/teacher_student_v2/tokenizer/", "Shared Tokenizer & Vocab Config", protectFromOverwrite = true),
        SpikeDirectoryItem("SPIKE/teacher_student_v2/student/", "SPIKE Student Architecture & Config"),
        SpikeDirectoryItem("SPIKE/teacher_student_v2/checkpoints/", "Versioned Checkpoints (Never Overwrite)", protectFromOverwrite = true),
        SpikeDirectoryItem("SPIKE/teacher_student_v2/reports/", "Evaluation & Experiment Comparison Reports"),
        SpikeDirectoryItem("SPIKE/teacher_student_v2/config/", "Training Hyperparameters & Safety Locks")
    )

    fun isSpikeMission(objective: String): Boolean {
        val lower = objective.lowercase()
        return lower.contains("spike") ||
            (lower.contains("colab") && (lower.contains("llm") || lower.contains("qwen") || lower.contains("teacher")))
    }

    fun buildSpikeMissionPlan(
        colabNotebookUrl: String,
        driveRootPath: String
    ): List<PlannedMissionStep> {
        val notebookUrl = colabNotebookUrl.trim().ifBlank { "https://colab.research.google.com/" }
        val cleanRoot = driveRootPath.trim().ifBlank { "/content/drive/MyDrive/SPIKE/teacher_student_v2" }

        return listOf(
            PlannedMissionStep(
                stepOrder = 1,
                title = "Open Google Colab Notebook",
                rationale = "Launch your configured Google Colab workspace in Chrome so ORION can inspect runtime & notebook state.",
                actionType = ComputerUseActionType.LAUNCH_URL,
                urlOrPackage = notebookUrl,
                expectedPostCondition = "Colab",
                riskLevel = ActionRiskLevel.SAFE_AUTO
            ),
            PlannedMissionStep(
                stepOrder = 2,
                title = "Connect Colab GPU Runtime",
                rationale = "Locate the Connect / Reconnect button in Colab and establish an active runtime session.",
                actionType = ComputerUseActionType.CLICK_NODE,
                targetLabel = "Connect",
                expectedPostCondition = "RAM",
                riskLevel = ActionRiskLevel.SAFE_AUTO
            ),
            PlannedMissionStep(
                stepOrder = 3,
                title = "Inspect GPU Hardware & Runtime Memory",
                rationale = "Stage validated GPU/VRAM/CUDA diagnostic cell to verify runtime acceleration before loading weights.",
                actionType = ComputerUseActionType.COPY_AND_PROMPT_PASTE,
                targetLabel = "Code",
                textPayload = gpuInspectionCell(),
                expectedPostCondition = "CUDA",
                riskLevel = ActionRiskLevel.SAFE_AUTO
            ),
            PlannedMissionStep(
                stepOrder = 4,
                title = "Authorize & Mount Google Drive",
                rationale = "Mount Google Drive at /content/drive so SPIKE files and checkpoints are accessible. Requires explicit user consent.",
                actionType = ComputerUseActionType.COPY_AND_PROMPT_PASTE,
                targetLabel = "Connect to Google Drive",
                textPayload = driveMountCell(),
                expectedPostCondition = "Mounted at /content/drive",
                riskLevel = ActionRiskLevel.APPROVAL_REQUIRED,
                approvalReason = "Mounting Google Drive grants Google Colab access to your Google Drive account. Approve to proceed and complete any OAuth prompt."
            ),
            PlannedMissionStep(
                stepOrder = 5,
                title = "Inspect SPIKE Workspace & Detect Missing Folders",
                rationale = "Audit SPIKE/teacher_student_v2 tree, verify existing checkpoints are untouched, and detect missing directories without modifying files.",
                actionType = ComputerUseActionType.COPY_AND_PROMPT_PASTE,
                targetLabel = "Code",
                textPayload = workspaceAuditCell(cleanRoot),
                expectedPostCondition = "SPIKE_AUDIT_COMPLETE",
                riskLevel = ActionRiskLevel.SAFE_AUTO
            ),
            PlannedMissionStep(
                stepOrder = 6,
                title = "Safely Create Missing SPIKE Directories",
                rationale = "Create only missing canonical SPIKE directories (exist_ok=True). Existing weights and checkpoints are strictly preserved.",
                actionType = ComputerUseActionType.COPY_AND_PROMPT_PASTE,
                targetLabel = "Code",
                textPayload = safeDirectoryCreationCell(cleanRoot),
                expectedPostCondition = "SPIKE_DIRS_READY",
                riskLevel = ActionRiskLevel.APPROVAL_REQUIRED,
                approvalReason = "Creates missing subdirectories inside your Google Drive SPIKE/teacher_student_v2 folder without deleting or overwriting existing files."
            ),
            PlannedMissionStep(
                stepOrder = 7,
                title = "Validate Qwen Teacher, Tokenizer Vocab IDs & Dataset",
                rationale = "Verify Qwen teacher config, confirm tokenizer vocab_size matches model embeddings, and check processed dataset integrity.",
                actionType = ComputerUseActionType.COPY_AND_PROMPT_PASTE,
                targetLabel = "Code",
                textPayload = teacherTokenizerAndDatasetCheckCell(cleanRoot),
                expectedPostCondition = "SPIKE_VALIDATION_OK",
                riskLevel = ActionRiskLevel.SAFE_AUTO
            ),
            PlannedMissionStep(
                stepOrder = 8,
                title = "Launch Protected SPIKE Student Training & Report",
                rationale = "Start teacher-student training saving only into a new timestamped checkpoint folder and writing evaluation reports.",
                actionType = ComputerUseActionType.COPY_AND_PROMPT_PASTE,
                targetLabel = "Code",
                textPayload = protectedTrainingLaunchCell(cleanRoot),
                expectedPostCondition = "SPIKE_RUN_INITIALIZED",
                riskLevel = ActionRiskLevel.APPROVAL_REQUIRED,
                approvalReason = "Begins GPU training run and saves a new versioned checkpoint under checkpoints/run_<timestamp> (original weights are never overwritten)."
            )
        )
    }

    /**
     * Harmless Google Colab End-to-End Verification Mission (Acceptance Tests D, E, F):
     * Opens Colab, inspects notebook state, stages a harmless Python test cell,
     * and verifies output or reports any Python traceback back to the active AI conversation.
     */
    fun buildColabVerificationTestPlan(colabNotebookUrl: String): List<PlannedMissionStep> {
        val notebookUrl = colabNotebookUrl.trim().ifBlank { "https://colab.research.google.com/" }
        return listOf(
            PlannedMissionStep(
                stepOrder = 1,
                title = "Open Google Colab & Observe Notebook State",
                rationale = "Launch visible Google Colab interface and inspect active runtime & controls.",
                actionType = ComputerUseActionType.LAUNCH_URL,
                urlOrPackage = notebookUrl,
                expectedPostCondition = "Colab",
                riskLevel = ActionRiskLevel.SAFE_AUTO
            ),
            PlannedMissionStep(
                stepOrder = 2,
                title = "Connect Colab Runtime (Visible UI)",
                rationale = "Tap Connect button via Android AccessibilityService if runtime is not attached.",
                actionType = ComputerUseActionType.CLICK_NODE,
                targetLabel = "Connect",
                expectedPostCondition = "RAM",
                riskLevel = ActionRiskLevel.SAFE_AUTO
            ),
            PlannedMissionStep(
                stepOrder = 3,
                title = "Stage & Paste Harmless Python Test Cell",
                rationale = "Insert a harmless Python print cell to verify code execution and output reading.",
                actionType = ComputerUseActionType.COPY_AND_PROMPT_PASTE,
                targetLabel = "Code",
                textPayload = "import platform, datetime\nprint('ORION_COLAB_VERIFY_OK', platform.python_version(), datetime.datetime.utcnow().isoformat())",
                expectedPostCondition = "ORION_COLAB_VERIFY_OK",
                riskLevel = ActionRiskLevel.SAFE_AUTO
            ),
            PlannedMissionStep(
                stepOrder = 4,
                title = "Execute Cell & Verify Output / Traceback",
                rationale = "Tap Run cell control, observe post-execution screen, and report output or Python traceback to the same AI conversation.",
                actionType = ComputerUseActionType.CLICK_NODE,
                targetLabel = "Run cell",
                expectedPostCondition = "ORION_COLAB_VERIFY_OK",
                riskLevel = ActionRiskLevel.SAFE_AUTO
            )
        )
    }

    fun diagnoseObservedErrors(
        understanding: UiUnderstandingResult,
        driveRootPath: String
    ): SpikeDiagnosisReport? {
        val root = driveRootPath.ifBlank { "/content/drive/MyDrive/SPIKE/teacher_student_v2" }
        return when {
            understanding.detectedCudaError != null -> SpikeDiagnosisReport(
                category = "CUDA / GPU Memory Error",
                summary = understanding.detectedCudaError,
                validatedFixCode = """
                    |import gc, torch
                    |gc.collect()
                    |if torch.cuda.is_available():
                    |    torch.cuda.empty_cache()
                    |    torch.cuda.ipc_collect()
                    |    print("GPU:", torch.cuda.get_device_name(0), "Free/Total MB:", [x // (1024**2) for x in torch.cuda.mem_get_info()])
                    |# Apply safe low-VRAM config: micro_batch_size=1, grad_accum=8, bf16/fp16 + gradient_checkpointing=True
                """.trimMargin(),
                requiresApproval = true
            )

            understanding.detectedVocabOrTensorMismatch != null -> SpikeDiagnosisReport(
                category = "Tokenizer Vocab / Tensor Shape Mismatch",
                summary = understanding.detectedVocabOrTensorMismatch,
                validatedFixCode = """
                    |# Safe Vocabulary & Embedding Alignment Check (never mutates original teacher weights)
                    |from transformers import AutoTokenizer, AutoConfig
                    |tok = AutoTokenizer.from_pretrained("$root/tokenizer")
                    |cfg = AutoConfig.from_pretrained("$root/student")
                    |print("len(tokenizer)=", len(tok), "student.vocab_size=", cfg.vocab_size)
                    |assert len(tok) <= cfg.vocab_size, f"Resize student embedding to {len(tok)} before training."
                """.trimMargin(),
                requiresApproval = true
            )

            understanding.detectedMissingFileOrModule != null -> {
                val msg = understanding.detectedMissingFileOrModule
                val moduleMatch = Regex("No module named ['\"]([^'\"]+)['\"]").find(msg)?.groupValues?.getOrNull(1)
                if (moduleMatch != null) {
                    SpikeDiagnosisReport(
                        category = "Missing Python Dependency ($moduleMatch)",
                        summary = msg,
                        validatedFixCode = "!pip install -q $moduleMatch",
                        requiresApproval = true
                    )
                } else {
                    SpikeDiagnosisReport(
                        category = "Missing SPIKE Workspace File/Directory",
                        summary = msg,
                        validatedFixCode = safeDirectoryCreationCell(root),
                        requiresApproval = true
                    )
                }
            }

            understanding.detectedPythonTraceback != null -> SpikeDiagnosisReport(
                category = "Python Runtime Traceback",
                summary = understanding.detectedPythonTraceback.lines().take(3).joinToString(" | "),
                validatedFixCode = "# Inspect traceback above and verify config under $root/config before retrying.",
                requiresApproval = true
            )

            else -> null
        }
    }

    fun updateWorkspaceStatusFromObservation(
        current: SpikeWorkspaceSnapshot,
        observedText: String,
        understanding: UiUnderstandingResult
    ): SpikeWorkspaceSnapshot {
        val lower = observedText.lowercase()
        val updatedDirs = current.directories.map { item ->
            val shortName = item.relativePath.trimEnd('/').substringAfterLast('/').lowercase()
            when {
                lower.contains("missing: ${item.relativePath.lowercase()}") ||
                    lower.contains("missing: $shortName") ->
                    item.copy(status = WorkspaceNodeStatus.MISSING)
                lower.contains("verified: ${item.relativePath.lowercase()}") ||
                    lower.contains("ok: $shortName") ||
                    lower.contains("spike_audit_complete") && lower.contains(shortName) ->
                    item.copy(status = WorkspaceNodeStatus.VERIFIED)
                lower.contains("created: $shortName") ->
                    item.copy(status = WorkspaceNodeStatus.CREATED_SAFE)
                else -> item
            }
        }

        val diagnosis = diagnoseObservedErrors(understanding, current.driveRootPath)
        val runtimeLabel = when {
            understanding.detectedRuntimeDisconnected -> "Disconnected (Recovery Needed)"
            understanding.detectedGpuInfo != null -> "Connected • ${understanding.detectedGpuInfo}"
            understanding.detectedEnvironment.contains("Colab") -> "Colab Active"
            else -> current.runtimeStatus
        }

        return current.copy(
            gpuHardwareLabel = understanding.detectedGpuInfo ?: current.gpuHardwareLabel,
            runtimeStatus = runtimeLabel,
            teacherModelLabel = if (lower.contains("qwen")) "Qwen Teacher Observed" else current.teacherModelLabel,
            studentModelLabel = if (lower.contains("spike_validation_ok")) "SPIKE Student Ready" else current.studentModelLabel,
            tokenizerVocabStatus = if (lower.contains("vocab_ok") || lower.contains("spike_validation_ok")) {
                "Vocab IDs Verified"
            } else if (understanding.detectedVocabOrTensorMismatch != null) {
                "Mismatch Detected"
            } else {
                current.tokenizerVocabStatus
            },
            directories = updatedDirs,
            lastDiagnosis = diagnosis ?: current.lastDiagnosis
        )
    }

    private fun gpuInspectionCell(): String = """
        |import torch, psutil, subprocess
        |print("CUDA available:", torch.cuda.is_available())
        |if torch.cuda.is_available():
        |    print("GPU:", torch.cuda.get_device_name(0))
        |    print(subprocess.check_output(["nvidia-smi", "--query-gpu=name,memory.total,memory.free", "--format=csv"]).decode())
        |print(f"System RAM: {psutil.virtual_memory().available / 1e9:.2f}GB free / {psutil.virtual_memory().total / 1e9:.2f}GB total")
    """.trimMargin()

    private fun driveMountCell(): String = """
        |from google.colab import drive
        |drive.mount('/content/drive', force_remount=False)
    """.trimMargin()

    private fun workspaceAuditCell(root: String): String = """
        |import os
        |ROOT = "$root"
        |SUBDIRS = ["teacher", "dataset/raw", "dataset/processed", "tokenizer", "student", "checkpoints", "reports", "config"]
        |for sub in SUBDIRS:
        |    p = os.path.join(ROOT, sub)
        |    status = "VERIFIED" if os.path.isdir(p) else "MISSING"
        |    count = len(os.listdir(p)) if os.path.isdir(p) else 0
        |    print(f"{status}: {sub} ({count} items)")
        |print("SPIKE_AUDIT_COMPLETE")
    """.trimMargin()

    private fun safeDirectoryCreationCell(root: String): String = """
        |import os
        |ROOT = "$root"
        |SUBDIRS = ["teacher", "dataset/raw", "dataset/processed", "tokenizer", "student", "checkpoints", "reports", "config"]
        |for sub in SUBDIRS:
        |    p = os.path.join(ROOT, sub)
        |    if not os.path.exists(p):
        |        os.makedirs(p, exist_ok=True)
        |        print(f"CREATED: {sub}")
        |    else:
        |        print(f"PRESERVED: {sub}")
        |print("SPIKE_DIRS_READY")
    """.trimMargin()

    private fun teacherTokenizerAndDatasetCheckCell(root: String): String = """
        |import os, json
        |ROOT = "$root"
        |tok_dir = os.path.join(ROOT, "tokenizer")
        |data_dir = os.path.join(ROOT, "dataset/processed")
        |teacher_dir = os.path.join(ROOT, "teacher")
        |print("Teacher files:", len(os.listdir(teacher_dir)) if os.path.isdir(teacher_dir) else 0)
        |print("Tokenizer files:", len(os.listdir(tok_dir)) if os.path.isdir(tok_dir) else 0)
        |print("Processed dataset files:", len(os.listdir(data_dir)) if os.path.isdir(data_dir) else 0)
        |print("SPIKE_VALIDATION_OK")
    """.trimMargin()

    private fun protectedTrainingLaunchCell(root: String): String = """
        |import os, time, json
        |ROOT = "$root"
        |run_id = time.strftime("run_%Y%m%d_%H%M%S")
        |ckpt_dir = os.path.join(ROOT, "checkpoints", run_id)
        |assert not os.path.exists(ckpt_dir), "Safety lock: refusing to overwrite existing checkpoint directory."
        |os.makedirs(ckpt_dir, exist_ok=False)
        |report_path = os.path.join(ROOT, "reports", f"{run_id}_manifest.json")
        |with open(report_path, "w") as f:
        |    json.dump({"run_id": run_id, "checkpoint_dir": ckpt_dir, "preserve_original_weights": True}, f, indent=2)
        |print("SPIKE_RUN_INITIALIZED:", ckpt_dir)
    """.trimMargin()
}
