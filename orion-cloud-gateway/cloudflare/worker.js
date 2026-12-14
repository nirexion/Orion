/**
 * ORION Public Cloud Edge Gateway + Live Website (Cloudflare Workers + Durable Objects)
 *
 * Exposes an Android device running ORION as a real, globally reachable HTTPS website & MCP 2025-06-18 server:
 *   - Website Portal:             https://<your-worker-or-domain>/
 *   - ChatGPT/Claude/Gemini MCP:  https://<your-worker-or-domain>/mcp
 *   - OAuth 2.1 Discovery:        https://<your-worker-or-domain>/.well-known/oauth-protected-resource
 *   - OAuth 2.1 Auth Server:      https://<your-worker-or-domain>/.well-known/oauth-authorization-server
 *   - Android Outbound Bridge:    wss://<your-worker-or-domain>/bridge/connect
 *
 * Security:
 *   - Set secret via: `npx wrangler secret put ORION_BRIDGE_SECRET`
 *   - Never hardcode secrets. Constant-time comparison protects bridge registration.
 *   - All /mcp calls are still authenticated on the Android device (OAuth 2.1 or Bearer token).
 */

const MAX_BODY_BYTES = 256 * 1024;
const FORWARD_TIMEOUT_MS = 28_000;
const HOP_BY_HOP_HEADERS = new Set([
  "connection",
  "keep-alive",
  "proxy-authenticate",
  "proxy-authorization",
  "te",
  "trailers",
  "transfer-encoding",
  "upgrade",
]);

function constantTimeEqual(a, b) {
  if (typeof a !== "string" || typeof b !== "string") return false;
  const enc = new TextEncoder();
  const ba = enc.encode(a);
  const bb = enc.encode(b);
  if (ba.length !== bb.length) return false;
  let diff = 0;
  for (let i = 0; i < ba.length; i++) {
    diff |= ba[i] ^ bb[i];
  }
  return diff === 0;
}

function escapeHtml(raw) {
  return String(raw || "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;");
}

function buildOfflineWebsiteHtml(origin, deviceSlug) {
  const safeOrigin = escapeHtml(origin);
  const safeSlug = escapeHtml(deviceSlug || "orion");
  return `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>ORION — Public Android MCP Gateway</title>
  <style>
    :root { --bg:#070b14; --card:#0f172a; --border:rgba(148,163,184,0.22); --text:#f1f5f9; --muted:#94a3b8; --cyan:#38bdf8; --warn:#fbbf24; }
    * { box-sizing:border-box; }
    body { margin:0; font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif; background:var(--bg); color:var(--text); min-height:100vh; display:flex; align-items:center; justify-content:center; padding:24px; }
    .card { width:100%; max-width:680px; background:var(--card); border:1px solid var(--border); border-radius:20px; padding:26px; box-shadow:0 24px 64px rgba(0,0,0,0.48); }
    .row { display:flex; align-items:center; justify-content:space-between; gap:12px; flex-wrap:wrap; }
    h1 { margin:0; font-size:22px; letter-spacing:0.04em; }
    .badge { font-size:11px; font-weight:700; padding:6px 12px; border-radius:999px; background:rgba(251,191,36,0.14); color:var(--warn); border:1px solid rgba(251,191,36,0.45); }
    p { color:var(--muted); font-size:14px; line-height:1.6; }
    .box { background:#070b14; border:1px solid var(--border); border-radius:12px; padding:12px 14px; font-family:ui-monospace,SFMono-Regular,Menlo,monospace; font-size:13px; color:var(--cyan); margin:10px 0; word-break:break-all; }
    .label { font-size:11px; color:var(--muted); text-transform:uppercase; letter-spacing:0.06em; margin-top:14px; }
  </style>
</head>
<body>
  <main class="card">
    <div class="row">
      <h1>ORION ANDROID MCP GATEWAY</h1>
      <span class="badge">ANDROID DEVICE OFFLINE</span>
    </div>
    <p>
      This public HTTPS gateway is online and waiting for your Android phone (<strong>${safeSlug}</strong>)
      to connect its encrypted outbound bridge. Open the <strong>ORION</strong> Android app, enter this URL under
      <strong>Public Cloud Website &amp; MCP URL</strong>, and tap <strong>Start MCP Server</strong>.
    </p>
    <div class="label">Public Website URL</div>
    <div class="box">${safeOrigin}/</div>
    <div class="label">Public MCP Endpoint (ChatGPT / Claude / Gemini / SPIKE)</div>
    <div class="box">${safeOrigin}/mcp</div>
    <div class="label">OAuth 2.1 Discovery Metadata</div>
    <div class="box">${safeOrigin}/.well-known/oauth-protected-resource</div>
    <div class="label">Gateway Health</div>
    <div class="box">${safeOrigin}/health</div>
  </main>
</body>
</html>`;
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname.includes("..")) {
      return new Response(JSON.stringify({ error: "Invalid path" }), {
        status: 400,
        headers: { "Content-Type": "application/json; charset=utf-8" },
      });
    }
    const id = env.ORION_BRIDGE.idFromName("primary-orion-device");
    const stub = env.ORION_BRIDGE.get(id);
    return stub.fetch(request);
  },
};

