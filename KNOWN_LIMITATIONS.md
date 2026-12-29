# Orion Known Limitations

This file records verified architectural gaps and environment boundaries honestly. No item below is marked resolved until verified with a real test.

---

## 1. WebSocket Relay Protocol Split (`backend/` vs Android `OrionPublicRelayBridge`)
- **Status:** Open architectural integration gap.
- **Detail:**
  - The Android app's outbound client (`app/src/main/java/com/example/orion/mcp/OrionPublicRelayBridge.kt`) connects to **`/bridge/connect`** using `http_request` / `http_response` envelopes compatible with **`orion-cloud-gateway/`** and forwards them into `OrionMcpHttpServer.dispatchHttpRequest(...)` (15 Android MCP tools such as `open_app`, `observe_screen`, `get_device_status`).
  - The Cloud Run TypeScript backend (`backend/src/server.ts`) accepts outbound Android WebSockets at **`/v1/device/ws`** using `command.dispatch` / `command.result` envelopes for 14 canonical MCP tools (`device_get_info`, `device_launch_app`, `device_tap`, etc.).
  - `app/src/main/java/com/example/orion/engine/DeviceCommandManager.kt` implements the dotted engine handlers (`device.get_status`, `app.launch`, `file.create`, etc.) and passes Robolectric tests, but is **not yet directly wired** to a `wss://<host>/v1/device/ws` relay client.
- **Impact:** Out of the box, the Android app connects directly to **`orion-cloud-gateway/`**, while **`backend/`** is tested with simulated Android WS executors in automated integration/E2E suites. Unifying the Android outbound client to support `/v1/device/ws` directly is the top follow-up engineering task.

## 2. Backend Default In-Memory Storage
- `backend/` defaults to `InMemoryStorageAdapter`. Scaling beyond 1 Cloud Run instance or retaining pairings/audit metadata across container restarts requires implementing a durable transactional Firestore/database storage adapter (see `PRODUCTION_READINESS.md`).

## 3. Environment Verification Boundaries (Current Build Container)
- **No Physical Android Device / Emulator / ADB:** Physical APK install, real OS Accessibility Service toggling, foreground service survival under aggressive OEM battery optimization, and real screen-capture/tap automation across third-party apps were **not** verified in this container. UI and engine logic are verified via Robolectric JVM (`@Config(sdk = [36])`).
- **No Live Cloud Run Deployment from Container:** Container lacks live GCP credentials and Artifact Registry/Secret Manager access; `backend/` and `orion-cloud-gateway/` are verified via local loopback HTTP/WSS test suites.
- **No Live Consumer SaaS AI Accounts:** Live end-to-end tool calls through external ChatGPT, Claude, or Gemini web/desktop UIs require user accounts and a publicly reachable HTTPS deployment; compatibility is verified via official MCP SDK Streamable HTTP harnesses instead.

## 4. Official Consumer Mobile AI App Restrictions
- Official ChatGPT, Claude, and Gemini consumer mobile apps do not universally expose custom remote MCP server settings. Users must connect from supported web, desktop, developer, or CLI MCP-compatible surfaces.

## 5. Legacy Subprojects
- `orion-mcp-core/` is an earlier Postgres-backed MVP filesystem MCP server without pre-built `dist/` artifacts in this workspace; it is not part of the active Android/Cloud Run runtime.
