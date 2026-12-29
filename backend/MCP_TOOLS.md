# Orion MCP Server — Tool Catalogue & Protocol Guide

The Orion MCP Server (`orion-android-mcp` v1.1.0) is built on the official **Model Context Protocol SDK** (`@modelcontextprotocol/sdk` v1.32.3) using the **Streamable HTTP** remote transport (`POST`/`GET`/`DELETE /mcp`).

## Verified Transport & Compatibility

- **Transport**: Streamable HTTP (`Mcp-Session-Id` stateful sessions with per-user, per-device, and per-grant ownership binding).
- **Verified Client**: Tested end-to-end against the official `@modelcontextprotocol/sdk` `Client` + `StreamableHTTPClientTransport` (`backend/test/mcp.protocol.test.mjs`).
- **External AI Clients**: Compatibility with third-party hosted clients (such as ChatGPT, Claude, or Gemini) depends on each client's OAuth 2.1 + Streamable HTTP configuration and has **not** been tested live in this environment.

## Command Flow

1. External MCP client connects to `POST /mcp` with `Authorization: Bearer <mcp_access>` (issued via OAuth 2.1 + PKCE S256).
2. Server validates the Bearer token, device revocation status, and `Mcp-Session-Id` ownership.
3. Client calls `tools/list` to discover the **14 implemented Orion tools**.
4. Client invokes `tools/call` with JSON arguments.
5. `McpServer` validates arguments with strict Zod schemas (unknown keys rejected).
6. `CommandRouter` enforces rate limits, OAuth scope, replay protection, and permission tier:
   - `read_only` (`T0`) and `normal` (`T1`) dispatch over `DeviceRelay` to the paired outbound Android WSS connection.
   - `confirm_required` (`T2`) enqueues an explicit one-tap human confirmation on Android and returns `status: "awaiting_approval"` with `action_id`.
   - `blocked` operations are never exposed and fail immediately if attempted.
7. Android executes via `DeviceCommandManager` and returns the real result.
8. MCP server returns a structured response in both `structuredContent` and JSON `content[0].text`.

## Structured Result Envelope

```json
{
  "ok": true,
  "tool": "device_get_battery",
  "command_id": "cmd_...",
  "permission_class": "read_only",
  "risk_tier": "T0",
  "status": "completed",
  "data": { "battery_percent": 91, "is_charging": false },
  "error": null
}
```

`status` values: `"completed"` | `"awaiting_approval"` | `"failed"` | `"blocked"` | `"timeout"`.

## Permission Model

| Class | Risk Tier | Behavior |
| --- | --- | --- |
| `read_only` | `T0` | Executes on the paired device when scope is granted; no side effects. |
| `normal` | `T1` | Executes standard non-destructive actions when scope is granted. |
| `confirm_required` | `T2` | Never auto-executes; pauses for explicit user approval on Android. |
| `blocked` | — | Never exposed in `tools/list`; permanently disallowed by policy. |

## Implemented MCP Tools (14)

| Tool | Permission Class | Scope | Android Engine Mapping | Key Restrictions |
| --- | --- | --- | --- | --- |
| `device_get_info` | `read_only` (`T0`) | `device:read` | `device.get_status` | Android version, SDK, model, ABIs, RAM, storage. |
| `device_get_battery` | `read_only` (`T0`) | `device:read` | `device.get_battery_status` | Real battery telemetry only. |
| `device_get_network_status` | `read_only` (`T0`) | `device:read` | `device.get_network_status` | Active transport, validated & metered flags. |
| `device_list_apps` | `read_only` (`T0`) | `device:read` | `app.list_launchable` | Scoped to manifest `<queries>` (Android 11+ / API 30+). |
| `device_launch_app` | `normal` (`T1`) | `device:actions` | `app.launch` | Denylisted apps (Orion, banking, wallet, authenticators, password managers) blocked. |
| `device_get_screen` | `read_only` (`T0`) | `device:ui` | `screen.capture_info` | No silent recording; password/MFA windows suppressed. |
| `device_tap` | `confirm_required` (`T2`) | `device:sensitive` | `screen.tap` | Always requires user approval; requires `text`, `resource_id`, or `(x, y)`. |
| `device_scroll` | `normal` (`T1`) | `device:ui` | `screen.scroll` | Requires user-enabled AccessibilityService. |
| `device_type_text` | `confirm_required` (`T2`) | `device:sensitive` | `screen.enter_text` | Always requires user approval; password/PIN fields hard-blocked. |
| `device_press_navigation` | `normal` (`T1`) | `device:ui` | `screen.press_navigation` | `screenshot` requires Android 9 (API 28+). |
| `device_list_files` | `read_only` (`T0`) | `device:read` | `file.list` | App sandbox or granted SAF URI only; blocks `..`. |
| `device_read_file` | `read_only` (`T0`) | `device:read` | `file.read` | Max 256 KB UTF-8; blocks `..` and ungranted URIs. |
| `device_create_file` | `normal` (`T1`) | `device:actions` | `file.create` | Max 512 KB; sandbox or writable SAF URI only. |
| `device_open_settings` | `normal` (`T1`) | `device:actions` | `system.open_settings` | Allowlisted Android Settings pages only. |

## Blocked Operations (Never Exposed)

- Arbitrary remote shell / ADB execution
- Silent or background screen recording
- Reading or typing into password, PIN, or biometric fields
- Direct SMS sending or automatic phone call placement
- Broad storage scanning (`READ_EXTERNAL_STORAGE` / `MANAGE_EXTERNAL_STORAGE`)
- Silent app installation, uninstallation, or hidden settings mutation
- Automating Orion's own approval UI, banking, wallet, or authenticator apps

## MCP Resources

- `orion://device/status` — Live read-only snapshot via `device_get_info`.
- `orion://tools/catalogue` — Authoritative JSON catalogue of the 14 tools and blocked operations.
- REST inspection endpoint: `GET /v1/mcp/tools`.
