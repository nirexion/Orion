# Orion Developer Documentation

## 1. Repository Layout

| Path | Responsibility |
| --- | --- |
| `app/` | Kotlin + Jetpack Compose Android app (Material 3 futuristic Neumorphism, Sora + Plus Jakarta Sans + JetBrains Mono typography, Robolectric JVM tests) |
| `backend/` | Node.js/TypeScript Cloud Run MCP backend (official `@modelcontextprotocol/sdk`, Streamable HTTP `/mcp`, OAuth 2.1 PKCE, WSS relay `/v1/device/ws`, security controls, observability) |
| `orion-cloud-gateway/` | Edge WebSocket reverse-bridge (`wss://<host>/bridge/connect`) tunneling HTTPS requests directly into Android's `OrionMcpHttpServer.dispatchHttpRequest(...)` |
| `orion-mcp-core/` | Earlier MVP Postgres filesystem MCP server (reference/legacy) |
| `contracts/` | Shared cross-platform protocol schemas and tool definitions |
| `infra/` | Cloud Run service manifests (`service.dev.yaml`, `service.prod.yaml`), `deploy.sh`, `rollback.sh`, monitoring dashboards/alerts, cost control, backup runbook |
| `.github/workflows/` | CI/CD pipelines (backend CI, Android build & signing, Cloud Run deploy, security scans) |

---

## 2. Android App Architecture (`app/src/main/java/com/example/`)

- **`ui/theme/`**: Centralized Material 3 theme (`Color.kt`, `Theme.kt`, `Type.kt`) with Obsidian Titanium (dark) + Ceramic Frost (light) Neumorphic palettes and bundled `sora.ttf`.
- **`ui/components/`**: Sculpted Neumorphic primitives (`OrionNeumorphic.kt`, `OrionOrbAndGlass.kt`), zero-size `Canvas`/`drawBehind` safety guards, unified `48dp` `OrionNeoIconButton`, and `OrionEnergyOrb`.
- **`orion/frontend/`**: Clean presentation layer (`OrionFrontendShell.kt`, 7 screens: Onboarding, Dashboard, Connections, Control, Activity, Security, Settings).
- **`orion/mcp/`**:
  - `OrionMcpProtocol.kt`: Tool definitions, JSON-RPC 2.0 engine, `McpServerRuntimeState` (including `hasPublicGateway` and `publicMcpEndpoint`), and `OrionMcpStateBus`.
  - `OrionMcpHttpServer.kt`: Transport-agnostic HTTP/OAuth 2.1/Streamable HTTP request processor (`dispatchHttpRequest`) plus local loopback self-test utilities.
  - `OrionPublicRelayBridge.kt`: Persistent outbound `wss://` reverse-bridge client with automatic reconnection backoff.
  - `OrionMcpServerService.kt`: Foreground service auto-armed on launch once onboarding completes; syncs live preferences and connects outbound to the public HTTPS gateway.
- **`orion/engine/`**: `DeviceCommandManager.kt`, `FileOperationController.kt` (sandboxed file ops, traversal protection, T2 confirmation gate, scope/expiry enforcement).
- **`data/local/`**: Encrypted DataStore/preferences (`OrionPreferencesStore.kt`) and hardware-keystore credential vault (`OrionSecureCredentialVault.kt`).

---

## 3. Backend Architecture (`backend/src/`)

- `server.ts`: HTTP/HTTPS server, security headers, CORS allowlist, `/mcp` Streamable HTTP transport, REST endpoints (`/v1/auth/*`, `/v1/pairing/*`, `/v1/devices/*`, `/v1/commands/*`, `/v1/approvals/*`, `/v1/security/*`, `/v1/integrations/*`, `/v1/audit/*`), `/health`, `/ready`, `/metrics`, and WSS `/v1/device/ws`.
- `mcp/orionMcpTools.ts`: Strict Zod schemas and canonical definitions for the 14 MCP tools across `read_only` (`T0`), `normal` (`T1`), `confirm_required` (`T2`), and explicit `blocked` lists.
- `auth/authenticationService.ts` & `auth/oauth21.ts`: Scrypt password hashing, single-use pairing codes, HMAC-HS256 short-lived JWTs with JTI & epoch revocation, OAuth 2.1 DCR + PKCE (`S256`) + rotating refresh tokens with reuse detection.
- `bridge/deviceRelay.ts` & `bridge/wsHub.ts`: Outbound Android WS session management, heartbeat sweeps, replay nonce cache, per-socket rate limiting, timeout handling (`504 COMMAND_TIMEOUT`), and immediate disconnect on device drop/revocation.
- `security/securityControlStore.ts`: Master automation switch and per-tool revocation flags.
- `observability/metrics.ts`: Prometheus-compatible `/metrics` collector (auth-gated via `METRICS_BEARER_TOKEN` or loopback).

---

## 4. Running Automated Tests Locally

### Backend (TypeScript build + 27 Node.js tests)
```bash
npm --prefix backend run typecheck
npm --prefix backend run build
npm --prefix backend test
```

### Cloud Edge Gateway
```bash
node --test orion-cloud-gateway/node/server.test.mjs
```

### Android (Robolectric JVM + Compose UI tests — no emulator required)
```bash
./gradlew :app:testDebugUnitTest
```

### Android Compile Check
```bash
./gradlew :app:assembleDebug
```

---

## 5. Deployment

See [`DEPLOYMENT.md`](DEPLOYMENT.md) and [`PRODUCTION_READINESS.md`](PRODUCTION_READINESS.md) for Cloud Run deployment (`infra/cloud-run/deploy.sh`), Secret Manager setup, Android release signing via environment variables (`KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`), and rollback procedures.
