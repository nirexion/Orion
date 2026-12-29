# Orion Security Implementation & Audit Report

**Scope:** Orion Android App (`com.nirexion.orion`), Orion Android Device Execution Engine, On-Device MCP Server & OAuth 2.1 Engine, and Orion Node.js/TypeScript Cloud Relay & MCP Backend (`/backend`).  
**Date:** 2026-12-29  
**Dependency Audit:** `npm --prefix backend audit --json` reported **0 known vulnerabilities across 100 dependencies**.

> **Honest Verification Scope:** Verification was executed via TypeScript compilation, Node.js test suites (`node --test`), Android Gradle compilation, and Robolectric/JUnit unit tests (`@Config(sdk = [36])`). Live physical Android hardware, ADB/emulator instrumentation, and live OpenAI/Google/Anthropic cloud connectors were not available in this build environment.

---

## 1. Fixes Implemented During This Audit

| Area | Finding | Fix Applied |
| :--- | :--- | :--- |
| **Backend Approval Binding** | Any paired device belonging to the same user could approve another device's pending T2 sensitive action. | Bound `ApprovalQueue.decide(...)` and `POST /v1/approvals/:id/decision` to the caller's `deviceId` (`claims.did`). Device revocation now cancels all pending T2 approvals for that device (`revokeForDevice`). |
| **Backend Token Revocation** | `OAuth21Service.revokeToken` parsed JWT payloads without verifying HMAC-SHA256 signatures first, allowing forged tokens to add arbitrary `jti` values to the revocation list. | Verified HMAC-SHA256 signature with `crypto.timingSafeEqual` before revoking `jti`; wrapped `JSON.parse` in `try/catch` and strictly validated required claim types (`sub`, `gid`, `did`, `exp`, `scopes`). |
| **Backend Grant Expiry** | OAuth 2.1 grants lacked an absolute expiration window. | Added `expiresAt` (`grantTtlMs`, default 30 days) on `OAuthGrantRecord`, enforced during `verifyToken` and `rotateRefreshToken`. |
| **Backend Prototype Safety** | `validateToolInvocation` looked up tool names directly on `TOOL_REGISTRY`, allowing inherited prototype names (`constructor`, `toString`, `__proto__`); JSON body parsing accepted prototype keys. | Enforced `Object.hasOwn(TOOL_REGISTRY, toolName)` and added recursive `hasDangerousPrototypeKeys` rejection (depth limit 8) in `readJsonBody`. |
| **Backend Replay Protection** | Inbound WebSocket frames carrying a stale or non-finite timestamp without a `nonce` bypassed replay-window validation. | Rejected frames with stale, future, or non-finite `ts` even when `nonce` is omitted (`TIMESTAMP_OUT_OF_WINDOW`). |
| **Backend User Controls & Privacy** | No server-side master automation toggle, per-tool revocation, disconnect-all-clients endpoint, or per-user operational data deletion endpoint. | Added `SecurityControlStore` and REST routes: `GET /v1/security/controls`, `PUT /v1/security/master-switch`, `PUT /v1/security/tool-permissions`, `POST /v1/security/disconnect-all-clients`, `DELETE /v1/audit`, and `DELETE /v1/data`. Updated `GET /v1/mcp/tools` and `CommandRouter` to enforce `AUTOMATION_DISABLED` / `TOOL_REVOKED` (HTTP 403). |
| **Backend Error Handling & Headers** | Unexpected server errors could surface internal messages. | Replaced fallback error responses with generic `500 { error: "internal_error" }` using an explicit allowlist of client error codes. Added `X-Frame-Options: DENY` and `Cross-Origin-Resource-Policy: same-origin` headers. |
| **Android MCP Session Binding** | On-device MCP sessions were keyed only by `Mcp-Session-Id` without verifying the caller's credential, allowing a different valid token to hijack or delete another client's session. | Bound `McpSessionInfo` to the SHA-256 `authFingerprint` of the credential and enforced matching fingerprints (HTTP 403) on `POST /mcp`, `DELETE /mcp`, `POST /messages`, and `GET /mcp` SSE streams. |
| **Android Rate Limiting & OAuth Lockout** | On-device API rate limiting trusted client-supplied `mcp-session-id`, `/oauth/*` endpoints had no rate limit, and OAuth consent nonces allowed unlimited pairing-token guesses. | Keyed rate limiting strictly on `remoteAddress`, added `AUTH_RATE_LIMIT_PER_MIN = 20` on `/oauth/*`, bounded `rateWindowMap` (`MAX_RATE_KEYS = 2_000`) and `registeredClients` (`MAX_REGISTERED_CLIENTS = 500`), added 5-attempt consent lockout (`429`), and added SHA-256 refresh token reuse detection revoking all tokens for that client. |
| **Android CORS, Host & Health JSON** | Origin check `startsWith("http://localhost:")` accepted userinfo spoofing (`http://localhost:80@evil.com`), unvalidated `Host`/`X-Forwarded-Host` poisoned origins, `/health` used raw JSON string interpolation, and negative `content-length` was not explicitly rejected. | Parsed origins with `java.net.URI` requiring `userInfo == null` and empty path; sanitized host headers with `SAFE_HOST_REGEX`; serialized `/health` with Moshi; rejected negative `content-length`; added default `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, and `Referrer-Policy: no-referrer` headers. |
| **Android Input Validation** | `FileOperationController.createFile` did not block control characters; `resolveSafeSandboxFile` did not explicitly reject null bytes/newlines; `AppController.dial` permitted `*`/`#` (USSD codes); `open_map` lacked control-char checks. | Blocked control characters, `\u0000`, `\r`, `\n`, and path traversal (`..`) in file operations; blocked `*`/`#` USSD characters in dial intents and sanitized `geo:` URIs. |
| **Android Security Center Controls & Bug Fix** | Individual session **Revoke** button in `OrionSecurityCenterScreen` called `onRevokeAllLocalSessions`, wiping all sessions instead of the selected one; UI lacked master switch, per-tool revocation toggles, and full local operational data deletion. | Fixed per-session revoke to call `onRevokeSession(client.sessionId)`. Added **Master Automation Switch**, **Individual Tool Permissions** toggles (11 core tools), and **Clear All Local Data** button wired to `OrionMcpStateBus`, `OrionVisionStateHolder.purgeTemporaryScreenshots`, and `OrionDao` (audit logs, tasks, steps, messages, conversations, memory facts). Added matching data deletion button in Settings → Privacy. |

