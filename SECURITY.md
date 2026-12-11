# ORION Security & Privacy Architecture

## 1. Provider-Owned Conversation History (Zero Local Chatbot Transcripts)
ORION is an eyes-and-hands bridge, **not** a replacement chatbot.
- **Selected AI Provider Owns History:** When using **OpenAI Responses API** (`https://api.openai.com/v1/responses`), ORION sends `previous_response_id` so OpenAI maintains server-side conversation continuity.
- **No Local Chat Transcript Duplication:** ORION purges local chat tables at startup and stores **only** opaque operational metadata (`providerConversationId`, `lastProviderResponseId`, active automation session checkpoints, and operational audit logs).
- **Explicit 3-State Distinction:**
  1. **ChatGPT Consumer Android App History** — Private to OpenAI's consumer app. ORION never reads private app storage, never uses undocumented private ChatGPT APIs, and never claims an OpenAI API session is identical to a consumer ChatGPT app thread. Use **ChatGPT App Handoff** for explicit user-controlled handoff into the installed ChatGPT Android app.
  2. **Provider API Server-Side State** — Managed by OpenAI/Gemini APIs using user-supplied credentials.
  3. **ORION Operational State** — Temporary screen observations, step verification checkpoints, and audit logs.

## 2. Official Android Permissions & User Consent
ORION never bypasses Android security or silently grants permissions:
- **Screen Capture (`MediaProjection`):** Always requested via Android's official system consent dialog (`MediaProjectionManager.createScreenCaptureIntent()`), runs with a visible foreground notification (`FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION`) containing an instant **Stop Capture** action.
- **UI Observation & Control (`AccessibilityService`):** Enabled strictly by the user in **Android Settings → Accessibility → Orion**.
- **Observation Modes:** Configurable (`On-Demand`, `After Action`, `Event-Triggered`, `Periodic Active Only`). Periodic capture NEVER runs while idle.

## 3. Sensitive Data Redaction & Credential Storage
- **Hardware-Backed API Key Vault:** Provider API keys are encrypted locally using **AndroidKeyStore AES-256-GCM** (`OrionSecureCredentialVault`) — never stored in plain text, never logged, and never transmitted to unrelated providers.
- **Password, MFA, CAPTCHA & OAuth Protection:**
  - Accessibility node traversal replaces password fields (`node.isPassword == true`) with `[REDACTED_PASSWORD_FIELD]`.
  - Automated text input (`ACTION_SET_TEXT` / `ACTION_PASTE`) is strictly blocked on password nodes.
  - Whenever a password screen, CAPTCHA, 2-Step Verification / MFA, or Google OAuth dialog is detected, ORION automatically suppresses screenshot capture and pauses automation for manual user intervention.
- **Temporary Screenshot Retention:** Configurable (`Delete Immediately After Send`, `Auto-Purge After 5 Minutes`, `Delete When Session Ends`) with one-tap manual purge and **Terminate Session**.

## 4. Mandatory User Approval & Weights Protection
`OrionActionValidator` enforces explicit confirmation before:
- Google account authorization & Google Drive mounts
- Sensitive file modifications, deletions, or overwrites
- Committing or publishing code
- Resetting Colab runtimes
- Financially significant actions
- **SPIKE Original Weights Protection Lock:** Refuses commands attempting to delete or overwrite `SPIKE/teacher_student_v2/teacher/` or existing checkpoints.

## 5. Emergency Stop & Honest Error Reporting
- **Emergency Stop** is always reachable from the Bridge screen, Floating Overlay orb, and active foreground notification, halting all coroutine jobs and pending approvals immediately.
- Unsupported operations are explicitly classified and logged as **`UNSUPPORTED`** — never falsely marked `COMPLETED`.
