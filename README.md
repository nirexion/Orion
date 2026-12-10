# PROJECT ORION — Native Android Multi-Model AI Mobile OS Operator

**Application Name:** `Orion`  
**Package Name:** `com.nirexion.orion`  
**Minimum SDK:** Android 8.0 (API 26) | **Target SDK:** API 36  
**Tech Stack:** Kotlin • Jetpack Compose • Material 3 • MVVM • Clean Architecture • Coroutines & Flow • Room • DataStore • WorkManager • WindowManager Floating Overlay (`TYPE_APPLICATION_OVERLAY`) • MediaProjection & Google ML Kit OCR

**Project ORION** is a native Android AI agent and mobile operating environment inspired by Google's official [ARTEMIS](https://github.com/google/artemis) architecture. It gives connected AI models—**Google Gemini**, **Anthropic Claude**, **OpenAI ChatGPT**, **DeepSeek**, and **Local Ollama / vLLM**—full mobile operating capabilities from both the main workspace and a **Floating Mobile OS Operator Overlay** while enforcing **AI-Provider-Only Chat History** (zero local database chat storage).

---

## 1. Key Capabilities

1. **AI-Provider-Only Chat History (Zero Local DB Chat Storage)**
   - Orion **never** stores your conversation history in its local SQLite database (`0 Local DB Chats`).
   - All conversation history lives strictly inside your connected AI model's native session or official mobile app (**Google Gemini**, **Anthropic Claude**, **OpenAI ChatGPT**).
   - Switching AI brains or tapping **New Session** immediately resets the ephemeral in-memory command stream.

2. **Floating Overlay Mobile OS Operator (`TYPE_APPLICATION_OVERLAY`)**
   - Floats on top of any app—including the official **Gemini**, **Claude**, and **ChatGPT** Android apps.
   - **Collapsed Mode:** Draggable 64dp glowing Orion orb with live task status.
   - **Expanded Mode (Full OS Operator Deck):**
     - **Instant AI Brain Switcher:** Switch between `Gemini 4`, `Claude 3.5`, and `ChatGPT-4o` directly inside the overlay.
     - **Official AI App Companion Launchers:** One-tap buttons (`Open Gemini App`, `Open Claude App`, `Open ChatGPT App`) that launch the official AI app where your chat history saves natively to your provider account while keeping Orion's floating OS Operator orb pinned on top.
     - **Clipboard AI Command Runner (`▶ Execute Copied AI Command`):** Copy any response or command from Gemini, Claude, or ChatGPT to your clipboard and tap once in the overlay to execute the mobile OS action.
     - **Direct Hardware & System Control Grid:**
       - `Torch ON` / `Torch OFF` (Physical camera flashlight via `CameraManager`)
       - `Volume +` / `Volume -` (System media audio streams via `AudioManager`)
       - `Wi-Fi Panel` / `Bluetooth` / `Battery & RAM Telemetry` / `Screen OCR`
       - `Dial Phone` / `Send SMS` / `7:30 Alarm` / `2m Timer` / `Maps Nav` / `Camera` / `YouTube` / `Calendar`

3. **20 Native Android OS Tools (`StructuredActionType`)**
   - `INSPECT_DEVICE_CONTEXT` — Reads live battery %, charging state, available RAM, and internal storage.
   - `TOGGLE_FLASHLIGHT_TORCH` — Controls physical rear camera LED torch.
   - `CONTROL_AUDIO_VOLUME` — Raises, lowers, or mutes device media/ring volume.
   - `OPEN_QUICK_PANEL` — Opens Android Wi-Fi, Bluetooth, Sound, Display, or Battery panels.
   - `OPEN_SUPPORTED_APP` — Discovers and launches any installed Android app by name or package.
   - `DIAL_PHONE_CALL` — Opens pre-filled phone dialer (`tel:`).
   - `SEND_SMS_MESSAGE` — Opens SMS composer (`smsto:`) with recipient and message body.
   - `SEND_EMAIL_MESSAGE` — Opens email client (`mailto:`) with recipient, subject, and body.
   - `CREATE_CALENDAR_EVENT` — Schedules calendar events via `CalendarContract`.
   - `SET_MORNING_ALARM` & `SET_TIMER_ALARM` — Configures system alarms and countdown timers via `AlarmClock`.
   - `NAVIGATE_MAPS_LOCATION` — Starts turn-by-turn navigation (`google.navigation:`) or map search (`geo:`).
   - `CAPTURE_CAMERA_MEDIA` — Launches hardware camera capture.
   - `OBSERVE_SCREEN_OCR` — Runs on-device Google ML Kit Text Recognition on live `MediaProjection` frames or screenshots.
   - `OPEN_URL`, `WEB_SEARCH`, `CLIPBOARD_COPY`, `SHARE_CONTENT`, `OPEN_SYSTEM_SETTINGS`, `VERIFY_CHECKPOINT`.

---

## 2. How to Connect AI Models (Gemini, Claude, ChatGPT & Local LLMs)

Orion provides **two seamless ways** to connect and operate your phone with Gemini, Claude, and ChatGPT:

