# PROJECT ORION — The AI-to-Android-to-Google-Colab Bridge

**ORION** (`com.nirexion.orion`) is a native Android computer-use bridge built with **Kotlin**, **Jetpack Compose**, **Android AccessibilityService**, **MediaProjection**, **ML Kit OCR**, **Room (operational state only)**, **DataStore**, and **AndroidKeyStore AES-256-GCM**.

ORION is the eyes, hands, and communication bridge — your selected AI provider (with **ChatGPT / OpenAI API** as primary) remains the brain and source of conversation history.

Core bridge loop:
**`OBSERVE → SEND OBSERVATION TO SELECTED AI → REASON → RECEIVE STRUCTURED ACTION → VALIDATE → EXECUTE → VERIFY → SEND RESULT TO SAME AI → CONTINUE`**

---

## Modular Architecture

| Logical Module | Package / Implementation | Responsibility |
| --- | --- | --- |
| `provider-core` | `com.example.orion.bridge.ProviderCoreContracts` | Replaceable `AiProviderAdapter` interface, structured JSON action schema, observation modes, retention policies, and 3-state conversation ownership model. |
| `openai-adapter` | `com.example.orion.bridge.OpenAiResponsesAdapter` | Primary ChatGPT / OpenAI adapter using the official **Responses API** (`/v1/responses`) with `previous_response_id` server-side continuity, multimodal `input_image`, `execute_android_action` tool calling, SSE streaming, and 401/429 handling. |
| `gemini-adapter` | `com.example.orion.bridge.GeminiMultimodalAdapter` | Google Gemini multimodal REST adapter (`inline_data` JPEG + structured JSON) plus Anthropic Claude and Local Ollama/vLLM adapters. |
| `conversation-bridge` & `session-manager` | `com.example.orion.bridge.ConversationBridgeManager` | Preserves opaque `providerConversationId` / `lastProviderResponseId` across turns & app restarts (zero local chat transcripts), never silently switches providers, and supports explicit **ChatGPT Android App Handoff**. |
| `screen-observer` | `com.example.vision.OrionVisionService` & `OrionVisionSubsystem` | Explicit user-authorized `MediaProjection` + live JPEG preview + ML Kit OCR + 4 observation modes + temporary retention auto-purge + automatic auth-screen suppression. |
| `accessibility-engine` | `com.example.orion.accessibility.OrionAccessibilityService` | Verified node tap, long-press, swipe, scroll, text input, select text, copy/paste, global navigation, password redaction, and CAPTCHA/MFA detection. |
| `action-validator` & `action-executor` | `com.example.orion.engines.OrionActionValidator` & `OrionObservationAndExecutionEngines` | Blocks blind random taps and destructive weight overwrites, enforces confirmation gates, executes official Android intents/accessibility actions, verifies screen diffs, and transparently marks `UNSUPPORTED` operations. |
| `task-orchestrator` & `recovery-engine` | `com.example.orion.orchestrator.OrionTaskOrchestrator` | Bidirectional AI-controlled bridge loop, Room operational checkpoints, Pause/Resume, bounded retries, timeouts, and Emergency Stop. |
| `spike-workflow` | `com.example.orion.spike.SpikeAutonomousWorkflow` | Ready-to-use **SPIKE LLM Development** mission (`SPIKE/teacher_student_v2/...`) and **Google Colab Verification Cell** mission via visible Colab UI automation. |
| `orion-app` | `com.example.orion.ui.*` | 5-tab futuristic **ORION Bridge** UI: **Bridge**, **Vision**, **Automation**, **Activity**, **Settings**. |

---

## Installation & First-Time Android Setup

1. Download the raw, directly installable APK (**`Orion-release.apk`** or **`Orion-debug.apk`**, no `.zip` extraction required) from GitHub **Releases (`latest`)** or the GitHub Actions **Artifacts** panel, and install it on your Android device (Android 8.0+ / API 26+).
2. Open **Settings → AI Provider & Keystore Vault**:
   - Select **ChatGPT / OpenAI API** (primary default) or **Google Gemini / Claude / Local Ollama**.
   - Choose **Provider API Conversation** (uses official OpenAI Responses `previous_response_id` server-side state) or **ChatGPT App Handoff** (explicit handoff into your installed ChatGPT Android app).
   - Enter your API key (encrypted via AndroidKeyStore AES-256-GCM) and tap **Save Provider**.
3. Under **Permissions & Session Controls**:
   - Enable **Accessibility Automation Service** (opens official Android Accessibility Settings → enable **Orion**).
   - Optionally grant **Floating Overlay** for instant Emergency Stop over Google Colab, and **Notifications**.
4. Open **Vision** and tap **Authorize Capture** to grant explicit `MediaProjection` screen capture, select your preferred **Observation Mode** (default: `After Action`) and **Retention Policy** (default: `Delete Immediately After Send`).
5. On **Bridge**, tap **Send Screen to AI** to verify live multimodal observation, or open **Automation** to run the live AI-controlled loop, **SPIKE**, or **Colab Test Cell**.

See [SECURITY.md](SECURITY.md) for the complete security, privacy, and approval model.

---

## Reproducible APK Builds & Automated Tests

### GitHub Actions CI/CD (`.github/workflows/android-build.yml`)
- Runs automatically on `push`, `pull_request`, and manual `workflow_dispatch`.
- Uses Node 24-native actions (`actions/checkout@v5`, `actions/setup-java@v5` with JDK 21, `gradle/actions/setup-gradle@v5`, `actions/upload-artifact@v7` with `archive: false`) and modern `sdkmanager` (API 36 & 36.1).
- Outputs direct, unzipped **`Orion-debug.apk`** and **`Orion-release.apk`** files (no `.zip` wrapper) in both the **Actions Artifacts** list and the repository **Releases (`latest`)** page.

### Local Gradle Build & Acceptance Tests
```bash
# Requires JDK 21 and Android SDK (platforms;android-36 / android-36.1)
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
```
