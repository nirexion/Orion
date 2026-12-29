# Orion Android Device Execution Engine

Local-only, zero-login execution engine that executes **authorized** device operations on behalf of official AI assistants connected through the Orion MCP architecture. All controllers use real Android SDK APIs—no simulated stubs, no secret recording, and no security bypasses.

## Architecture

| Component | Responsibility |
| --- | --- |
| `DeviceCommandManager` | Central gatekeeper: emergency stop, allowlisted tool lookup, OS API level checks, `CommandAuthorization` validation, local policy guardrails, T2 confirmation gate, timeout/cancellation, and result recording. |
| `PermissionManager` | Live permission status evaluator (Accessibility, Overlay, `POST_NOTIFICATIONS`, NotificationListener, MediaProjection, persisted SAF folder count) and allowlisted Settings intent launcher. |
| `DeviceStatusController` | Real Android version, device model/ABIs, battery telemetry, active network transport/validation/metered status, RAM, and internal storage snapshot. |
| `AppController` | Scoped `<queries>` launchable app listing, denylist-enforced app launch, and safe allowlisted Android intents (`https://` URLs, maps, dial/SMS/email drafts, share, alarm, timer, calendar, camera). |
| `AccessibilityController` | Wrapper around `OrionAccessibilityService` for reading visible UI trees (passwords redacted), tapping, scrolling, entering text, and executing global navigation actions. Enforces self-protection and denylist guards. |
| `ScreenInteractionController` | Returns screen metadata + UI tree and, strictly when the user consented to a live MediaProjection session, latest OCR excerpt. Suppresses output on sensitive authentication screens. |
| `FileOperationController` | Scoped file operations restricted to `<filesDir>/orion_workspace` and user-granted persisted SAF tree URIs. Blocks path traversal (`..`), enforces read/write size caps, and rejects ungranted document URIs. |
| `ExecutionResultManager` | Tracks active coroutine jobs for per-command cancellation, global emergency-stop cancellation, and a bounded in-memory audit history (max 100 entries, no cloud storage). |

## Supported Tools (22)

1. **Device Information (`device:read`, T0)**: `device.get_android_version`, `device.get_model`, `device.get_battery_status`, `device.get_network_status`, `device.get_status`
2. **Application Operations (`app:launch`, T0/T1)**: `app.list_launchable`, `app.launch`, `app.open_intent`
3. **Screen Operations (`screen:read` / `screen:interact`, T0/T1/T2)**: `screen.capture_info`, `screen.read_ui_tree`, `screen.tap` *(T2)*, `screen.scroll`, `screen.enter_text` *(T2)*, `screen.press_navigation`
4. **Scoped File Operations (`file:scoped`, T0/T1/T2)**: `file.list`, `file.read`, `file.create`, `file.copy`, `file.move` *(T2)*
5. **Device / System Operations (`system:settings` / `device:read`, T0/T1)**: `system.open_settings`, `system.open_intent`, `system.get_permissions`

## Security Guarantees

- **Strict Authorization**: Zero commands execute unless `CommandAuthorization` has non-blank `sessionId`, `clientName`, and `tokenFingerprint`, `verifiedSignature == true`, has not expired, and contains the required scope.
- **User Confirmation (T2)**: `screen.tap`, `screen.enter_text`, and `file.move` require either `userConfirmationGranted == true` or explicit approval from `confirmationHandler`.
- **Self-Protection & Denylist**: Orion blocks reading or automating its own UI (`com.nirexion.orion`), system permission/credential dialogs, password managers, authenticators, and banking/wallet apps.
- **Emergency Stop & Cancellation**: `emergencyStop()` immediately sets the local kill switch, triggers `OrionMcpStateBus.triggerEmergencyStop()`, and cancels every active command coroutine. `cancelCommand(id)` cancels a single in-flight command.
- **Transparent Permissions**: Orion never requests broad storage permissions (`READ_EXTERNAL_STORAGE`, `READ_MEDIA_*`, `MANAGE_EXTERNAL_STORAGE`) or `QUERY_ALL_PACKAGES`.

## Unsupported Operations & Android Version Restrictions

| Operation / Restriction | Reason / OS Version |
| --- | --- |
| Silent/background screen recording | Blocked by Android security model and Orion policy. MediaProjection requires per-session OS consent. |
| Reading or entering text in password/PIN/biometric fields | Hard-blocked in `AccessibilityController` and `OrionAccessibilityService`. |
| Direct SMS sending or automatic phone call placement | Only pre-filled drafts (`ACTION_SENDTO`, `ACTION_DIAL`) are permitted so the user confirms sending. |
| Broad storage scanning (`READ_EXTERNAL_STORAGE` / `MANAGE_EXTERNAL_STORAGE`) | Disallowed by Google Play policy; use app sandbox or user-picked SAF folders. |
| Cross-root / SAF file copy & move | Currently scoped to the Orion app-private workspace (`<filesDir>/orion_workspace`). |
| Silent app install/uninstall or modifying system settings | Restricted to system/MDM apps on standard Android devices. |
| `app.list_launchable` package visibility | Android 11+ (API 30+) limits visibility to packages matching manifest `<queries>`. |
| `GLOBAL_ACTION_TAKE_SCREENSHOT` | Requires Android 9 (API 28+); returns `UNSUPPORTED_OS_VERSION` on API 26–27. |
| `POST_NOTIFICATIONS` runtime permission prompt | Requires Android 13 (API 33+); earlier versions grant notifications at install time. |
| `ACTION_SET_TEXT` on custom canvas/WebView fields | Some non-standard views ignore Accessibility text input and return an explicit error. |
