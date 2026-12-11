# ORION — Autonomous Android AI Agent

**ORION** (`com.nirexion.orion`) is a native Android computer-use AI agent built with **Kotlin**, **Jetpack Compose**, **Android AccessibilityService**, **MediaProjection**, **ML Kit OCR**, **Room**, **DataStore**, and **AndroidKeyStore AES-256-GCM** encrypted credential storage.

Core execution loop:
**`OBSERVE → UNDERSTAND → PLAN → ACT → VERIFY → RECOVER → CONTINUE`**

---

## Architecture Modules

| Package | Responsibility |
| --- | --- |
| `com.example.orion.accessibility` | Genuine Android `AccessibilityService` (`OrionAccessibilityService`), memory-capped UI hierarchy traversal, password field redaction, CAPTCHA/MFA/OAuth detection, verified node clicks, text input, scrolling, and `GestureDescription` coordinate fallbacks. |
| `com.example.orion.core` | Core execution loop contracts (`AgentLoopPhase`, `PlannedMissionStep`, `VerificationResult`, `PendingApprovalRequest`) and `OrionSecureCredentialVault` (`AndroidKeyStore` AES-256-GCM). |
| `com.example.orion.reasoning` | Modular `AiReasoningProvider` supporting configurable remote & local models (Google Gemini REST, OpenAI, Anthropic Claude, Local Ollama/vLLM, Custom OpenAI-compatible gateways) with deterministic on-device fallback when no key is configured. |
| `com.example.orion.engines` | `OrionObservationEngine` (Accessibility + MediaProjection OCR fusion), `OrionUiUnderstandingEngine` (Colab/Drive/traceback/CUDA/vocab analysis), `OrionActionEngine`, `OrionVerificationEngine` (post-action screen diff verification), and `OrionRecoveryEngine` (bounded retries & human intervention). |
| `com.example.orion.spike` | Dedicated **SPIKE LLM Development and Training** mission engine for Google Colab + Drive (`SPIKE/teacher_student_v2/...`), GPU inspection, safe directory creation, Qwen teacher / SPIKE student / tokenizer validation, and strict original-weights protection. |
| `com.example.orion.orchestrator` | Persistent Room-backed `OrionTaskOrchestrator` with checkpoint resume, approval gates, Pause/Resume, Emergency Stop (including notification action), retry limits, and step timeouts. |
| `com.example.orion.ui` | 5-tab futuristic **ORION Command Center** (`Home`, `Missions`, `Vision`, `Activity`, `Settings`). |

---

## First-Time Android Setup

1. Install the APK (`app-debug.apk` or `app-release.apk`).
2. Open **Settings → Android Permission Manager**:
   - Tap **Enable** on **Accessibility Automation Service** (opens official Android Accessibility Settings → enable **Orion**).
   - Optionally grant **Floating Overlay** for Pause / Emergency Stop controls over other apps, and **Notifications** for live foreground progress.
3. Under **AI Provider & Keystore Vault**, choose your provider (Gemini REST, OpenAI, Anthropic Claude, Local Ollama/vLLM, or Custom), enter your Model ID, Endpoint URL, and API Key (encrypted locally via AndroidKeyStore AES-256-GCM).
4. Under **SPIKE Mission & Safety Config**, enter your Google Colab Notebook URL and verify `/content/drive/MyDrive/SPIKE/teacher_student_v2`.
5. Go to **Missions**, tap **Plan SPIKE Autonomous Mission** (or enter any natural-language objective), review the planned actions, and tap **Authorize & Begin Autonomous Execution**.

> **Security & Transparency**: ORION never bypasses Android security, never reads or injects text into password fields, never overwrites original weights or existing checkpoints, and always pauses for explicit user approval on Google Drive mounts, OAuth/CAPTCHA/MFA challenges, file modifications, and runtime resets.

---

## Reproducible APK Builds (Local & GitHub Actions)

### GitHub Actions CI/CD (`.github/workflows/android-build.yml`)
- Runs automatically on `push`, `pull_request`, and manual `workflow_dispatch`.
- Uses Node 24-native actions (`actions/checkout@v5`, `actions/setup-java@v5` with JDK 21, `gradle/actions/setup-gradle@v5`, `actions/upload-artifact@v7` with `archive: false`) and modern `sdkmanager` (API 36 & 36.1).
- Outputs direct, unzipped **`Orion-debug.apk`** and **`Orion-release.apk`** files (no `.zip` wrapper) in both the **Actions Artifacts** list and the repository **Releases (`latest`)** page.

### Local Gradle Build
```bash
# Requires JDK 21 and Android SDK (platforms;android-36 / android-36.1)
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
```
