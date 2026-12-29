# Orion Backend & Secure Device Relay — API & Protocol Reference

The Orion backend is a **TypeScript / Node.js MCP gateway** that connects official AI assistants (ChatGPT, Claude, Gemini, and MCP-compatible clients) to Android devices over an **outbound, authenticated WSS relay**. Orion performs zero LLM inference and stores zero AI conversation history.

## Core Architecture

| Service | Module | Responsibility |
| --- | --- | --- |
| `AuthenticationService` | `src/auth/authenticationService.ts` | User auth (`scrypt` password hashes), device registration & ownership, single-use hashed pairing sessions, short-lived signed tokens (default 15m TTL), rotating device refresh tokens with reuse detection, and immediate revocation (JTI + user/device epoch). |
| `DeviceSessionService` | `src/sessions/deviceSessionService.ts` | Tracks connected Android devices, reconnect counts, heartbeats, latency, safe disconnect handling (prevents fast-reconnect races), and stale-session eviction. |
| `CommandRouter` | `src/router/commandRouter.ts` | Validates MCP/REST tool calls against strict Zod allowlist (`src/registry/toolRegistry.ts`), checks rate limits, replay nonces/timestamps, per-device ownership, OAuth scopes, tracks command IDs, enqueues T2 approvals, and dispatches T0/T1 commands. |
| `DeviceRelay` | `src/bridge/deviceRelay.ts` | Manages outbound persistent Android WebSockets (`maxPayload: 64 KB`), frame-level replay protection, per-socket rate limiting, heartbeat sweeps, command delivery, timeouts, and revocation disconnects. |
| `AuditService` | `src/audit/auditService.ts` | Append-only, metadata-only event log supporting revocation events, IP masking, filtered security investigation queries, and summary posture metrics. |
| `OrionStorageAdapter` | `src/storage/storeAdapter.ts` | Persistence boundary defaulting to `InMemoryStorageAdapter`; Firestore-ready for `users/{uid}`, `users/{uid}/devices/{deviceId}`, and `users/{uid}/auditEvents/{eventId}`. |

> **Important Network Rule**: Android always initiates an **outbound** TLS-encrypted WebSocket connection (`wss://<host>/v1/device/ws`) to the relay. External AI services never connect directly to Android `localhost`.

## Security Controls

- **TLS Encryption**: Direct TLS when `TLS_CERT_PATH` and `TLS_KEY_PATH` are set; otherwise terminates TLS at Cloud Run / reverse proxy. All responses include `Strict-Transport-Security`, `X-Content-Type-Options: nosniff`, `Cache-Control: no-store`, and `Referrer-Policy: no-referrer`.
- **Short-Lived Tokens & Immediate Revocation**: Access tokens default to `900s` (15m). Logout or device revocation invalidates tokens immediately via JTI deny-cache and monotonic revocation epochs.
- **Authenticated Pairing**: Pairing codes are stored only as SHA-256 hashes, paired with a random `challengeNonce`, capped TTL (`PAIRING_TTL_MS`, default 5m), and consumed atomically on first valid exchange.
- **Rate Limiting**: Bounded sliding-window limiters on auth/pairing/OAuth routes (`AUTH_RATE_LIMIT_PER_MIN`), general API/MCP routes, per-session commands (`RATE_LIMIT_PER_MIN`), and per-socket WS frames.
- **Replay Protection**: Commands and WS frames carrying `nonce` + `timestampMs` (or headers `X-Orion-Nonce` / `X-Orion-Timestamp`) must be inside `±REPLAY_WINDOW_MS` (default 60s) and never previously consumed.
- **No Arbitrary Remote Shell**: Only explicitly allowlisted tools in `toolRegistry.ts` with `.strict()` Zod schemas are accepted. Unknown tools and extra fields (such as spoofed `tier` or `approved`) are rejected.
- **Zero Conversation Storage**: Audit records store only metadata (event ID, timestamp, user/device IDs, tool name, tier, decision, error code, duration, masked IP).

## REST API Endpoints

### Health & Discovery
- `GET /health` — Service health, version, active storage driver, TLS mode.
- `GET /ready` — Readiness probe with `activeSockets` and `activeSessions`.
- `GET /.well-known/oauth-protected-resource` — RFC 9728 metadata.
- `GET /.well-known/oauth-authorization-server` — RFC 8414 metadata.

### Authentication (`AuthenticationService`)
- `POST /v1/auth/register` — `{ email, password, displayName? }` → `201` `{ user, token_type, access_token, expires_in, jti }`
- `POST /v1/auth/login` — `{ email, password }` → `200` `{ user, token_type, access_token, expires_in, jti }`
- `POST /v1/auth/logout` *(Bearer user token)* — Immediately revokes current token JTI.
- `POST /v1/auth/device/refresh` — `{ refresh_token }` → Rotates device refresh token and returns fresh short-lived `device_ws` access token. Reusing a rotated token revokes the device immediately.

