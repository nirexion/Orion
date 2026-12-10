# PROJECT ORION — Native Android Multi-Model AI Agent

**Package Name:** `com.nirexion.orion`  
**Minimum SDK:** Android 8.0 (API 26) | **Target SDK:** API 36  
**Architecture:** Kotlin • Jetpack Compose • Material 3 • MVVM • Clean Architecture • Coroutines & Flow • Room • DataStore • WorkManager • WindowManager Overlay • MediaProjection & Google ML Kit OCR

ORION is a native Android AI agent and multi-model operating workspace inspired by the architectural principles of Google's official [ARTEMIS](https://github.com/google/artemis) framework. It strictly separates AI reasoning from deterministic Android action execution while giving users manual control over frontier cloud models and local self-hosted LLM endpoints.

---

## 1. System Architecture & 12-Component Artemis Runtime

Orion implements 12 modular runtime components under `com.example.agent`:

1. **Intent Understanding (`IntentUnderstandingEngine`)**: Classifies natural-language goals into deterministic execution domains (`WEB_NAVIGATION`, `EXTERNAL_SHARE`, `TIMER_AUTOMATION`, `SYSTEM_SETTINGS`, `SCREEN_PERCEPTION`, `APP_LAUNCH`, `RESEARCH_AND_SEARCH`).
2. **Task Planner (`TaskAndExecutionPlanner`)**: Decomposes goals according to the user's locked execution profile (**FLASH** single-pass vs **PRO** multi-step verified decomposition).
3. **Execution Planner**: Assigns per-step timeouts (`6s` Flash / `12s` Pro), bounded retry budgets, and checkpoint barriers.
4. **Structured Tool Registry (`StructuredToolRegistry`)**: Enforces a strict action schema (`INSPECT_DEVICE_CONTEXT`, `OBSERVE_SCREEN_OCR`, `CLIPBOARD_COPY`, `WEB_SEARCH`, `OPEN_URL`, `OPEN_SUPPORTED_APP`, `SHARE_CONTENT`, `SET_TIMER_ALARM`, `OPEN_SYSTEM_SETTINGS`, `VERIFY_CHECKPOINT`). Never executes arbitrary AI-generated code.
5. **Permission Evaluator (`PermissionEvaluatorEngine`)**: Enforces Android permissions and pauses execution at inline confirmation gates for sensitive actions.
6. **Action Executor (`AndroidActionExecutor`)**: Executes verified Android Intents, Clipboard, AlarmClock, and PackageManager operations and collects supporting evidence.
7. **Screen Observation (`OrionVisionService` & `OrionVisionStateHolder`)**: Captures live screen frames via explicit user-approved Android `MediaProjection` (`foregroundServiceType="mediaProjection"`) or imported screenshots.
8. **UI Element Identification (`UiElementIdentifierEngine`)**: Runs on-device **Google ML Kit Text Recognition** and classifies semantic UI nodes (`ACTION_BUTTON`, `INPUT_FIELD`, `URL_LINK`, `HEADER_BADGE`, `TEXT_BLOCK`).
9. **Verification Engine (`VerificationAndRecoveryEngine`)**: Confirms non-empty supporting evidence and computes screen-state signature hashes (`0x...`) across steps.
10. **Failure Recovery & Loop Detector**: Tracks action-target-payload signatures and aborts repeating loops automatically.
11. **Task State Manager (`ArtemisTaskOrchestrator`, `OrionTaskForegroundService`, `OrionCheckpointWorker`)**: Coordinates Pause, Resume, Cancel, foreground task notifications, and deferrable `WorkManager` checkpoint persistence.
12. **Audit History (`AuditHistoryLogger`)**: Persists immutable component-level execution traces in Room SQLite (`orion_agent_runtime.db`).

---

## 2. Multi-Model AI Gateway

Located in `com.example.model.MultiModelGateway`, Orion supports manual model locking across 11 provider categories:
- **Google Gemini** (`gemini-4-hydrogen`, `gemini-3.5-flash-lite`)
- **OpenAI GPT** (`gpt-4o`)
- **Anthropic Claude** (`claude-3-5-sonnet-latest`)
- **DeepSeek** (`deepseek-r1`)
- **Alibaba Qwen** (`qwen-2.5-72b-instruct`)
- **Meta Llama** (`llama-3.3-70b-instruct`)
- **Mistral AI** (`mistral-large-latest`)
- **Hugging Face Inference** (`hf-meta-llama-3.1-8b-tgi`)
- **Ollama Local / LAN** (`ollama-llama3.2-vision` at `http://127.0.0.1:11434/v1/chat/completions`)
- **vLLM Serving Engine** (`vllm-qwen2.5-coder-32b` at `http://127.0.0.1:8000/v1/chat/completions`)
- **User Custom Trained LLM** (`orion-custom-trained-llm`)

> **Zero Embedded API Keys Policy:** Private cloud API keys are never embedded in the APK. Built-in Gemini cloud inference connects via Firebase AI Logic when enabled, or routes through your configured secure backend proxy / local Ollama & vLLM endpoints. When offline or unprovisioned, Orion provides clearly labeled local diagnostic responses.

---

## 3. Debug APK Build Workflow

To compile a debug APK and run the unit & Robolectric test suites locally:

```bash
# 1. Build the Debug APK
./gradlew :app:assembleDebug

# 2. Run Unit & Robolectric Tests
./gradlew :app:testDebugUnitTest
```

The generated debug APK will be located at:
`app/build/outputs/apk/debug/app-debug.apk`

---

## 4. Release APK Signing Instructions

1. **Generate an Upload Keystore** (keep outside version control):
   ```bash
   keytool -genkey -v -keystore my-upload-key.jks \
     -keyalg RSA -keysize 2048 -validity 10000 \
     -alias upload
   ```
2. **Export Signing Environment Variables**:
   ```bash
   export KEYSTORE_PATH="/absolute/path/to/my-upload-key.jks"
   export STORE_PASSWORD="your_keystore_password"
   export KEY_PASSWORD="your_key_password"
   ```
3. **Assemble the Signed Release APK or Play Store AAB**:
   ```bash
   ./gradlew :app:assembleRelease
   ./gradlew :app:bundleRelease
   ```
   Output artifacts:
   - Signed Release APK: `app/build/outputs/apk/release/app-release.apk`
   - Google Play App Bundle: `app/build/outputs/bundle/release/app-release.aab`

---

## 5. Google Play Policy & Privacy Compliance

- **No Unrestricted AccessibilityService**: Orion does not use `AccessibilityService` to covertly observe or control third-party applications.
- **Explicit MediaProjection Consent**: Screen capture starts only after the user approves the system `MediaProjectionManager` prompt, runs with a visible foreground notification, and stops immediately on user command.
- **Explicit Overlay Consent**: The movable Floating Orion Assistant uses `TYPE_APPLICATION_OVERLAY` only after the user grants `SYSTEM_ALERT_WINDOW` permission.
