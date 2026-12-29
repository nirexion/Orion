# Orion MCP Endpoint Configuration Guide

External AI clients (ChatGPT, Claude, Gemini, and other MCP-compatible hosts) must communicate with Orion through a **public HTTPS MCP server** — **never** through a phone's local LAN IP or port (`http://192.168.x.x:8765/mcp`).

The public MCP gateway stays **always active** in the cloud. The Orion Android app maintains an encrypted outbound `wss://` bridge connection to it automatically whenever onboarding is complete and Emergency Stop is not engaged.

---

## 1. Architecture Summary

```text
External AI Client (HTTPS Streamable HTTP + OAuth 2.1 PKCE)
   │
   ▼  POST https://<your-public-host>/mcp
Public MCP Gateway (Always-On Cloud Service)
   │  ▲
   │  │  Encrypted Outbound WebSocket (wss://)
   ▼  │  (survives CGNAT & mobile firewalls)
Orion Android App (Auto-connected after onboarding)
```

> **Important protocol note:** This repository currently contains two server modules:
> - **`backend/`** (Node.js/TypeScript Cloud Run MCP backend): exposes `/mcp` (14 tools) and accepts Android devices at `wss://<host>/v1/device/ws` (`command.dispatch` / `command.result`).
> - **`orion-cloud-gateway/`** (Edge WebSocket reverse-bridge): exposes `/mcp` and accepts the current Android `OrionPublicRelayBridge` at `wss://<host>/bridge/connect` (`http_request` / `http_response`).
>
> See [`KNOWN_LIMITATIONS.md`](KNOWN_LIMITATIONS.md) for the exact unification status.

---

## 2. Configure the Public Gateway on Android

1. Complete onboarding (or open **Dashboard → Set Public URL** / **Settings → Public Gateway → Configure**).
2. Enter your deployed public **HTTPS** gateway base URL, e.g.:
   - `https://orion-gateway.your-domain.com`
   - `https://orion-mcp.<account>.workers.dev`
3. *(Optional)* Enter the matching **Gateway Bridge Secret** (`X-Orion-Bridge-Secret`) if your gateway enforces a shared bridge secret.
4. Tap **Save & Connect Public MCP**.
   - Orion saves the URL in encrypted device preferences and automatically connects outbound over `wss://` — no manual "Start Server" button is required.
   - Use **Pause / Resume** on the Dashboard to temporarily hold incoming actions while keeping the public endpoint live, or **Emergency Stop** in Security Center to immediately halt all automation and disconnect.

---

## 3. Endpoints Exposed by the Public MCP Server

| Endpoint | Purpose |
| --- | --- |
| `POST /mcp` | Official MCP Streamable HTTP JSON-RPC endpoint (`initialize`, `tools/list`, `tools/call`) |
| `GET /mcp` | Server-Sent Events stream for MCP session notifications |
| `DELETE /mcp` | Clean MCP session termination |
| `GET /.well-known/oauth-protected-resource` | OAuth 2.1 Protected Resource metadata |
| `GET /.well-known/oauth-authorization-server` | OAuth 2.1 Authorization Server metadata |
| `POST /oauth/register` | RFC 7591 Dynamic Client Registration |
| `GET/POST /oauth/authorize` | PKCE (`S256`) consent & authorization code flow |
| `POST /oauth/token` | Token exchange & refresh token rotation |
| `POST /oauth/revoke` | Immediate token & grant revocation |
| `GET /health` | Liveness check |
| `GET /ready` | Readiness / graceful drain probe (`backend/`) |

---

## 4. Client Configuration Recipes

> **Consumer Mobile App Notice:** Official consumer mobile apps (ChatGPT mobile, Claude mobile, Gemini mobile) do **not** universally support custom remote MCP connectors. Use the documented web/desktop/developer surfaces below.

### Generic Streamable HTTP MCP Client (TypeScript SDK)

```ts
import { Client } from "@modelcontextprotocol/sdk/client/index.js";
import { StreamableHTTPClientTransport } from "@modelcontextprotocol/sdk/client/streamableHttp.js";

const transport = new StreamableHTTPClientTransport(
  new URL("https://<your-public-host>/mcp"),
  {
    requestInit: {
      headers: {
        Authorization: `Bearer ${ACCESS_TOKEN}`,
      },
    },
  }
);

const client = new Client({ name: "my-mcp-client", version: "1.0.0" });
await client.connect(transport);
const tools = await client.listTools();
```

### ChatGPT (Developer / Custom Connector Surface)
1. Use a workspace/surface that supports custom remote MCP connectors over HTTPS.
2. Connector URL: `https://<your-public-host>/mcp`
3. Auth Mode: **OAuth 2.1 (PKCE S256)** or **Bearer Token** (if permitted by the connector).
4. Grant only the minimum required scopes (`device:read`, `device:actions`, `device:ui`, `device:sensitive`).

### Claude (Remote MCP Connector / Claude Desktop)
1. Add a custom remote MCP connector pointing to `https://<your-public-host>/mcp`.
2. Authenticate using OAuth 2.1 (`/.well-known/oauth-protected-resource` auto-discovery).
3. Approve sensitive (`T2`) actions manually on the phone when prompted.

### Gemini (MCP-Compatible Hosts / ADK / CLI)
1. Configure the Streamable HTTP transport URL: `https://<your-public-host>/mcp`.
2. Supply the issued OAuth 2.1 Bearer token in the `Authorization: Bearer <token>` header.
3. Verify `tools/list` reflects live Android permission state (e.g., UI interaction tools reflect Accessibility status).

---

## 5. Verifying Connectivity & Error Codes

- **401 Unauthorized**: Missing, invalid, revoked, or expired Bearer/OAuth token.
- **403 Forbidden**: Cross-user session hijack attempt or unauthorized origin.
- **429 Too Many Requests**: Rate limit reached (check `Retry-After` header).
- **504 / `COMMAND_TIMEOUT`**: Android device did not respond within the timeout window.
- **`DEVICE_OFFLINE`**: Android outbound WebSocket is disconnected (screen sleep, airplane mode, or Emergency Stop).
- **`PERMISSION_DENIED`**: Required Android OS permission is off, tool is revoked in Security Center, or master automation switch is disabled.
