# Orion External AI Client Integration — Provider Compatibility Matrix

Orion operates strictly as a **Model Context Protocol (MCP) device capability provider** (zero in-app LLM, zero independent chatbot). Conversation history stays inside the user's official AI assistant.

> **Important Honesty Notice**
> - Orion **never** scrapes, impersonates, or reverse-engineers private AI APIs.
> - Orion **never** assumes that consumer mobile apps support custom local MCP connections.
> - Compatibility verified in this repository uses the official `@modelcontextprotocol/sdk` (`StreamableHTTPClientTransport`) and provider-specific OAuth 2.1 + PKCE automated harnesses. **Live vendor cloud connections (OpenAI cloud, Google hosted Gemini Enterprise, Anthropic cloud) have not been executed inside this build container** and require deploying the gateway behind a publicly trusted HTTPS URL.

## Compatibility Summary

| Provider | Official Client Host | Supported Transport | Authentication | Consumer Mobile Direct Custom MCP | Verification Status |
| --- | --- | --- | --- | --- | --- |
| **ChatGPT** (OpenAI) | ChatGPT Web & Desktop (Custom Remote MCP Connector) | Streamable HTTP (preferred), SSE (legacy) | OAuth 2.1 + PKCE S256 (DCR / CIMD / PRM) or Bearer token; **public HTTPS required** | **Not assumed / Unsupported for local setup** — configure on Web/Desktop; mobile visibility depends on account-synced connectors | Protocol-tested via automated harness (`backend/test/providers.integration.test.mjs`) |
| **Gemini** (Google) | Gemini CLI (`@google/gemini-cli`) & Gemini Enterprise MCP Data Store | **Streamable HTTP only** (SSE rejected for Gemini Enterprise) | Bearer token header (CLI) or OAuth 2.1 + publicly trusted TLS (Enterprise) | **Unsupported** — consumer Gemini mobile app has no documented arbitrary custom MCP endpoint | Protocol-tested via automated harness (`backend/test/providers.integration.test.mjs`) |
| **Claude** (Anthropic) | claude.ai, Claude Desktop & Claude Code CLI | Streamable HTTP (preferred), SSE (legacy) | OAuth 2.1 + PKCE S256 (DCR + RFC 9728 discovery) or Bearer token; **public HTTPS required** | **Not directly supported for local/LAN** — register public HTTPS remote connector on Web/Desktop first | Protocol-tested via automated harness (`backend/test/providers.integration.test.mjs`) |
| **Other MCP Clients** | Official `@modelcontextprotocol/sdk`, MCP Inspector, VS Code, Cursor, custom agents | Streamable HTTP (`Mcp-Session-Id`) | OAuth 2.1 + PKCE S256 or Bearer token (HTTPS in prod; loopback allowed locally) | Desktop / CLI / server-side hosts only | **Verified end-to-end** against official MCP SDK (`backend/test/mcp.protocol.test.mjs` & `providers.integration.test.mjs`) |

## Supported MCP Protocol Versions

- `2025-11-25` (negotiated by current `@modelcontextprotocol/sdk`)
- `2025-06-18`
- `2025-03-26`
- `2024-11-05`

Unsupported protocol versions submitted during `initialize` are rejected cleanly with `UNSUPPORTED_MCP_CLIENT`.

## API Endpoints

### Provider Compatibility & Connection Management
- `GET /v1/integrations/providers` — Full Provider Compatibility Registry with endpoint configuration and copy-ready snippets.
- `GET /v1/integrations/config?providerId=<chatgpt|gemini|claude|other_mcp>` — Endpoint metadata, OAuth 2.1 discovery URLs, supported protocol versions, and snippet.
- `POST /v1/integrations/check-client` — Pre-flight check for `providerId`, `surface`, `transport`, and `protocolVersion`. Returns `400` with `UNSUPPORTED_MCP_CLIENT` when incompatible (e.g., consumer mobile surface, `stdio`, legacy SSE on Gemini, or unsupported protocol version).
- `POST /v1/integrations/authorize` — Authenticated endpoint to issue a device-scoped OAuth 2.1 PKCE grant for a validated redirect URI.
- `GET /v1/integrations/sessions?deviceId=...` — Lists active Streamable HTTP MCP sessions and OAuth grants for the authenticated user.
- `DELETE /v1/integrations/sessions/:sessionId` — Immediately terminates a specific MCP client session.
- `POST /v1/integrations/grants/:grantId/revoke` — Revokes a specific OAuth grant and terminates all active MCP sessions under that grant.

