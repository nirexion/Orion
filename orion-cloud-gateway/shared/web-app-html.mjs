/**
 * ORION Web App UI — Full Browser Version of Project ORION with MCP Registration Hub,
 * Live MCP Tool Console, 6-Point OAuth 2.1 Compliance Runner, and Android Bridge Pairing.
 */

import { escapeHtml, MCP_PROTOCOL_VERSION, SERVER_VERSION } from "./mcp-edge-core.mjs";

export function buildOrionWebAppHtml({ origin, deviceConnected, deviceInfo, registeredClientsCount, authProtected }) {
  const safeOrigin = escapeHtml(origin);
  const safeSlug = escapeHtml(deviceInfo?.deviceSlug || "orion");
  const safeVersion = escapeHtml(SERVER_VERSION);
  const safeProtocol = escapeHtml(MCP_PROTOCOL_VERSION);
  const modeLabel = deviceConnected ? "ANDROID BRIDGE LIVE" : "WEB CLOUD MODE";
  const modeClass = deviceConnected ? "badge-live" : "badge-cloud";

  return `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover" />
  <title>ORION Web — MCP Registration &amp; Bridge Workspace</title>
  <style>
    :root {
      --bg: #050811;
      --surface: #0b1220;
      --surface-2: #111b2e;
      --border: rgba(148, 163, 184, 0.18);
      --border-strong: rgba(56, 189, 248, 0.35);
      --text: #f1f5f9;
      --muted: #94a3b8;
      --cyan: #38bdf8;
      --indigo: #818cf8;
      --emerald: #34d399;
      --amber: #fbbf24;
      --rose: #fb7185;
      --radius: 16px;
    }
    * { box-sizing: border-box; }
    body {
      margin: 0;
      background: radial-gradient(circle at 12% 8%, rgba(56,189,248,0.12), transparent 36%),
                  radial-gradient(circle at 88% 12%, rgba(99,102,241,0.14), transparent 38%),
                  var(--bg);
      color: var(--text);
      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Inter, sans-serif;
      min-height: 100vh;
      line-height: 1.5;
    }
    .shell { max-width: 1060px; margin: 0 auto; padding: 18px 16px 64px; }
    .topbar {
      display: flex; align-items: center; justify-content: space-between; gap: 14px; flex-wrap: wrap;
      background: rgba(11, 18, 32, 0.88); backdrop-filter: blur(12px);
      border: 1px solid var(--border); border-radius: 20px; padding: 16px 20px; margin-bottom: 16px;
    }
    .brand { display: flex; align-items: center; gap: 12px; }
    .orb {
      width: 42px; height: 42px; border-radius: 50%;
      background: radial-gradient(circle at 30% 30%, #38bdf8, #4f46e5 65%, #0f172a);
      box-shadow: 0 0 24px rgba(56, 189, 248, 0.45);
      display: flex; align-items: center; justify-content: center; font-weight: 800; font-size: 13px; letter-spacing: .06em;
    }
    .brand h1 { margin: 0; font-size: 18px; letter-spacing: .04em; }
    .brand small { display: block; color: var(--muted); font-size: 12px; }
    .badges { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
    .badge {
      font-size: 11px; font-weight: 700; letter-spacing: .05em; padding: 6px 11px;
      border-radius: 999px; border: 1px solid transparent;
    }
    .badge-live { background: rgba(52,211,153,0.14); color: var(--emerald); border-color: rgba(52,211,153,0.42); }
    .badge-cloud { background: rgba(56,189,248,0.14); color: var(--cyan); border-color: rgba(56,189,248,0.42); }
    .badge-proto { background: rgba(129,140,248,0.14); color: var(--indigo); border-color: rgba(129,140,248,0.35); }

    .endpoint-strip {
      display: grid; grid-template-columns: repeat(auto-fit, minmax(260px, 1fr)); gap: 12px; margin-bottom: 16px;
    }
    .mini-card {
      background: var(--surface); border: 1px solid var(--border); border-radius: var(--radius); padding: 14px 16px;
    }
    .mini-label { font-size: 11px; text-transform: uppercase; letter-spacing: .07em; color: var(--muted); margin-bottom: 6px; font-weight: 700; }
    .url-row { display: flex; align-items: center; gap: 8px; }
    .mono-box {
      flex: 1; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
      font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace; font-size: 12.5px; color: var(--cyan);
      background: #060a14; border: 1px solid var(--border); border-radius: 10px; padding: 8px 10px;
    }

    .auth-bar {
      display: flex; align-items: center; gap: 10px; flex-wrap: wrap;
      background: linear-gradient(135deg, rgba(14, 165, 233, 0.08), rgba(99, 102, 241, 0.08));
      border: 1px solid var(--border-strong); border-radius: var(--radius); padding: 12px 16px; margin-bottom: 16px;
    }
    .auth-bar label { font-size: 12px; font-weight: 700; color: var(--cyan); white-space: nowrap; }
    .auth-bar input { flex: 1; min-width: 200px; }

    .tabs {
      display: flex; gap: 8px; flex-wrap: wrap; margin-bottom: 16px;
      border-bottom: 1px solid var(--border); padding-bottom: 12px;
    }
    .tab-btn {
      background: var(--surface); color: var(--muted); border: 1px solid var(--border);
      padding: 10px 15px; border-radius: 12px; font-weight: 700; font-size: 13px; cursor: pointer;
      min-height: 44px; transition: all .15s ease;
    }
    .tab-btn.active {
      background: linear-gradient(135deg, rgba(2,132,199,0.28), rgba(99,102,241,0.28));
      color: var(--text); border-color: var(--cyan);
    }

    .panel { display: none; }
    .panel.active { display: block; }
    .grid-2 { display: grid; grid-template-columns: repeat(auto-fit, minmax(310px, 1fr)); gap: 16px; }
    .card {
      background: var(--surface); border: 1px solid var(--border); border-radius: 18px; padding: 20px;
      margin-bottom: 16px;
    }
    .card h2 { margin: 0 0 6px; font-size: 17px; }
    .card p.sub { margin: 0 0 16px; color: var(--muted); font-size: 13px; }

    .chips { display: flex; gap: 8px; flex-wrap: wrap; margin-bottom: 14px; }
    .chip {
      background: var(--surface-2); color: #cbd5e1; border: 1px solid var(--border);
      padding: 7px 12px; border-radius: 999px; font-size: 12px; font-weight: 600; cursor: pointer;
    }
    .chip:hover, .chip.selected { border-color: var(--cyan); color: var(--cyan); background: rgba(56,189,248,0.12); }

    .field { margin-bottom: 13px; }
    .field label { display: block; font-size: 12px; font-weight: 600; color: var(--muted); margin-bottom: 5px; }
    input, textarea, select {
      width: 100%; background: #060a14; color: var(--text); border: 1px solid var(--border);
      border-radius: 11px; padding: 10px 12px; font-size: 13.5px; font-family: inherit;
    }
    textarea { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; min-height: 78px; resize: vertical; }
    input:focus, textarea:focus, select:focus { outline: none; border-color: var(--cyan); }

    .btn {
      display: inline-flex; align-items: center; justify-content: center; gap: 6px;
      background: linear-gradient(135deg, #0284c7, #6366f1); color: #fff; border: none;
      border-radius: 11px; padding: 10px 16px; font-size: 13px; font-weight: 700; cursor: pointer; min-height: 42px;
    }
    .btn-secondary { background: var(--surface-2); color: var(--text); border: 1px solid var(--border); }
    .btn-danger { background: rgba(251,113,133,0.15); color: var(--rose); border: 1px solid rgba(251,113,133,0.4); }
    .btn-sm { padding: 7px 11px; font-size: 12px; min-height: 36px; border-radius: 9px; }
    .row-actions { display: flex; gap: 8px; flex-wrap: wrap; align-items: center; }

    pre.code {
      background: #060a14; border: 1px solid var(--border); border-radius: 12px;
      padding: 13px; font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: 12px;
      color: #cbd5e1; overflow-x: auto; white-space: pre-wrap; word-break: break-word; margin: 10px 0 0;
    }
    .client-item {
      background: #060a14; border: 1px solid var(--border); border-radius: 14px; padding: 14px; margin-bottom: 10px;
    }
    .client-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 10px; flex-wrap: wrap; }
    .client-title { font-weight: 700; font-size: 14.5px; color: var(--text); }
    .client-id { font-family: ui-monospace, monospace; font-size: 12px; color: var(--cyan); word-break: break-all; }
    .client-meta { font-size: 12px; color: var(--muted); margin-top: 6px; word-break: break-all; }

    .check-row {
      display: flex; justify-content: space-between; align-items: center; gap: 12px;
      padding: 10px 12px; background: #060a14; border: 1px solid var(--border); border-radius: 11px; margin-bottom: 8px;
      font-size: 13px;
    }
    .pass { color: var(--emerald); font-weight: 700; }
    .fail { color: var(--rose); font-weight: 700; }
    .toast {
      position: fixed; bottom: 20px; right: 20px; z-index: 99;
      background: #0f172a; border: 1px solid var(--cyan); color: var(--text);
      padding: 11px 16px; border-radius: 12px; font-size: 13px; font-weight: 600;
      box-shadow: 0 14px 40px rgba(0,0,0,0.55); display: none;
    }
  </style>
</head>
<body>
  <div class="shell">
    <header class="topbar">
      <div class="brand">
        <div class="orb">ORION</div>
        <div>
          <h1>ORION WEB &amp; MCP HUB</h1>
          <small>Public Web Workspace • RFC 7591 MCP Registration • Android Device Bridge</small>
        </div>
      </div>
      <div class="badges">
        <span id="modeBadge" class="badge ${modeClass}">${modeLabel}</span>
        <span class="badge badge-proto">MCP ${safeProtocol}</span>
        <span class="badge badge-cloud">v${safeVersion}</span>
      </div>
    </header>

    <section class="endpoint-strip">
      <div class="mini-card">
        <div class="mini-label">Live MCP Server URL (Claude / ChatGPT / Gemini)</div>
        <div class="url-row">
          <div id="mcpUrlText" class="mono-box">${safeOrigin}/mcp</div>
          <button class="btn btn-secondary btn-sm" type="button" data-copy="${safeOrigin}/mcp">Copy</button>
        </div>
      </div>
      <div class="mini-card">
        <div class="mini-label">RFC 7591 Registration Endpoint</div>
        <div class="url-row">
          <div class="mono-box">${safeOrigin}/oauth/register</div>
          <button class="btn btn-secondary btn-sm" type="button" data-copy="${safeOrigin}/oauth/register">Copy</button>
        </div>
      </div>
      <div class="mini-card">
        <div class="mini-label">OAuth 2.1 Discovery Metadata</div>
        <div class="url-row">
          <div class="mono-box">${safeOrigin}/.well-known/oauth-protected-resource</div>
          <button class="btn btn-secondary btn-sm" type="button" data-copy="${safeOrigin}/.well-known/oauth-protected-resource">Copy</button>
        </div>
      </div>
    </section>

    <section class="auth-bar">
      <label for="secretInput">ORION Access Secret (Memory-Only)</label>
      <input id="secretInput" type="password" autocomplete="off" placeholder="${authProtected ? "Enter ORION_BRIDGE_SECRET to manage clients & run live MCP tools" : "Optional (gateway secret not set — open dev mode)"}" />
      <button id="unlockBtn" class="btn btn-sm" type="button">Unlock &amp; Sync</button>
    </section>

    <nav class="tabs" role="tablist">
      <button class="tab-btn active" type="button" data-tab="register">MCP Registration</button>
      <button class="tab-btn" type="button" data-tab="console">Live MCP Console</button>
      <button class="tab-btn" type="button" data-tab="verify">OAuth &amp; Verification</button>
      <button class="tab-btn" type="button" data-tab="android">Android Bridge (${safeSlug})</button>
    </nav>

    <!-- TAB 1: MCP REGISTRATION -->
    <section id="tab-register" class="panel active">
      <div class="grid-2">
        <div class="card">
          <h2>Register New MCP Client</h2>
          <p class="sub">Register Claude, ChatGPT, Gemini, Cursor, or any custom AI agent via RFC 7591 + OAuth 2.1 PKCE.</p>

          <div class="chips" id="presetChips">
            <button type="button" class="chip selected" data-preset="claude">Claude</button>
            <button type="button" class="chip" data-preset="chatgpt">ChatGPT</button>
            <button type="button" class="chip" data-preset="gemini">Gemini</button>
            <button type="button" class="chip" data-preset="cursor">Cursor / Local</button>
            <button type="button" class="chip" data-preset="custom">Custom HTTPS</button>
          </div>

          <form id="registerForm">
            <div class="field">
              <label for="clientName">Client Name</label>
              <input id="clientName" value="Claude ORION Connector" required maxlength="80" />
            </div>
            <div class="field">
              <label for="redirectUris">Redirect URIs (one per line)</label>
              <textarea id="redirectUris" required>https://claude.ai/api/mcp/auth_callback
https://claude.com/api/mcp/auth_callback</textarea>
            </div>
            <div class="field">
              <label for="clientScope">Scopes</label>
              <input id="clientScope" value="mcp:tools mcp:read orion:android" />
            </div>
            <div class="field">
              <label for="authMethod">Token Auth Method</label>
              <select id="authMethod">
                <option value="none">PKCE S256 Public Client (Recommended for Claude &amp; ChatGPT)</option>
                <option value="client_secret_post">Confidential Client (Issues client_secret)</option>
              </select>
            </div>
            <div class="row-actions">
              <button class="btn" type="submit">Register MCP Client</button>
            </div>
          </form>

          <div id="regResultWrap" style="display:none;margin-top:16px">
            <div class="mini-label">Registered Client Credentials &amp; Config</div>
            <pre id="regResultJson" class="code"></pre>
            <div class="row-actions" style="margin-top:10px">
              <button id="copyConfigBtn" class="btn btn-secondary btn-sm" type="button">Copy MCP JSON Config</button>
            </div>
          </div>
        </div>

        <div class="card">
          <div class="client-head" style="margin-bottom:12px">
            <div>
              <h2 style="margin:0">Registered MCP Clients (<span id="clientCount">${Number(registeredClientsCount) || 0}</span>)</h2>
              <p class="sub" style="margin:4px 0 0">Includes clients registered here and automatic RFC 7591 registrations from Claude &amp; ChatGPT.</p>
            </div>
            <button id="refreshClientsBtn" class="btn btn-secondary btn-sm" type="button">Refresh</button>
          </div>
          <div id="clientsList">
            <p class="sub">Enter your ORION Bridge Secret above and tap <strong>Unlock &amp; Sync</strong> to load and manage registered MCP clients.</p>
          </div>
        </div>
      </div>
    </section>

    <!-- TAB 2: LIVE MCP CONSOLE -->
    <section id="tab-console" class="panel">
      <div class="grid-2">
        <div class="card">
          <h2>Interactive MCP Tool Runner</h2>
          <p class="sub">Test live JSON-RPC 2.0 MCP calls directly against <code>${safeOrigin}/mcp</code>. Routes to Android automatically when your phone bridge is online.</p>
          <div class="row-actions" style="margin-bottom:14px">
            <button class="btn btn-sm" type="button" data-rpc="initialize">1. Initialize</button>
            <button class="btn btn-secondary btn-sm" type="button" data-rpc="tools/list">2. List Tools</button>
            <button class="btn btn-secondary btn-sm" type="button" data-rpc="status">3. ORION Status</button>
            <button class="btn btn-secondary btn-sm" type="button" data-rpc="clients">4. List Clients</button>
          </div>

          <div class="field">
            <label for="objectiveInput">Queue Objective for ORION Android Agent</label>
            <input id="objectiveInput" placeholder="e.g. Check latest notifications and summarize unread items" />
          </div>
          <div class="row-actions" style="margin-bottom:14px">
            <button id="queueObjectiveBtn" class="btn btn-sm" type="button">Send Objective via MCP</button>
          </div>

          <div class="field">
            <label for="customRpcBody">Custom JSON-RPC 2.0 Request</label>
            <textarea id="customRpcBody">{
  "jsonrpc": "2.0",
  "id": 1,
  "method": "tools/call",
  "params": {
    "name": "search",
    "arguments": { "query": "orion" }
  }
}</textarea>
          </div>
          <button id="sendCustomRpcBtn" class="btn btn-secondary btn-sm" type="button">Execute Custom RPC</button>
        </div>

        <div class="card">
          <h2>Wire Response</h2>
          <p class="sub">Live HTTP status and JSON-RPC 2.0 response payload.</p>
          <pre id="rpcOutput" class="code">Ready. Tap Initialize or List Tools to test your live MCP endpoint.</pre>
        </div>
      </div>
    </section>

    <!-- TAB 3: OAUTH & VERIFICATION -->
    <section id="tab-verify" class="panel">
      <div class="card">
        <div class="client-head" style="margin-bottom:12px">
          <div>
            <h2 style="margin:0">Claude &amp; ChatGPT MCP Conformance Check</h2>
            <p class="sub" style="margin:4px 0 0">Runs 6 live end-to-end protocol checks against your public HTTPS origin.</p>
          </div>
          <button id="runVerifyBtn" class="btn btn-sm" type="button">Run 6-Point Check</button>
        </div>
        <div id="verifyResults">
          <p class="sub">Tap <strong>Run 6-Point Check</strong> to verify RFC 9728, RFC 8414, 401 WWW-Authenticate, MCP Initialize, and Tools Discovery.</p>
        </div>
      </div>
    </section>

    <!-- TAB 4: ANDROID BRIDGE -->
    <section id="tab-android" class="panel">
      <div class="card">
        <h2>Pair Your ORION Android Device</h2>
        <p class="sub">Your web MCP server works 24/7 in Cloud Mode. Connect your Android phone to unlock live screen perception, accessibility automation, and on-device tools.</p>
        <div class="field">
          <label>1. Paste this URL in ORION Android App → Public Website &amp; Cloud Bridge</label>
          <div class="url-row">
            <div class="mono-box">${safeOrigin}</div>
            <button class="btn btn-secondary btn-sm" type="button" data-copy="${safeOrigin}">Copy</button>
          </div>
        </div>
        <div class="field">
          <label>2. Enter your exact ORION_BRIDGE_SECRET in the Android app and turn Cloud Bridge ON</label>
          <div class="mono-box">wss://${escapeHtml(origin.replace(/^https?:\/\//, ""))}/bridge/connect</div>
        </div>
        <div class="field">
          <label>3. Connect Claude or ChatGPT Custom Connector to:</label>
          <div class="url-row">
            <div class="mono-box">${safeOrigin}/mcp</div>
            <button class="btn btn-secondary btn-sm" type="button" data-copy="${safeOrigin}/mcp">Copy</button>
          </div>
        </div>
        <hr style="border:none;border-top:1px solid var(--border);margin:18px 0" />
        <div class="client-head" style="margin-bottom:10px">
          <div>
            <h2 style="margin:0">Website MCP Bridge Endpoints</h2>
            <p class="sub" style="margin:4px 0 0">REST + WebSocket bridge endpoints letting AI clients inspect tools, execute live Android actions, and queue/claim objectives.</p>
          </div>
          <button id="refreshBridgeBtn" class="btn btn-secondary btn-sm" type="button">Refresh Bridge</button>
        </div>
        <div class="grid-2" style="margin-bottom:12px">
          <div class="mini-card">
            <div class="mini-label">Bridge Status (GET)</div>
            <div class="mono-box">${safeOrigin}/api/bridge/status</div>
          </div>
          <div class="mini-card">
            <div class="mini-label">Live Android Tools (GET / POST Call)</div>
            <div class="mono-box">${safeOrigin}/api/bridge/tools/call</div>
          </div>
          <div class="mini-card">
            <div class="mini-label">Objectives Queue (GET / POST)</div>
            <div class="mono-box">${safeOrigin}/api/bridge/objectives</div>
          </div>
          <div class="mini-card">
            <div class="mini-label">Claim / Complete (Android POST)</div>
            <div class="mono-box">${safeOrigin}/api/bridge/objectives/:id/claim</div>
          </div>
        </div>
        <pre id="bridgeStatusOut" class="code">Unlock with your ORION Bridge Secret and tap Refresh Bridge to inspect live status and queued objectives.</pre>
      </div>
    </section>
  </div>

  <div id="toast" class="toast"></div>

  <script>
    (function () {
      const ORIGIN = window.location.origin;
      let accessSecret = "";
      let lastMcpConfig = "";

      const PRESETS = {
        claude: {
          name: "Claude ORION Connector",
          uris: ["https://claude.ai/api/mcp/auth_callback", "https://claude.com/api/mcp/auth_callback"],
          type: "claude"
        },
        chatgpt: {
          name: "ChatGPT ORION Connector",
          uris: ["https://chatgpt.com/connector_platform_oauth_redirect", "https://chat.openai.com/aip/oauth/callback"],
          type: "chatgpt"
        },
        gemini: {
          name: "Gemini ORION Connector",
          uris: ["https://gemini.google.com/oauth/callback", "https://aistudio.google.com/oauth/callback"],
          type: "gemini"
        },
        cursor: {
          name: "Cursor / Local MCP Client",
          uris: ["http://localhost:3334/oauth/callback", "http://127.0.0.1:3334/oauth/callback"],
          type: "cursor"
        },
        custom: {
          name: "Custom MCP Agent",
          uris: ["https://example.com/oauth/callback"],
          type: "custom"
        }
      };
      let activePreset = "claude";

      function showToast(msg) {
        const el = document.getElementById("toast");
        el.textContent = msg;
        el.style.display = "block";
        clearTimeout(el._t);
        el._t = setTimeout(() => { el.style.display = "none"; }, 2600);
      }

      function authHeaders(extra) {
        const h = Object.assign({ "Content-Type": "application/json" }, extra || {});
        if (accessSecret) {
          h["Authorization"] = "Bearer " + accessSecret;
          h["X-Orion-Bridge-Secret"] = accessSecret;
        }
        return h;
      }

      function esc(s) {
        return String(s ?? "")
          .replace(/&/g, "&amp;")
          .replace(/</g, "&lt;")
          .replace(/>/g, "&gt;")
          .replace(/"/g, "&quot;");
      }

      // Copy buttons
      document.querySelectorAll("[data-copy]").forEach((btn) => {
        btn.addEventListener("click", async () => {
          try {
            await navigator.clipboard.writeText(btn.getAttribute("data-copy"));
            showToast("Copied to clipboard");
          } catch {
            showToast("Copy failed — select text manually");
          }
        });
      });

      // Tabs
      document.querySelectorAll(".tab-btn").forEach((btn) => {
        btn.addEventListener("click", () => {
          document.querySelectorAll(".tab-btn").forEach((b) => b.classList.remove("active"));
          document.querySelectorAll(".panel").forEach((p) => p.classList.remove("active"));
          btn.classList.add("active");
          document.getElementById("tab-" + btn.getAttribute("data-tab")).classList.add("active");
        });
      });

      // Presets
      document.querySelectorAll("#presetChips .chip").forEach((chip) => {
        chip.addEventListener("click", () => {
          document.querySelectorAll("#presetChips .chip").forEach((c) => c.classList.remove("selected"));
          chip.classList.add("selected");
          const key = chip.getAttribute("data-preset");
          activePreset = key;
          const p = PRESETS[key];
          document.getElementById("clientName").value = p.name;
          document.getElementById("redirectUris").value = p.uris.join("\\n");
        });
      });

      async function loadClients() {
        const listEl = document.getElementById("clientsList");
        try {
          const res = await fetch(ORIGIN + "/api/mcp/clients", { headers: authHeaders() });
          const data = await res.json();
          if (!res.ok) {
            listEl.innerHTML = '<p class="sub">' + esc(data.message || "Enter ORION_BRIDGE_SECRET above and click Unlock & Sync.") + "</p>";
            return;
          }
          const clients = Array.isArray(data.clients) ? data.clients : [];
          document.getElementById("clientCount").textContent = String(clients.length);
          if (clients.length === 0) {
            listEl.innerHTML = '<p class="sub">No MCP clients registered yet. Use the form on the left to register Claude, ChatGPT, or a custom client.</p>';
            return;
          }
          listEl.innerHTML = clients.slice().reverse().map((c) => (
            '<div class="client-item">' +
              '<div class="client-head">' +
                '<div>' +
                  '<div class="client-title">' + esc(c.client_name) + '</div>' +
                  '<div class="client-id">' + esc(c.client_id) + '</div>' +
                '</div>' +
                '<div class="row-actions">' +
                  '<button class="btn btn-secondary btn-sm" type="button" data-copy-id="' + esc(c.client_id) + '">Copy ID</button>' +
                  '<button class="btn btn-danger btn-sm" type="button" data-del-id="' + esc(c.client_id) + '">Revoke</button>' +
                '</div>' +
              '</div>' +
              '<div class="client-meta">Redirects: ' + esc((c.redirect_uris || []).join(", ")) + '</div>' +
              '<div class="client-meta">Source: ' + esc(c.source) + ' • Scope: ' + esc(c.scope) + '</div>' +
            '</div>'
          )).join("");

          listEl.querySelectorAll("[data-copy-id]").forEach((b) => {
            b.addEventListener("click", async () => {
              await navigator.clipboard.writeText(b.getAttribute("data-copy-id"));
              showToast("Client ID copied");
            });
          });
          listEl.querySelectorAll("[data-del-id]").forEach((b) => {
            b.addEventListener("click", async () => {
              const id = b.getAttribute("data-del-id");
              const delRes = await fetch(ORIGIN + "/api/mcp/clients/" + encodeURIComponent(id), {
                method: "DELETE",
                headers: authHeaders()
              });
              if (delRes.ok) {
                showToast("Client revoked");
                loadClients();
              } else {
                showToast("Revoke failed — check secret");
              }
            });
          });
        } catch (err) {
          listEl.innerHTML = '<p class="sub">Failed to load clients: ' + esc(err.message) + "</p>";
        }
      }

      document.getElementById("unlockBtn").addEventListener("click", () => {
        accessSecret = document.getElementById("secretInput").value.trim();
        showToast(accessSecret ? "Session unlocked in memory" : "Cleared session secret");
        loadClients();
      });

      document.getElementById("refreshClientsBtn").addEventListener("click", loadClients);

      // Register form
      document.getElementById("registerForm").addEventListener("submit", async (e) => {
        e.preventDefault();
        const client_name = document.getElementById("clientName").value.trim();
        const redirect_uris = document.getElementById("redirectUris").value
          .split(/\\r?\\n/)
          .map((u) => u.trim())
          .filter(Boolean);
        const scope = document.getElementById("clientScope").value.trim();
        const token_endpoint_auth_method = document.getElementById("authMethod").value;

        const endpoint = accessSecret ? "/api/mcp/clients" : "/oauth/register";
        const res = await fetch(ORIGIN + endpoint, {
          method: "POST",
          headers: authHeaders(),
          body: JSON.stringify({ client_name, client_type: activePreset, redirect_uris, scope, token_endpoint_auth_method })
        });
        const data = await res.json();
        const wrap = document.getElementById("regResultWrap");
        const out = document.getElementById("regResultJson");
        wrap.style.display = "block";
        out.textContent = JSON.stringify(data, null, 2);

        if (res.ok) {
          lastMcpConfig = JSON.stringify({
            mcpServers: {
              "orion-bridge": {
                url: ORIGIN + "/mcp",
                oauth: {
                  client_id: data.client_id,
                  authorization_endpoint: ORIGIN + "/oauth/authorize",
                  token_endpoint: ORIGIN + "/oauth/token",
                  discovery_url: ORIGIN + "/.well-known/oauth-protected-resource"
                }
              }
            }
          }, null, 2);
          showToast("MCP Client Registered!");
          loadClients();
        } else {
          showToast(data.error_description || data.message || "Registration failed");
        }
      });

      document.getElementById("copyConfigBtn").addEventListener("click", async () => {
        if (!lastMcpConfig) return;
        await navigator.clipboard.writeText(lastMcpConfig);
        showToast("MCP JSON config copied");
      });

      // Live MCP Console
      async function callRpc(payload) {
        const out = document.getElementById("rpcOutput");
        out.textContent = "Sending JSON-RPC 2.0 request to " + ORIGIN + "/mcp ...";
        try {
          const res = await fetch(ORIGIN + "/mcp", {
            method: "POST",
            headers: authHeaders({ "Accept": "application/json, text/event-stream", "Mcp-Protocol-Version": "${safeProtocol}" }),
            body: JSON.stringify(payload)
          });
          const text = await res.text();
          let formatted = text;
          try { formatted = JSON.stringify(JSON.parse(text), null, 2); } catch {}
          out.textContent = "HTTP " + res.status + "\\n\\n" + formatted;
        } catch (err) {
          out.textContent = "Network error: " + err.message;
        }
      }

      document.querySelectorAll("[data-rpc]").forEach((btn) => {
        btn.addEventListener("click", () => {
          const kind = btn.getAttribute("data-rpc");
          if (kind === "initialize") {
            callRpc({
              jsonrpc: "2.0", id: 1, method: "initialize",
              params: { protocolVersion: "${safeProtocol}", capabilities: {}, clientInfo: { name: "orion-web-console", version: "1.0.0" } }
            });
          } else if (kind === "tools/list") {
            callRpc({ jsonrpc: "2.0", id: 2, method: "tools/list", params: {} });
          } else if (kind === "status") {
            callRpc({ jsonrpc: "2.0", id: 3, method: "tools/call", params: { name: "get_orion_status", arguments: {} } });
          } else if (kind === "clients") {
            callRpc({ jsonrpc: "2.0", id: 4, method: "tools/call", params: { name: "list_registered_clients", arguments: {} } });
          }
        });
      });

      document.getElementById("queueObjectiveBtn").addEventListener("click", () => {
        const obj = document.getElementById("objectiveInput").value.trim();
        if (!obj) { showToast("Enter an objective first"); return; }
        callRpc({ jsonrpc: "2.0", id: 5, method: "tools/call", params: { name: "queue_android_objective", arguments: { objective: obj } } });
      });

      document.getElementById("sendCustomRpcBtn").addEventListener("click", () => {
        try {
          const parsed = JSON.parse(document.getElementById("customRpcBody").value);
          callRpc(parsed);
        } catch (err) {
          showToast("Invalid JSON: " + err.message);
        }
      });

      // 6-Point Verification Suite
      document.getElementById("runVerifyBtn").addEventListener("click", async () => {
        const container = document.getElementById("verifyResults");
        container.innerHTML = '<p class="sub">Running 6-point MCP &amp; OAuth 2.1 verification...</p>';
        const checks = [];

        async function runCheck(label, fn) {
          try {
            const detail = await fn();
            checks.push({ label, ok: true, detail });
          } catch (err) {
            checks.push({ label, ok: false, detail: err.message });
          }
        }

        await runCheck("1. Public Gateway Health (/health)", async () => {
          const r = await fetch(ORIGIN + "/health");
          if (!r.ok) throw new Error("HTTP " + r.status);
          const j = await r.json();
          return "Mode: " + j.mode + " • Clients: " + j.registeredClientsCount;
        });

        await runCheck("2. RFC 9728 Protected Resource Metadata", async () => {
          const r = await fetch(ORIGIN + "/.well-known/oauth-protected-resource");
          if (!r.ok) throw new Error("HTTP " + r.status);
          const j = await r.json();
          if (!j.resource) throw new Error("Missing resource field");
          return j.resource;
        });

        await runCheck("3. RFC 8414 Authorization Server Metadata", async () => {
          const r = await fetch(ORIGIN + "/.well-known/oauth-authorization-server");
          if (!r.ok) throw new Error("HTTP " + r.status);
          const j = await r.json();
          if (!j.registration_endpoint) throw new Error("Missing registration_endpoint");
          return "PKCE S256 + DCR Ready";
        });

        await runCheck("4. Unauthenticated /mcp Challenge (WWW-Authenticate)", async () => {
          const r = await fetch(ORIGIN + "/mcp", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ jsonrpc: "2.0", id: 1, method: "initialize", params: {} })
          });
          if (r.status === 401 && r.headers.get("www-authenticate")) return "401 Bearer Challenge OK";
          if (r.status === 200) return "Open Mode (no ORION_BRIDGE_SECRET configured)";
          throw new Error("Unexpected HTTP " + r.status);
        });

        await runCheck("5. Authenticated MCP Initialize (2025-06-18)", async () => {
          const r = await fetch(ORIGIN + "/mcp", {
            method: "POST",
            headers: authHeaders(),
            body: JSON.stringify({
              jsonrpc: "2.0", id: 10, method: "initialize",
              params: { protocolVersion: "${safeProtocol}", capabilities: {}, clientInfo: { name: "verifier", version: "1.0" } }
            })
          });
          if (!r.ok) throw new Error("HTTP " + r.status + " — enter ORION_BRIDGE_SECRET above");
          const j = await r.json();
          return "Protocol " + (j.result && j.result.protocolVersion);
        });

        await runCheck("6. Authenticated MCP tools/list", async () => {
          const r = await fetch(ORIGIN + "/mcp", {
            method: "POST",
            headers: authHeaders(),
            body: JSON.stringify({ jsonrpc: "2.0", id: 11, method: "tools/list", params: {} })
          });
          if (!r.ok) throw new Error("HTTP " + r.status);
          const j = await r.json();
          const count = (j.result && j.result.tools && j.result.tools.length) || 0;
          return count + " live MCP tools available";
        });

        container.innerHTML = checks.map((c) => (
          '<div class="check-row">' +
            '<div><strong>' + esc(c.label) + '</strong><div style="font-size:12px;color:#94a3b8">' + esc(c.detail) + '</div></div>' +
            '<span class="' + (c.ok ? "pass" : "fail") + '">' + (c.ok ? "PASS" : "FAIL") + '</span>' +
          '</div>'
        )).join("");
      });

      async function loadBridgeStatus() {
        const out = document.getElementById("bridgeStatusOut");
        if (!out) return;
        try {
          const [statusRes, objRes] = await Promise.all([
            fetch(ORIGIN + "/api/bridge/status"),
            fetch(ORIGIN + "/api/bridge/objectives", { headers: authHeaders() })
          ]);
          const statusData = await statusRes.json();
          const objData = objRes.ok ? await objRes.json() : { note: "Unlock with ORION_BRIDGE_SECRET to inspect queued objectives." };
          out.textContent = JSON.stringify({ status: statusData, objectives: objData }, null, 2);
        } catch (err) {
          out.textContent = "Failed to load bridge status: " + err.message;
        }
      }

      document.getElementById("refreshBridgeBtn")?.addEventListener("click", loadBridgeStatus);

      // Auto-load clients if open dev mode
      loadClients();
    })();
  </script>
</body>
</html>`;
}
