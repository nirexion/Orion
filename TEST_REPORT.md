# Orion Platform End-to-End Test Report

Date: 2026-12-29  
Scope: Android app (`app/`), Cloud Run MCP backend (`backend/`), and Edge WebSocket Gateway (`orion-cloud-gateway/`).

> **Strict Honesty Policy:** Only checks that actually executed and passed in this workspace are marked **PASS**. Flows requiring a physical Android device, live Cloud Run credentials, or third-party AI user accounts are marked **NOT VERIFIED (Environment Limit)**.

---

## 1. Automated Test Suite Summary

| Suite | Command | Result |
| --- | --- | --- |
| Backend TypeScript & Tests | `npm --prefix backend test` | **PASS — 27/27 passed** (includes new `backend/test/e2e.scenarios.test.mjs`) |
| Cloud Edge Gateway | `node --test orion-cloud-gateway/node/server.test.mjs` | **PASS — 1/1 passed** |
| Android Unit & Robolectric JVM + Compose UI | `./gradlew :app:testDebugUnitTest` | **PASS — 84/84 passed** (includes new `OrionEndToEndPlatformTest.kt`) |
| Android APK Compilation | `compile_applet` | **PASS — succeeded** |

**Total automated tests passing: 112/112.**

---

## 2. End-to-End Platform Steps (1–13)

| # | Step | Status | Evidence / Boundary |
| --- | --- | --- | --- |
| 1 | Install Orion Android application | **NOT VERIFIED** | No physical Android device or emulator/ADB available in this container (`compile_applet` builds APK cleanly). |
| 2 | Open Orion and complete onboarding | **PASS (Robolectric)** | `OrionEndToEndPlatformTest` launches `MainActivity`, steps through all 4 onboarding pages, and lands on Dashboard. |
| 3 | Enable required Android permissions | **PARTIAL (UI Verified)** | Control screen permission readout renders in `OrionEndToEndPlatformTest`; live OS Accessibility Service toggle requires a physical device. |
| 4 | Pair phone with Orion backend | **PASS (Simulated WS)** / **GAP** | `backend/` pairing + single-use code + JWT verified in `integration.relay.test.mjs` & `e2e.scenarios.test.mjs`. Android `OrionPublicRelayBridge` currently speaks `orion-cloud-gateway`'s `/bridge/connect` protocol rather than `backend/`'s `/v1/device/ws` (see `KNOWN_LIMITATIONS.md`). |
| 5 | Establish secure device connection | **PASS (Simulated WS + Gateway)** | Verified on both `backend/` (`/v1/device/ws` with replay nonce & JWT) and `orion-cloud-gateway/node/server.test.mjs`. |
| 6 | Configure compatible external MCP client | **PASS (MCP SDK Harness)** | Verified via official `@modelcontextprotocol/sdk` `StreamableHTTPClientTransport` + OAuth 2.1 PKCE (`backend/test/` provider harnesses). Live SaaS UI accounts not available in container. |
| 7 | Discover Orion's available tools | **PASS** | `tools/list` returns the exact 14 tools on `backend/` and 15 canonical Android tools on `OrionMcpHttpServer`. |
| 8 | Ask external AI assistant to launch an app | **PASS (MCP SDK)** | `device_launch_app` (backend) and `open_app` (Android HTTP MCP server) tested end-to-end via real HTTP JSON-RPC calls. |
| 9 | Receive MCP tool request | **PASS** | Verified on both `backend/` and `OrionMcpHttpServer`. |
| 10 | Validate authorization | **PASS** | Unauthenticated, wrong-token, expired-JWT, scope-missing, and cross-user session hijack attempts all rejected (`401`/`403`/`PERMISSION_MISSING`). |
| 11 | Execute operation on Android | **PASS (Robolectric Engine)** | `OrionDeviceExecutionEngineTest` verifies engine command execution, sandboxed file ops, path traversal blocks, and T2 confirmation. Real foreground app launch requires a physical device. |
| 12 | Return result to external AI assistant | **PASS** | Structured JSON tool results returned over Streamable HTTP MCP. |
| 13 | Display activity in Orion | **PASS (Robolectric)** | `OrionEndToEndPlatformTest` navigates to `Activity`, expands the recorded `open_app` card, and verifies `"E2E executed open_app"`. |

---

## 3. Resilience & Security Scenario Matrix

| Scenario | Status | Verified Behavior |
| --- | --- | --- |
| Device online & offline | **PASS** | Returns structured `DEVICE_OFFLINE` error cleanly with empty `data` (never fake results). |
| Network interruption mid-flight | **PASS** | `e2e.scenarios.test.mjs` terminates WS abruptly during `device_launch_app`; server rejects promptly with `DEVICE_OFFLINE` without hanging. |
| Permission revocation | **PASS** | Verified both on `backend/` (`PUT /v1/security/tool-permissions`) and Android (`OrionMcpStateBus.setToolAllowed`). |
| Expired authentication | **PASS** | `e2e.scenarios.test.mjs` verifies expired HS256 JWTs rejected with `401` (REST & MCP) and close code `4001` (WS). |
| Multiple tool requests | **PASS** | Concurrent burst of 5 MCP calls on `backend/` and sequential calls on Android `OrionMcpHttpServer` all succeed. |
| Sensitive action confirmation (`T2`) | **PASS** | `device_tap` / `device_type_text` / `file.move` queue confirmation; deny prevents execution; approve records/executes exactly once. |
| Emergency stop | **PASS** | Blocks incoming tool calls on Android until cleared; master automation switch off blocks calls on both `backend/` and Android. |
| Reconnection after restart | **PASS** | Backend reconnects with incremented `reconnectCount` after abrupt drop; Android `OrionMcpHttpServer` stops/restarts and resumes serving MCP requests. |
| Always-on public HTTPS MCP posture | **PASS (Compile & UI)** | Manual local "Start Server" / "Stop Server" button and `http://127.0.0.1:8765/mcp` display removed from Dashboard, Connections, Onboarding, Settings, and Gateway Sheet. Bridge auto-arms on launch once onboarding completes. |
