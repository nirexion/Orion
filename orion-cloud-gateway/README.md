# ORION Public Cloud Gateway & Live Website

Exposes your Android phone's **ORION MCP Server** on a real, globally reachable **HTTPS Website URL** (`https://<your-domain>/`) and **MCP Endpoint** (`https://<your-domain>/mcp`) — no Wi-Fi port forwarding or local-only IP required.

## Endpoints Exposed Automatically

- **Live Website & Interactive MCP Web Console**: `https://<your-domain>/`
- **MCP Streamable HTTP (ChatGPT / Claude / Gemini / SPIKE)**: `https://<your-domain>/mcp`
- **OAuth 2.1 Protected Resource Metadata (RFC 9728)**: `https://<your-domain>/.well-known/oauth-protected-resource`
- **OAuth 2.1 Authorization Server Discovery (RFC 8414)**: `https://<your-domain>/.well-known/oauth-authorization-server`
- **Health Check**: `https://<your-domain>/health`
- **Android Encrypted Outbound Bridge**: `wss://<your-domain>/bridge/connect`

## Option 1 — Cloudflare Workers (Free Instant Public HTTPS URL)

```bash
cd orion-cloud-gateway/cloudflare
npx wrangler login
npx wrangler secret put ORION_BRIDGE_SECRET
npx wrangler deploy
```

Copy the resulting `https://orion-mcp-gateway.<your-subdomain>.workers.dev` URL (or attach your custom domain such as `https://orion.open` in `wrangler.toml`) into the **ORION Android app -> Public Website & MCP URL**, enter the same **Bridge Secret**, and tap **Connect Public URL**.

## Option 2 — Google Cloud Run / Docker / VPS (`node` server)

```bash
cd orion-cloud-gateway/node
gcloud run deploy orion-mcp-gateway \
  --source . \
  --region asia-southeast1 \
  --allow-unauthenticated \
  --set-env-vars ORION_BRIDGE_SECRET="replace-with-your-secret"
```

Or run directly with Node.js 20+:

```bash
ORION_BRIDGE_SECRET="replace-with-your-secret" PORT=8080 node server.mjs
```