export class OrionDeviceBridgeDO {
  constructor(state, env) {
    this.state = state;
    this.env = env;
    this.deviceSocket = null;
    this.deviceInfo = { deviceSlug: "orion", connectedAt: null, serverVersion: "" };
    this.pending = new Map();
  }

  async fetch(request) {
    const url = new URL(request.url);
    const origin = `${url.protocol}//${url.host}`;

    // 1. Android outbound persistent WebSocket bridge endpoint
    if (url.pathname === "/bridge/connect") {
      if ((request.headers.get("Upgrade") || "").toLowerCase() !== "websocket") {
        return new Response(JSON.stringify({ error: "WebSocket upgrade required" }), {
          status: 426,
          headers: { "Content-Type": "application/json; charset=utf-8" },
        });
      }

      const configuredSecret = (this.env.ORION_BRIDGE_SECRET || "").trim();
      if (configuredSecret.length > 0) {
        const suppliedSecret = (request.headers.get("X-Orion-Bridge-Secret") || "").trim();
        if (!constantTimeEqual(suppliedSecret, configuredSecret)) {
          return new Response(JSON.stringify({ error: "Unauthorized bridge secret" }), {
            status: 401,
            headers: { "Content-Type": "application/json; charset=utf-8" },
          });
        }
      }

      const pair = new WebSocketPair();
      const client = pair[0];
      const server = pair[1];
      server.accept();

      if (this.deviceSocket) {
        try {
          this.deviceSocket.close(1000, "Superseded by newer ORION Android connection");
        } catch (_) {}
      }

      this.deviceSocket = server;
      this.deviceInfo = {
        deviceSlug: url.searchParams.get("device") || request.headers.get("X-Orion-Device-Slug") || "orion",
        connectedAt: new Date().toISOString(),
        serverVersion: request.headers.get("X-Orion-Server-Version") || "2.1.0",
      };

      server.addEventListener("message", (event) => {
        this.handleDeviceFrame(typeof event.data === "string" ? event.data : "");
      });

      const cleanup = () => {
        if (this.deviceSocket === server) {
          this.deviceSocket = null;
          for (const [reqId, entry] of this.pending.entries()) {
            clearTimeout(entry.timer);
            entry.reject(new Error("Android device disconnected"));
            this.pending.delete(reqId);
          }
        }
      };

      server.addEventListener("close", cleanup);
      server.addEventListener("error", cleanup);

      return new Response(null, { status: 101, webSocket: client });
    }

    // 2. If Android phone is offline, serve clean gateway status or offline website
    if (!this.deviceSocket || this.deviceSocket.readyState !== 1) {
      if (request.method === "GET" && (url.pathname === "/" || url.pathname === "/index.html" || url.pathname === "/portal")) {
        return new Response(buildOfflineWebsiteHtml(origin, this.deviceInfo.deviceSlug), {
          status: 200,
          headers: {
            "Content-Type": "text/html; charset=utf-8",
            "Content-Security-Policy": "default-src 'self'; style-src 'unsafe-inline'; frame-ancestors 'none'",
            "X-Content-Type-Options": "nosniff",
            "Referrer-Policy": "no-referrer",
            "Cache-Control": "no-store",
          },
        });
      }
      if (request.method === "GET" && url.pathname === "/health") {
        return new Response(
          JSON.stringify({
            status: "gateway_online",
            deviceConnected: false,
            website: `${origin}/`,
            mcpEndpoint: `${origin}/mcp`,
            message: "Public gateway is live. Connect your ORION Android app to activate MCP endpoints.",
          }),
          { status: 200, headers: { "Content-Type": "application/json; charset=utf-8" } }
        );
      }
      return new Response(
        JSON.stringify({
          jsonrpc: "2.0",
          error: {
            code: -32053,
            message: "ORION Android device is currently offline. Start ORION MCP Server and enable Public Cloud Bridge on your phone.",
          },
        }),
        { status: 503, headers: { "Content-Type": "application/json; charset=utf-8" } }
      );
    }

    // 3. Forward public HTTPS request directly to the connected Android device over WebSocket
    const rawBody =
      request.method === "GET" || request.method === "HEAD" || request.method === "OPTIONS"
        ? ""
        : await request.text();

    if (new TextEncoder().encode(rawBody).length > MAX_BODY_BYTES) {
      return new Response(
        JSON.stringify({ jsonrpc: "2.0", error: { code: -32013, message: "Request body exceeds 256 KB limit." } }),
        { status: 413, headers: { "Content-Type": "application/json; charset=utf-8" } }
      );
    }

    const headersObj = {};
    for (const [k, v] of request.headers.entries()) {
      const lower = k.toLowerCase();
      if (!HOP_BY_HOP_HEADERS.has(lower)) {
        headersObj[lower] = v;
      }
    }
    headersObj["x-forwarded-proto"] = url.protocol.replace(":", "");
    headersObj["x-forwarded-host"] = url.host;

    const queryObj = {};
    for (const [k, v] of url.searchParams.entries()) {
      queryObj[k] = v;
    }

    const requestId = crypto.randomUUID();
    const responsePromise = new Promise((resolve, reject) => {
      const timer = setTimeout(() => {
        this.pending.delete(requestId);
        reject(new Error("Timed out waiting for ORION Android device response"));
      }, FORWARD_TIMEOUT_MS);
      this.pending.set(requestId, { resolve, reject, timer });
    });

    try {
      this.deviceSocket.send(
        JSON.stringify({
          type: "http_request",
          requestId,
          method: request.method.toUpperCase(),
          path: url.pathname,
          query: queryObj,
          headers: headersObj,
          body: rawBody,
        })
      );
    } catch (err) {
      const entry = this.pending.get(requestId);
      if (entry) {
        clearTimeout(entry.timer);
        this.pending.delete(requestId);
      }
      return new Response(
        JSON.stringify({ jsonrpc: "2.0", error: { code: -32052, message: "Failed forwarding request to Android device." } }),
        { status: 502, headers: { "Content-Type": "application/json; charset=utf-8" } }
      );
    }

    try {
      const reply = await responsePromise;
      const outHeaders = new Headers();
      if (reply.headers && typeof reply.headers === "object") {
        for (const [k, v] of Object.entries(reply.headers)) {
          if (!HOP_BY_HOP_HEADERS.has(k.toLowerCase()) && typeof v === "string") {
            outHeaders.set(k, v);
          }
        }
      }
      if (!outHeaders.has("Content-Type") && reply.contentType) {
        outHeaders.set("Content-Type", reply.contentType);
      }
      outHeaders.set("X-Orion-Public-Gateway", "cloudflare-edge");
      const status = Number(reply.statusCode) || 200;
      const bodyPayload = status === 204 || request.method === "HEAD" ? null : String(reply.body ?? "");
      return new Response(bodyPayload, { status, headers: outHeaders });
    } catch (err) {
      return new Response(
        JSON.stringify({ jsonrpc: "2.0", error: { code: -32054, message: String(err.message || "Gateway timeout") } }),
        { status: 504, headers: { "Content-Type": "application/json; charset=utf-8" } }
      );
    }
  }

  handleDeviceFrame(raw) {
    if (!raw) return;
    let msg;
    try {
      msg = JSON.parse(raw);
    } catch (_) {
      return;
    }
    if (msg.type === "device_hello") {
      this.deviceInfo = {
        ...this.deviceInfo,
        deviceSlug: msg.deviceSlug || this.deviceInfo.deviceSlug,
        serverVersion: msg.serverVersion || this.deviceInfo.serverVersion,
      };
      return;
    }
    if (msg.type === "http_response" && msg.requestId) {
      const entry = this.pending.get(msg.requestId);
      if (entry) {
        clearTimeout(entry.timer);
        this.pending.delete(msg.requestId);
        entry.resolve(msg);
      }
    }
  }
}