---

## 2. Verified Protections Already Present

- **No Login / Zero Cloud Userdata on Android:** The Android app operates locally with no Firebase Auth, no Firestore userdata storage, and no embedded LLM/API keys.
- **Component Export Hygiene:** `AndroidManifest.xml` marks app services `exported="false"` (with Accessibility Service restricted by `BIND_ACCESSIBILITY_SERVICE`).
- **Transport Security:** `network_security_config.xml` sets `cleartextTrafficPermitted="false"` globally (cleartext permitted only for loopback/LAN development hosts).
- **Backup & Transfer Exclusions:** `backup_rules.xml` and `data_extraction_rules.xml` exclude encrypted databases, key vaults, and DataStore preferences from cloud backup and device-to-device transfer.
- **Credential & Database Encryption:** `OrionSecureCredentialVault.kt` uses Android Keystore AES-256-GCM with v2 AAD envelopes. When SQLCipher/Keystore cannot initialize, `OrionNoOpDao` operates strictly in memory with no plaintext disk fallback.
- **On-Device Security Policy:** `OrionDeviceSecurityPolicy.kt` enforces a denylist for banking, wallet, authenticator, password manager, biometric, and permission-controller apps, blocks self-interaction with `com.nirexion.orion`, restricts URLs to HTTPS, and escalates sensitive action labels to T2 user confirmation.
- **Web Portal Hardening:** `OrionMcpWebPortal.kt` HTML-escapes dynamic values, embeds no secrets, applies strict CSP headers, and avoids `localStorage`/`sessionStorage`.
- **Single-Use Pairing & Replay Controls:** Backend pairing sessions are single-use with random nonces; command routing uses sliding-window rate limits, replay nonces, strict Zod schemas, and metadata-only audit records (no raw conversation history or secrets stored).

---

## 3. Security Testing & Results

### Backend Suite (`npm --prefix backend test` — **23/23 Passed**)
- Typecheck (`tsc --noEmit`) & Build (`tsc`): **Passed**
- New suite `/backend/test/security.audit.test.mjs` (**6/6 Passed**):
  1. **Authentication abuse:** Forged JWT revocation rejected, corrupted payload and invalid claim types rejected (`INVALID_TOKEN`).
  2. **Rate limiting:** Repeated invalid login attempts trigger HTTP `429`.
  3. **Malicious inputs & headers:** `__proto__` JSON bodies rejected (`400`), prototype-chain tool names (`constructor`, `toString`, `__proto__`) rejected (`400`), security headers (`X-Content-Type-Options`, `X-Frame-Options`, `Cross-Origin-Resource-Policy`) verified.
  4. **Permission bypass & user controls:** Cross-device T2 approval denied (`409`), device revocation denies pending T2 approvals, per-tool revocation reflected in `/v1/mcp/tools` and enforced (`403 TOOL_REVOKED`), master switch enforced (`403 AUTOMATION_DISABLED`), disconnect-all-clients revokes OAuth grants (`TOKEN_REVOKED`).
  5. **Replay protection:** Stale WebSocket heartbeat without a nonce rejected (`TIMESTAMP_OUT_OF_WINDOW`).
  6. **Privacy & tenant-isolated deletion:** `DELETE /v1/data` clears only the calling user's audit trail and controls without impacting another user.