### Devices & Authenticated Pairing
- `POST /v1/devices/register` *(Bearer user token)* — `{ deviceName, model?, androidVersion?, capabilities? }` → `201` `{ device }`
- `GET /v1/devices` *(Bearer user token)* — Lists caller's devices with `online` and active `session` metadata.
- `GET /v1/devices/:deviceId` *(Bearer user token)* — Returns a single owned device (`404` if not owned/missing).
- `POST /v1/devices/:deviceId/revoke` *(Bearer user token)* — Revokes device, invalidates device & OAuth tokens, closes live WSS socket (`4003 DEVICE_REVOKED`), and logs revocation event.
- `POST /v1/pairing/sessions` *(Bearer user token)* — `{ deviceId?, deviceName?, scopes? }` → `201` `{ pairingId, deviceId, pairingCode, challengeNonce, expiresAt, ttlSec }`
- `POST /v1/pairing/complete` — `{ pairingId, pairingCode, challengeNonce, model?, androidVersion?, capabilities? }` → `200` `{ device, token_type, access_token, expires_in, refresh_token, scope, relay_path }`

### Sessions, Commands, Approvals & Audit
- `GET /v1/sessions` *(Bearer user token)* — Lists active and recent device sessions for the caller.
- `POST /v1/commands` *(Bearer user token)* — `{ deviceId, tool, args?, commandId?, nonce?, timestampMs?, scopes? }` → Executes through `CommandRouter`. Supports `X-Orion-Nonce` and `X-Orion-Timestamp` headers. Status codes: `200` ok, `400` invalid/unknown tool, `403` missing scope or revoked device, `409` replay detected, `429` rate limited, `503` device offline, `504` timeout.
- `GET /v1/commands?deviceId=&limit=` *(Bearer user token)* — Lists tracked commands for the caller.
- `GET /v1/commands/:commandId` *(Bearer user token)* — Status and timing metadata for a tracked command ID.
- `POST /v1/approvals/:actionId/decision` *(Bearer device token)* — `{ decision: "approve" | "deny" }` → Atomic single-use T2 approval resolution (`409` duplicate, `410` expired).
- `GET /v1/audit?deviceId=&tool=&category=&decision=&ok=&limit=` *(Bearer user token)* — Filtered metadata-only audit log.
- `GET /v1/audit/summary` *(Bearer user token)* — Security posture counts (success/failure, policy blocks, replay blocks, rate limits, revocations).

### OAuth 2.1 & MCP Streamable HTTP
- `POST /oauth/register` — Dynamic client registration (trusted redirect URI allowlist).
- `POST /oauth/token` — `authorization_code` (PKCE S256 mandatory) or `refresh_token` rotation.
- `POST /oauth/revoke` — Revokes OAuth token/grant.
- `POST /mcp` *(Bearer `mcp_access` token)* — Official `@modelcontextprotocol/sdk` Streamable HTTP endpoint bound strictly to caller claims.

## Outbound Android WebSocket Relay Protocol (`/v1/device/ws`)

### Connection Handshake
- Protocol: `wss://<host>/v1/device/ws`
- Required Header: `Authorization: Bearer <short-lived device_ws token>`
- Optional Header: `X-Orion-Client-Version: <version>`
- Rejects missing/invalid/expired/revoked tokens with close code `4001`.
- Maximum payload: `65536` bytes (`64 KB`).

### Frame Envelope (`v: 1`)
Every JSON frame carries `{ "v": 1, "type": "<type>", "id"?: "<id>", "ts": <epochMs>, "nonce"?: "<nonce>", "expiresAt"?: <epochMs>, "payload"?: { ... } }`.

| Direction | `type` | Purpose |
| --- | --- | --- |
| Relay → Device | `session.ready` | Sent immediately after auth with `sessionId`, `reconnectCount`, `heartbeatIntervalSec`. |
| Relay → Device | `command.dispatch` | Delivers authorized T0/T1 tool (`tool`, `tier`, `args`, `clientName`, `idempotencyKey`) with `expiresAt`. |
| Device → Relay | `command.result` | Returns `{ ok, data?, errorCode?, errorMessage?, durationMs? }` matching the dispatched `id`. |
| Relay → Device | `approval.request` | Notifies Android of a pending T2 action (`actionId`, `commandId`, `tool`, `summary`, `argsHash`). |
| Relay → Device | `policy.revoke` | Sent immediately before closing socket (`4003`) on device/user revocation. |
| Bidirectional | `ping` / `pong` | Keepalive heartbeat; stale connections past `HEARTBEAT_TIMEOUT_MS` are closed with `4000`. |
| Relay → Device | `error` | Returned when a frame fails replay protection (`REPLAY_DETECTED`, `TIMESTAMP_OUT_OF_WINDOW`, `INVALID_NONCE`). |

### Reconnection Strategy
Android should reconnect with jittered exponential backoff (`1s → 2s → 4s → ... → 30s`), refreshing its short-lived `device_ws` token via `POST /v1/auth/device/refresh` if expired or rejected with `4001`. `DeviceSessionService` increments `reconnectCount` and safely ignores late close frames from superseded sockets.

## Local Build & Test Commands

```bash
npm --prefix backend run typecheck
npm --prefix backend run build
npm --prefix backend test
```