### Mode A: Official AI App + Orion Floating Overlay Companion (Zero Setup Required)
Use your existing Google Gemini, Anthropic Claude, or OpenAI ChatGPT account with native provider chat history:
1. Open **Orion** and grant **Overlay Permission** (`Settings` tab → **Grant Overlay Permission** → **Launch Floating Orion Orb**).
2. On the **Home** screen (or inside the expanded Floating Overlay), tap:
   - **Gemini App + Overlay** (`com.google.android.apps.bard` or `gemini.google.com`)
   - **Claude App + Overlay** (`com.anthropic.claude` or `claude.ai`)
   - **ChatGPT App + Overlay** (`com.openai.chatgpt` or `chatgpt.com`)
3. Chat inside the official AI app so your conversation history is saved directly to your AI model's cloud chat history.
4. Copy any command or tap the floating **ORION OS** orb on top of the screen to run **Clipboard AI Command Runner**, voice commands, or any of the 20 mobile OS controls.

### Mode B: Direct REST / Proxy Gateway & Local Ollama / vLLM Connection
Connect Orion directly to an OpenAI-compatible REST gateway, Anthropic proxy, or local LAN inference server:
1. Open the **Models** tab in Orion.
2. Select a built-in model (**Gemini 4 Hydrogen**, **Claude 3.5 Sonnet**, **ChatGPT-4o**, **DeepSeek-R1**, **Ollama Llama 3.2 Vision**, **vLLM Qwen 2.5 Coder**) or tap **Add Custom Endpoint**:
   - **Model ID:** e.g. `gpt-4o`, `claude-3-7-sonnet`, or `llama3.2-vision`
   - **Provider:** `OPENAI`, `ANTHROPIC`, `GEMINI`, `OLLAMA`, `VLLM`, or `CUSTOM`
   - **Endpoint URL:**
     - Local Ollama: `http://127.0.0.1:11434/v1/chat/completions` (or your LAN IP `http://192.168.1.x:11434/v1/chat/completions`)
     - Local vLLM: `http://127.0.0.1:8000/v1/chat/completions`
     - Custom Secure Proxy Gateway: `https://your-gateway.example.com/v1/chat/completions`
3. Tap **Test Connection** to verify HTTP reachability and latency in milliseconds.
4. Tap **Lock Model** to set it as your active mobile operator brain.

---

## 3. How to Use Orion to Operate Your Mobile Device

### Natural-Language Commands (Voice or Text)
With **Auto-OS (Autonomous Mobile Operator Mode)** enabled on the Home screen, simply speak or type commands such as:
- *"Turn on flashlight torch"* / *"Turn off flashlight"*
- *"Raise media volume up"* / *"Mute phone volume"*
- *"Open Wi-Fi settings panel"* / *"Open Bluetooth panel"*
- *"Open ChatGPT"* / *"Open Claude"* / *"Open YouTube"* / *"Open WhatsApp"*
- *"Call +1-555-0199"*
- *"Send text message to +1-555-0199: I am on my way"*
- *"Send email to team@nirexion.io about release APK build"*
- *"Set morning alarm for 7:30 am"* / *"Set a 5 minute focus timer"*
- *"Schedule calendar meeting for Architecture Review"*
- *"Navigate to Golden Gate Bridge on Maps"*
- *"Open camera to take a photo"*
- *"Read screen OCR and copy summary to clipboard"*

### Execution Profiles (`FLASH` vs `PRO`) & Safety Policy
- **FLASH Profile:** Fast 2-step execution with low latency (`6s` step timeout).
- **PRO Profile:** Multi-step planner with pre-flight context check, intermediate OCR verification, and post-action evidence report (`12s` step timeout).
- **Safety Gate (`Settings` tab):** Choose between:
  - *Auto-Run Safe Intents & Confirm Sensitive Actions (Default)*
  - *Require Manual Approval Before Every Step*
  - *Dry-Run Simulation & Schema Validation Only*

---

## 4. Building the Android APK via GitHub Actions Workflow

This repository includes a complete GitHub Actions CI/CD workflow at [`.github/workflows/android-build.yml`](.github/workflows/android-build.yml) that automatically runs unit/Robolectric tests and builds both **Debug** and **Signed Release** APKs.

### How to Download APKs from GitHub Actions
1. Push your code to GitHub (`main`, `master`, `feature/**`, or `release/**` branches) or open the **Actions** tab in your GitHub repository.
2. Select **Orion Android APK Build (Debug & Release)** and click **Run workflow** (manual trigger is also supported).
3. Once the workflow completes, scroll to the **Artifacts** section at the bottom of the workflow summary page and download:
   - **`orion-debug-apk`** (`app-debug.apk`)
   - **`orion-release-apk`** (`app-release.apk`)

### Optional: Custom Release Signing in GitHub Secrets
Out of the box, the GitHub workflow automatically generates a valid signing key if no secrets are configured so your Release APK build always succeeds. To sign with your own persistent production keystore, add these repository secrets under **Settings → Secrets and variables → Actions**:
- `UPLOAD_KEYSTORE_BASE64`: Base64-encoded `.jks` file (`base64 -w 0 my-upload-key.jks`)
- `STORE_PASSWORD`: Your keystore password
- `KEY_PASSWORD`: Your key alias password (alias: `upload`)

### Building Locally via Terminal
```bash
# 1. Run JVM Unit & Robolectric Tests
./gradlew :app:testDebugUnitTest

# 2. Build Debug APK (Output: app/build/outputs/apk/debug/app-debug.apk)
./gradlew :app:assembleDebug

# 3. Build Signed Release APK (Output: app/build/outputs/apk/release/app-release.apk)
./gradlew :app:assembleRelease
```