- Existing suites (`contract`, `unit.services`, `integration.relay`, `mcp.protocol`, `providers.integration`): **17/17 Passed**.

### Android Suite (`compile_applet` + `./gradlew :app:testDebugUnitTest` — **83/83 Passed**)
- Gradle Kotlin/Compose compilation (`compile_applet`): **Passed**
- New suite `/app/src/test/java/com/example/OrionSecurityAuditTest.kt` (**6/6 Passed**):
  1. **Session hijacking:** Second valid credential attempting `POST /mcp` or `DELETE /mcp` against another client's `Mcp-Session-Id` receives HTTP `403`, leaving the owner session intact.
  2. **CORS, Host & OAuth rate limiting:** `http://localhost:80@evil.com` and `https://chatgpt.com.evil.com` rejected; poisoned `X-Forwarded-Host` neutralized in `/health` JSON; `/oauth/token` brute-force triggers HTTP `429`.
  3. **OAuth consent lockout & refresh reuse:** 5th invalid pairing token locks and deletes consent nonce (`429`); reusing a rotated refresh token immediately revokes the client's active access token.
  4. **Master switch, per-tool revocation & policy:** `OrionMcpProtocolEngine` and `DeviceCommandManager` block unverified auth (`DENIED_UNAUTHORIZED`), disabled master switch (`AUTOMATION_DISABLED`), and revoked tools (`TOOL_REVOKED`); denylist verified for `com.nirexion.orion`, `com.android.settings.biometrics`, `com.android.permissioncontroller`, and wallet packages.
  5. **File & intent validation:** Path traversal (`../../etc`), null bytes (`\u0000`), newline filenames, and USSD dial codes (`*#06#`) blocked.
  6. **Data deletion:** `OrionMcpStateBus.clearAllLocalOperationalData()` clears call history, wire logs, and tool counters.
- Existing Android unit/Robolectric tests: **77/77 Passed**.

---

## 4. Unresolved Risks & Recommended Production Mitigations

1. **In-Memory Backend State (Single-Instance Only):**  
   The backend currently defaults to in-memory stores (`OAuth21Service`, `SecurityControlStore`, `ApprovalQueue`, `AuditService`, `InMemoryStorageAdapter`). Restarting the server or running multiple Cloud Run instances drops state and breaks cross-instance replay/revocation consistency.  
   *Mitigation:* Wire Firestore/Redis transactional persistence before multi-instance production deployment.
2. **Ephemeral JWT Signing Secret Fallback:**  
   If `JWT_SIGNING_SECRET` is unset, the backend generates a random per-process secret at startup, invalidating tokens across restarts/replicas.  
   *Mitigation:* Inject a persistent high-entropy secret via Secret Manager in production.
3. **Custom Embedded Android HTTP Server:**  
   `OrionMcpHttpServer` uses a custom socket HTTP parser (hardened, bounded, and tested) rather than a full battle-tested HTTP engine such as Ktor/Netty.  
   *Mitigation:* Keep direct HTTP access scoped to loopback/trusted LANs and use the authenticated outbound Cloud Relay for remote internet access.
4. **LAN Development Cleartext Exceptions:**  
   `network_security_config.xml` allows cleartext HTTP for `orion.open` and `.local` hosts alongside loopback addresses.  
   *Mitigation:* Restrict cleartext strictly to `127.0.0.1`/`localhost` in release builds once remote relays enforce HTTPS/WSS everywhere.
5. **TLS Termination Dependency:**  
   Direct backend TLS requires `TLS_CERT_PATH` and `TLS_KEY_PATH`; otherwise TLS termination must be enforced by the upstream reverse proxy / Cloud Run ingress.
6. **Hardware & Live Assistant Verification Gap:**  
   Real Accessibility gestures, hardware Keystore attestation, SQLCipher runtime behavior on physical devices, and live ChatGPT/Claude/Gemini connector handshakes were not exercised because no emulator/ADB or external AI credentials exist in this environment.  
   *Mitigation:* Run a physical-device QA pass and live connector smoke test prior to public release.