### Permission-Aware Tool Discovery
- `GET /v1/mcp/tools` — Publicly returns the 14 implemented tools with full **JSON Schema** (`inputSchema`), permission class, risk tier, and blocked operations.
- `GET /v1/mcp/tools?deviceId=<id>` (with user Bearer token) — Additionally computes live per-tool `availability` (`available`, `missing_permission`, `device_offline`, `paused_or_stopped`, `unknown_device_state`) from the Android device's real `capabilities.report` frame over WSS.
- `GET /v1/devices/:deviceId/capabilities` — Returns the latest real Android runtime permission snapshot reported by the device.

### MCP Resources
- `orion://device/status` — Live read-only device info via `device_get_info`.
- `orion://device/capabilities` — Real runtime permission snapshot & granted OAuth scopes.
- `orion://tools/catalogue` — Authoritative JSON catalogue with JSON schemas and live availability.
- `orion://providers/compatibility` — Authoritative Provider Compatibility Registry.

## Canonical Error Codes

Every MCP tool failure and integration REST failure maps to one of these canonical codes:

| Canonical Code | Typical Raw Codes | HTTP Status | Retryable | Meaning |
| --- | --- | --- | --- | --- |
| `UNSUPPORTED_MCP_CLIENT` | `UNSUPPORTED_PROTOCOL_VERSION`, `UNSUPPORTED_TRANSPORT` | `400` | No | Incompatible transport (e.g., `stdio`, SSE on Gemini), unsupported MCP version, or consumer mobile surface. |
| `AUTHENTICATION_FAILURE` | `INVALID_TOKEN`, `TOKEN_REVOKED`, `TOKEN_EXPIRED`, `UNAUTHORIZED` | `401` | No | Missing, expired, invalid, or revoked Bearer / OAuth 2.1 token. |
| `DEVICE_OFFLINE` | `DEVICE_OFFLINE`, `SOCKET_CLOSED` | `503` | Yes | Paired Android device is not connected to the outbound WSS relay. |
| `PERMISSION_DENIED` | `PERMISSION_MISSING`, `ACCESSIBILITY_REQUIRED`, `DEVICE_REVOKED`, `RATE_LIMITED` | `403` / `429` | No (`429`: Yes) | Missing OAuth scope, missing Android runtime permission, paused/Emergency Stop active, or revoked device. |
| `TOOL_UNAVAILABLE` | `UNKNOWN_TOOL`, `UNSUPPORTED_ON_OS`, `BLOCKED_BY_POLICY` | `404` / `400` | No | Unimplemented tool (e.g., shell execution), policy-blocked operation, or invalid arguments. |
| `EXECUTION_TIMEOUT` | `COMMAND_TIMEOUT`, `HEARTBEAT_TIMEOUT` | `504` | Yes | Paired Android device did not reply within the timeout window. |

## Verification Performed

Run the full backend verification suite:
```bash
npm --prefix backend run typecheck
npm --prefix backend run build
npm --prefix backend test
```

All 4 providers (`chatgpt`, `gemini`, `claude`, `other_mcp`) are tested separately in `backend/test/providers.integration.test.mjs`, covering OAuth 2.1 DCR + PKCE S256, Streamable HTTP session management, JSON Schema + live Android permission reflection, per-session and per-grant revocation, cross-user isolation, and all 6 canonical error classes.
