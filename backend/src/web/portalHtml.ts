export function escapeHtml(input: string): string {
  return input
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;")
    .replaceAll("'", "&#39;");
}

export function renderPortalHtml(baseUrl: string): string {
  const safeBase = escapeHtml(baseUrl);
  return `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>Orion — Android MCP Bridge</title>
  <style>
    :root { color-scheme: dark; }
    * { box-sizing: border-box; }
    body {
      margin: 0; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif;
      background: #08090c; color: #f1f3f7; min-height: 100vh; display: flex; align-items: center; justify-content: center; padding: 24px;
    }
    .panel {
      width: 100%; max-width: 680px; border-radius: 24px; padding: 32px;
      background: linear-gradient(180deg, rgba(255,255,255,0.06), rgba(255,255,255,0.02));
      border: 1px solid rgba(255,255,255,0.12); backdrop-filter: blur(22px);
    }
    h1 { margin: 0 0 8px; font-size: 28px; font-weight: 600; letter-spacing: -0.02em; }
    p { margin: 0 0 20px; color: #a7b0be; line-height: 1.55; }
    .endpoint {
      display: flex; justify-content: space-between; align-items: center; gap: 12px;
      padding: 14px 16px; border-radius: 14px; background: rgba(0,0,0,0.45);
      border: 1px solid rgba(255,255,255,0.10); font-family: ui-monospace, SFMono-Regular, monospace; font-size: 13px;
      word-break: break-all; margin-bottom: 16px;
    }
    .grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(180px, 1fr)); gap: 12px; margin-top: 20px; }
    .card { padding: 14px; border-radius: 14px; border: 1px solid rgba(255,255,255,0.08); background: rgba(255,255,255,0.025); }
    .card strong { display: block; font-size: 13px; margin-bottom: 4px; }
    .card span { color: #96a0b0; font-size: 12px; }
    .badge { display: inline-block; padding: 4px 10px; border-radius: 999px; font-size: 11px; border: 1px solid rgba(255,255,255,0.16); color: #dce2ec; margin-bottom: 14px; }
  </style>
</head>
<body>
  <main class="panel">
    <span class="badge">MCP Device Capability Provider · Zero-LLM</span>
    <h1>Orion Cloud Gateway</h1>
    <p>Expose paired Android device capabilities over Streamable HTTP MCP to officially supported clients (ChatGPT Web/Desktop, Claude remote connectors, Gemini CLI/Enterprise, and MCP SDK clients). Consumer mobile apps without custom MCP support are never assumed compatible.</p>
    <div class="endpoint"><span>${safeBase}/mcp</span></div>
    <div class="grid">
      <div class="card"><strong>OAuth 2.1 Discovery</strong><span>RFC 9728 &amp; RFC 8414 with PKCE S256</span></div>
      <div class="card"><strong>Provider Registry</strong><span>GET /v1/integrations/providers</span></div>
      <div class="card"><strong>Permission-Aware Tools</strong><span>GET /v1/mcp/tools · T2 approvals</span></div>
    </div>
  </main>
</body>
</html>`;
}
