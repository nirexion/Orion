# ORION Public Cloud Gateway & Live Website

Exposes your Android phone's **ORION MCP Server** on a real, globally reachable **HTTPS Website URL** (`https://<your-domain>/`) and **MCP Endpoint** (`https://<your-domain>/mcp`) — no Wi-Fi port forwarding or local-only IP required.

## Endpoints Exposed Automatically

- **Live Website & Interactive MCP Web Console**: `https://<your-domain>/`
- **MCP Streamable HTTP (ChatGPT / Claude / Gemini / SPIKE)**: `https://<your-domain>/mcp`
- **OAuth 2.1 Protected Resource Metadata (RFC 9728)**: `https://<your-domain>/.well-known/oauth-protected-resource`
- **OAuth 2.1 Authorization Server Discovery (RFC 8414)**: `https://<your-domain>/.well-known/oauth-authorization-server`
- **Health Check**: `https://<your-domain>/health`
- **Android Encrypted Outbound Bridge**: `wss://<your-domain>/bridge/connect`

## Option 1 — Cloudflare Workers (`https://orion.nirexion.dev`)

`cloudflare/wrangler.toml` is pre-configured to bind `orion.nirexion.dev` as a Custom Domain route. Ensure the `nirexion.dev` DNS zone is active on your Cloudflare account, then deploy:

```bash
cd orion-cloud-gateway/cloudflare
npx wrangler login
npx wrangler secret put ORION_BRIDGE_SECRET
npx wrangler deploy
```

Once deployed, open **`https://orion.nirexion.dev/`** and paste that URL plus the same **Bridge Secret** into **Orion Bridge Android -> Connections -> Public URL**.

You can also deploy automatically on push to `main` via `.github/workflows/deploy-cloud-gateway.yml` by setting `CLOUDFLARE_API_TOKEN`, `CLOUDFLARE_ACCOUNT_ID`, and `ORION_BRIDGE_SECRET` in GitHub repository secrets.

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
