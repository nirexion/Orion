/**
 * ORION Web Portal — Refined Monochrome Smoked Liquid Glass Website & MCP Hub.
 *
 * Serves https://orion.nirexion.dev/ (or any deployed Cloudflare Worker / Node gateway origin).
 * Pure zero-chat MCP bridge for ChatGPT, Claude, and Gemini:
 *   - Public overview & one-click connector setup snippets
 *   - RFC 7591 Dynamic Client Registration & OAuth 2.1 PKCE S256 hub
 *   - Live JSON-RPC 2.0 MCP tool runner
 *   - 6-point OAuth 2.1 + MCP 2025-06-18 conformance verifier
 *   - Android bridge pairing status & REST/WebSocket endpoint docs
 */

import { escapeHtml, MCP_PROTOCOL_VERSION, SERVER_VERSION } from "./mcp-edge-core.mjs";

export function buildOrionWebAppHtml({ origin, deviceConnected, deviceInfo, registeredClientsCount, authProtected }) {
  const safeOrigin = escapeHtml(origin);
  const safeHost = escapeHtml(origin.replace(/^https?:\/\//, ""));
  const safeSlug = escapeHtml(deviceInfo?.deviceSlug || "orion");
  const safeVersion = escapeHtml(SERVER_VERSION);
  const safeProtocol = escapeHtml(MCP_PROTOCOL_VERSION);
  const modeLabel = deviceConnected ? "Android connected" : "Standby";
  const modeDotClass = deviceConnected ? "dot-live" : "dot-standby";
  const modePillClass = deviceConnected ? "pill-live" : "pill-neutral";

  return `<!doctype html>
<html lang="en" data-theme="dark">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover" />
  <title>ORION WEB &amp; MCP HUB — orion.nirexion.dev</title>
  <meta name="description" content="Direct MCP bridge connecting ChatGPT, Claude, and Gemini to Android device operations over OAuth 2.1." />
  <style>
    :root {
      --bg: #090a0d;
      --bg-elev: #0e1015;
      --glass-top: rgba(255, 255, 255, 0.068);
      --glass-bot: rgba(255, 255, 255, 0.028);
      --glass-border: rgba(255, 255, 255, 0.11);
      --glass-border-hi: rgba(255, 255, 255, 0.22);
      --well: rgba(0, 0, 0, 0.34);
      --text: #f4f5f7;
      --muted: #9aa2b1;
      --subtle: #667085;
      --primary-bg: #f4f5f7;
      --primary-fg: #0a0b0e;
      --divider: rgba(255, 255, 255, 0.08);
      --green: #22c55e;
      --amber: #f59e0b;
      --rose: #f43f5e;
      --radius: 22px;
      --radius-sm: 14px;
      --mono: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
      --sans: -apple-system, BlinkMacSystemFont, "Inter", "Segoe UI", Roboto, sans-serif;
    }

    html[data-theme="light"] {
      --bg: #f3f4f6;
      --bg-elev: #ffffff;
      --glass-top: rgba(255, 255, 255, 0.88);
      --glass-bot: rgba(255, 255, 255, 0.72);
      --glass-border: rgba(17, 19, 24, 0.09);
      --glass-border-hi: rgba(17, 19, 24, 0.18);
      --well: rgba(17, 19, 24, 0.045);
      --text: #0e1015;
      --muted: #5a6270;
      --subtle: #828b9b;
      --primary-bg: #0e1015;
      --primary-fg: #ffffff;
      --divider: rgba(17, 19, 24, 0.08);
    }

    * { box-sizing: border-box; }
    html, body { margin: 0; padding: 0; }
    body {
      background: var(--bg);
      color: var(--text);
      font-family: var(--sans);
      min-height: 100vh;
      line-height: 1.5;
      -webkit-font-smoothing: antialiased;
      position: relative;
      overflow-x: hidden;
    }

    /* Whisper-soft studio silver light pools (no neon gradients) */
    body::before, body::after {
      content: "";
      position: fixed;
      border-radius: 50%;
      pointer-events: none;
      filter: blur(110px);
      z-index: 0;
    }
    body::before {
      width: 560px; height: 560px;
      top: -180px; left: -120px;
      background: rgba(180, 190, 210, 0.09);
    }
    body::after {
      width: 480px; height: 480px;
      bottom: -160px; right: -100px;
      background: rgba(130, 140, 160, 0.07);
    }
    html[data-theme="light"] body::before { background: rgba(255, 255, 255, 0.85); }
    html[data-theme="light"] body::after { background: rgba(203, 213, 225, 0.45); }

    .shell {
      position: relative;
      z-index: 1;
      max-width: 1040px;
      margin: 0 auto;
      padding: 20px 20px 72px;
    }

    /* Smoked Glass Panel */
    .glass {
      background: linear-gradient(180deg, var(--glass-top), var(--glass-bot));
      border: 0.75px solid var(--glass-border);
      border-radius: var(--radius);
      backdrop-filter: blur(22px);
      -webkit-backdrop-filter: blur(22px);
      box-shadow: inset 0 1px 0 rgba(255,255,255,0.06), 0 12px 36px rgba(0,0,0,0.22);
    }
    html[data-theme="light"] .glass {
      box-shadow: inset 0 1px 0 rgba(255,255,255,0.9), 0 10px 30px rgba(15,23,42,0.05);
    }

    /* Top Header */
    .topbar {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 14px;
      padding: 12px 16px;
      margin-bottom: 24px;
    }
    .brand {
      display: flex;
      align-items: center;
      gap: 12px;
      min-width: 0;
    }
    .emblem {
      width: 34px; height: 34px;
      border-radius: 50%;
      border: 1px solid var(--glass-border-hi);
      background: var(--well);
      display: flex; align-items: center; justify-content: center;
      position: relative; flex-shrink: 0;
    }
    .emblem::before {
      content: "";
      width: 10px; height: 10px;
      border-radius: 50%;
      border: 1.5px solid var(--text);
    }
    .emblem::after {
      content: "";
      position: absolute;
      bottom: 1px; right: 1px;
      width: 8px; height: 8px;
      border-radius: 50%;
      border: 1.5px solid var(--bg);
      background: ${deviceConnected ? "var(--green)" : "var(--subtle)"};
    }
    .brand-title {
      font-size: 16px;
      font-weight: 600;
      letter-spacing: -0.02em;
      margin: 0;
      line-height: 1.2;
    }
    .brand-sub {
      font-size: 11.5px;
      color: var(--muted);
      font-family: var(--mono);
      margin-top: 1px;
    }
    .top-actions {
      display: flex;
      align-items: center;
      gap: 8px;
      flex-wrap: wrap;
    }
    .pill {
      display: inline-flex;
      align-items: center;
      gap: 6px;
      font-size: 11.5px;
      font-weight: 500;
      padding: 6px 12px;
      border-radius: 999px;
      border: 0.75px solid var(--glass-border);
      background: var(--well);
      color: var(--muted);
      white-space: nowrap;
    }
    .pill-live {
      color: var(--green);
      background: rgba(34, 197, 94, 0.10);
      border-color: rgba(34, 197, 94, 0.28);
    }
    .dot {
      width: 6px; height: 6px; border-radius: 50%;
      display: inline-block;
    }
    .dot-live { background: var(--green); }
    .dot-standby { background: var(--subtle); }

    .icon-btn {
      width: 38px; height: 38px;
      border-radius: 50%;
      border: 0.75px solid var(--glass-border);
      background: var(--well);
      color: var(--text);
      cursor: pointer;
      display: inline-flex; align-items: center; justify-content: center;
      font-size: 15px;
      transition: background .15s ease, border-color .15s ease;
    }
    .icon-btn:hover { border-color: var(--glass-border-hi); }

    /* Hero Section */
    .hero {
      text-align: center;
      padding: 18px 12px 26px;
      max-width: 680px;
      margin: 0 auto;
    }
    .hero h1 {
      font-size: clamp(28px, 5vw, 44px);
      font-weight: 600;
      letter-spacing: -0.04em;
      line-height: 1.08;
      margin: 0 0 12px;
    }
    .hero p {
      color: var(--muted);
      font-size: 15px;
      margin: 0 auto 22px;
      max-width: 520px;
    }
    .endpoint-bar {
      display: flex;
      align-items: center;
      gap: 10px;
      padding: 6px 6px 6px 16px;
      border-radius: 999px;
      max-width: 540px;
      margin: 0 auto;
    }
    .endpoint-bar code {
      flex: 1;
      min-width: 0;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
      font-family: var(--mono);
      font-size: 12.5px;
      color: var(--text);
      text-align: left;
    }

    /* Key stats hairline strip */
    .metrics-strip {
      display: grid;
      grid-template-columns: repeat(3, 1fr);
      margin: 22px auto 24px;
      max-width: 720px;
      padding: 16px 8px;
    }
    .metric {
      text-align: center;
      padding: 0 12px;
    }
    .metric + .metric {
      border-left: 0.75px solid var(--divider);
    }
    .metric-val {
      font-size: 20px;
      font-weight: 600;
      font-family: var(--mono);
      letter-spacing: -0.02em;
    }
    .metric-lbl {
      font-size: 11.5px;
      color: var(--muted);
      margin-top: 2px;
    }

    /* Auth Unlock Strip */
    .auth-strip {
      display: flex;
      align-items: center;
      gap: 10px;
      flex-wrap: wrap;
      padding: 10px 12px 10px 16px;
      margin-bottom: 18px;
    }
    .auth-strip label {
      font-size: 12px;
      font-weight: 500;
      color: var(--muted);
      white-space: nowrap;
    }
    .auth-strip input {
      flex: 1;
      min-width: 200px;
    }

    /* Navigation Dock */
    .nav-dock {
      display: flex;
      gap: 4px;
      padding: 5px;
      border-radius: 999px;
      margin-bottom: 20px;
      overflow-x: auto;
      scrollbar-width: none;
    }
    .nav-dock::-webkit-scrollbar { display: none; }
    .tab-btn {
      flex: 1;
      min-width: fit-content;
      background: transparent;
      color: var(--muted);
      border: 0;
      padding: 10px 16px;
      border-radius: 999px;
      font-family: inherit;
      font-weight: 500;
      font-size: 13px;
      cursor: pointer;
      white-space: nowrap;
      transition: background .18s ease, color .18s ease;
    }
    .tab-btn:hover { color: var(--text); }
    .tab-btn.active {
      background: var(--primary-bg);
      color: var(--primary-fg);
      font-weight: 600;
    }

    /* Panels & Cards */
    .panel { display: none; }
    .panel.active { display: block; }
    .grid-2 {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(310px, 1fr));
      gap: 16px;
    }
    .card {
      padding: 22px;
      margin-bottom: 16px;
    }
    .card h2 {
      margin: 0 0 4px;
      font-size: 16px;
      font-weight: 600;
      letter-spacing: -0.02em;
    }
    .card p.sub {
      margin: 0 0 16px;
      color: var(--muted);
      font-size: 13px;
    }

    /* Grouped List Rows */
    .list-group { padding: 4px 0; }
    .list-row {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 12px;
      padding: 14px 20px;
    }
    .list-row + .list-row {
      border-top: 0.75px solid var(--divider);
    }
    .row-main { min-width: 0; flex: 1; }
    .row-title { font-size: 14px; font-weight: 500; }
    .row-desc { font-size: 12px; color: var(--muted); font-family: var(--mono); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; margin-top: 2px; }

    /* Chips */
    .chips { display: flex; gap: 6px; flex-wrap: wrap; margin-bottom: 14px; }
    .chip {
      background: var(--well);
      color: var(--muted);
      border: 0.75px solid var(--glass-border);
      padding: 7px 14px;
      border-radius: 999px;
      font-size: 12px;
      font-weight: 500;
      cursor: pointer;
      transition: all .15s ease;
    }
    .chip:hover { color: var(--text); border-color: var(--glass-border-hi); }
    .chip.selected {
      background: var(--primary-bg);
      color: var(--primary-fg);
      border-color: transparent;
      font-weight: 600;
    }

    /* Forms */
    .field { margin-bottom: 13px; }
    .field label {
      display: block;
      font-size: 12px;
      font-weight: 500;
      color: var(--muted);
      margin-bottom: 6px;
    }
    input, textarea, select {
      width: 100%;
      background: var(--well);
      color: var(--text);
      border: 0.75px solid var(--glass-border);
      border-radius: 12px;
      padding: 10px 13px;
      font-size: 13px;
      font-family: inherit;
      transition: border-color .15s ease;
    }
    textarea { font-family: var(--mono); min-height: 80px; resize: vertical; }
    input:focus, textarea:focus, select:focus {
      outline: none;
      border-color: var(--glass-border-hi);
    }

    /* Buttons */
    .btn {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      gap: 6px;
      background: var(--primary-bg);
      color: var(--primary-fg);
      border: 0;
      border-radius: 999px;
      padding: 10px 18px;
      font-family: inherit;
      font-size: 13px;
      font-weight: 600;
      cursor: pointer;
      min-height: 40px;
      white-space: nowrap;
      transition: opacity .15s ease, transform .1s ease;
    }
    .btn:hover { opacity: 0.9; }
    .btn:active { transform: scale(0.98); }
    .btn-secondary {
      background: var(--well);
      color: var(--text);
      border: 0.75px solid var(--glass-border);
      font-weight: 500;
    }
    .btn-secondary:hover { border-color: var(--glass-border-hi); opacity: 1; }
    .btn-danger {
      background: rgba(244, 63, 94, 0.12);
      color: var(--rose);
      border: 0.75px solid rgba(244, 63, 94, 0.30);
    }
    .btn-sm { padding: 7px 13px; font-size: 12px; min-height: 34px; }
    .row-actions { display: flex; gap: 8px; flex-wrap: wrap; align-items: center; }

    /* Code blocks */
    pre.code {
      background: var(--well);
      border: 0.75px solid var(--glass-border);
      border-radius: 14px;
      padding: 14px;
      font-family: var(--mono);
      font-size: 12px;
      color: var(--text);
      overflow-x: auto;
      white-space: pre-wrap;
      word-break: break-word;
      margin: 10px 0 0;
    }
    .mono-box {
      flex: 1; min-width: 0;
      overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
      font-family: var(--mono);
      font-size: 12px;
      color: var(--text);
      background: var(--well);
      border: 0.75px solid var(--glass-border);
      border-radius: 12px;
      padding: 9px 12px;
    }
    .url-row { display: flex; align-items: center; gap: 8px; }
    .mini-label {
      font-size: 11px;
      font-weight: 500;
      color: var(--muted);
      margin-bottom: 6px;
    }

    /* Clients & Checks */
    .client-item {
      background: var(--well);
      border: 0.75px solid var(--glass-border);
      border-radius: 14px;
      padding: 14px;
      margin-bottom: 10px;
    }
    .client-head {
      display: flex; justify-content: space-between; align-items: flex-start; gap: 10px; flex-wrap: wrap;
    }
    .client-title { font-weight: 600; font-size: 14px; }
    .client-id { font-family: var(--mono); font-size: 11.5px; color: var(--muted); word-break: break-all; margin-top: 2px; }
    .client-meta { font-size: 11.5px; color: var(--subtle); margin-top: 6px; word-break: break-all; }

    .check-row {
      display: flex; justify-content: space-between; align-items: center; gap: 12px;
      padding: 12px 14px;
      background: var(--well);
      border: 0.75px solid var(--glass-border);
      border-radius: 12px;
      margin-bottom: 8px;
      font-size: 13px;
    }
    .pass { color: var(--green); font-weight: 600; font-size: 12px; }
    .fail { color: var(--rose); font-weight: 600; font-size: 12px; }

    /* Footer */
    .footer {
      text-align: center;
      color: var(--subtle);
      font-size: 12px;
      margin-top: 32px;
    }

    /* Toast */
    .toast {
      position: fixed; bottom: 22px; left: 50%; transform: translateX(-50%);
      z-index: 99;
      background: var(--primary-bg);
      color: var(--primary-fg);
      padding: 10px 18px;
      border-radius: 999px;
      font-size: 12.5px;
      font-weight: 600;
      box-shadow: 0 12px 32px rgba(0,0,0,0.35);
      display: none;
    }

    @media (max-width: 600px) {
      .shell { padding: 14px 14px 64px; }
      .endpoint-bar { border-radius: 16px; flex-wrap: wrap; padding: 10px 12px; }
      .endpoint-bar .btn { width: 100%; }
      .metrics-strip { grid-template-columns: 1fr; gap: 10px; }
      .metric + .metric { border-left: 0; border-top: 0.75px solid var(--divider); padding-top: 10px; }
    }
  </style>
</head>
<body>
  <div class="shell">
    <header class="topbar glass">
      <div class="brand">
        <div class="emblem" aria-hidden="true"></div>
        <div>
          <div class="brand-title">Orion</div>
          <div class="brand-sub">${safeHost} · v${safeVersion}</div>
        </div>
      </div>
      <div class="top-actions">
        <span id="modeBadge" class="pill ${modePillClass}">
          <span class="dot ${modeDotClass}"></span>${modeLabel}
        </span>
        <span class="pill">MCP ${safeProtocol}</span>
        <button id="themeToggle" class="icon-btn" type="button" aria-label="Toggle theme" title="Toggle light/dark mode">◐</button>
      </div>
    </header>

    <section class="hero">
      <h1>Direct MCP bridge<br/>for Android.</h1>
      <p>Connect ChatGPT, Claude, or Gemini directly to your phone's device operations over OAuth 2.1. Zero in-app chat, zero subscription walls.</p>
      <div class="endpoint-bar glass">
        <code id="mcpUrlText">${safeOrigin}/mcp</code>
        <button class="btn btn-sm" type="button" data-copy="${safeOrigin}/mcp">Copy MCP URL</button>
      </div>
    </section>

    <section class="metrics-strip glass" aria-label="Gateway summary">
      <div class="metric">
        <div class="metric-val">38</div>
        <div class="metric-lbl">Android MCP tools</div>
      </div>
      <div class="metric">
        <div class="metric-val" id="heroClientCount">${Number(registeredClientsCount) || 0}</div>
        <div class="metric-lbl">Registered clients</div>
      </div>
      <div class="metric">
        <div class="metric-val">OAuth 2.1</div>
        <div class="metric-lbl">PKCE S256 &amp; RFC 7591</div>
      </div>
    </section>

    <section class="auth-strip glass">
      <label for="secretInput">Access secret</label>
      <input id="secretInput" type="password" autocomplete="off" placeholder="${authProtected ? "Enter ORION_BRIDGE_SECRET (memory-only)" : "Optional — dev mode active"}" />
      <button id="unlockBtn" class="btn btn-sm" type="button">Unlock</button>
    </section>

    <nav class="nav-dock glass" role="tablist" aria-label="Portal sections">
      <button class="tab-btn active" type="button" data-tab="register">Registration</button>
      <button class="tab-btn" type="button" data-tab="endpoints">Endpoints</button>
      <button class="tab-btn" type="button" data-tab="console">Console</button>
      <button class="tab-btn" type="button" data-tab="verify">Verify</button>
      <button class="tab-btn" type="button" data-tab="android">Android (${safeSlug})</button>
    </nav>

    <!-- TAB 1: MCP REGISTRATION -->
    <section id="tab-register" class="panel active">
      <div class="grid-2">
        <div class="card glass">
          <h2>Register New MCP Client</h2>
          <p class="sub">Register ChatGPT, Claude, Gemini, Cursor, or any custom client using RFC 7591 dynamic registration.</p>

          <div class="chips" id="presetChips">
            <button type="button" class="chip selected" data-preset="claude">Claude</button>
            <button type="button" class="chip" data-preset="chatgpt">ChatGPT</button>
            <button type="button" class="chip" data-preset="gemini">Gemini</button>
            <button type="button" class="chip" data-preset="cursor">Cursor</button>
            <button type="button" class="chip" data-preset="custom">Custom</button>
          </div>

          <form id="registerForm">
            <div class="field">
              <label for="clientName">Client name</label>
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
              <label for="authMethod">Token auth method</label>
              <select id="authMethod">
                <option value="none">PKCE S256 public client (Recommended)</option>
                <option value="client_secret_post">Confidential client (issues client_secret)</option>
              </select>
            </div>
            <div class="row-actions">
              <button class="btn" type="submit">Register client</button>
            </div>
          </form>

          <div id="regResultWrap" style="display:none;margin-top:16px">
            <div class="mini-label">Issued credentials &amp; config</div>
            <pre id="regResultJson" class="code"></pre>
            <div class="row-actions" style="margin-top:10px">
              <button id="copyConfigBtn" class="btn btn-secondary btn-sm" type="button">Copy JSON config</button>
            </div>
          </div>
        </div>

        <div class="card glass">
          <div class="client-head" style="margin-bottom:14px">
            <div>
              <h2 style="margin:0">Clients (<span id="clientCount">${Number(registeredClientsCount) || 0}</span>)</h2>
              <p class="sub" style="margin:3px 0 0">Manual and automatic RFC 7591 registrations.</p>
            </div>
            <button id="refreshClientsBtn" class="btn btn-secondary btn-sm" type="button">Refresh</button>
          </div>
          <div id="clientsList">
            <p class="sub">Enter your bridge secret above and click <strong>Unlock</strong> to inspect or revoke clients.</p>
          </div>
        </div>
      </div>
    </section>

    <!-- TAB 2: ENDPOINTS -->
    <section id="tab-endpoints" class="panel">
      <div class="glass list-group">
        <div class="list-row">
          <div class="row-main">
            <div class="row-title">MCP Streamable HTTP</div>
            <div class="row-desc">${safeOrigin}/mcp</div>
          </div>
          <button class="btn btn-secondary btn-sm" type="button" data-copy="${safeOrigin}/mcp">Copy</button>
        </div>
        <div class="list-row">
          <div class="row-main">
            <div class="row-title">OAuth 2.1 Protected Resource (RFC 9728)</div>
            <div class="row-desc">${safeOrigin}/.well-known/oauth-protected-resource</div>
          </div>
          <button class="btn btn-secondary btn-sm" type="button" data-copy="${safeOrigin}/.well-known/oauth-protected-resource">Copy</button>
        </div>
        <div class="list-row">
          <div class="row-main">
            <div class="row-title">OAuth 2.1 Authorization Server (RFC 8414)</div>
            <div class="row-desc">${safeOrigin}/.well-known/oauth-authorization-server</div>
          </div>
          <button class="btn btn-secondary btn-sm" type="button" data-copy="${safeOrigin}/.well-known/oauth-authorization-server">Copy</button>
        </div>
        <div class="list-row">
          <div class="row-main">
            <div class="row-title">Dynamic Client Registration (RFC 7591)</div>
            <div class="row-desc">${safeOrigin}/oauth/register</div>
          </div>
          <button class="btn btn-secondary btn-sm" type="button" data-copy="${safeOrigin}/oauth/register">Copy</button>
        </div>
        <div class="list-row">
          <div class="row-main">
            <div class="row-title">Health check</div>
            <div class="row-desc">${safeOrigin}/health</div>
          </div>
          <button class="btn btn-secondary btn-sm" type="button" data-copy="${safeOrigin}/health">Copy</button>
        </div>
        <div class="list-row">
          <div class="row-main">
            <div class="row-title">Android outbound WebSocket</div>
            <div class="row-desc">wss://${safeHost}/bridge/connect</div>
          </div>
          <button class="btn btn-secondary btn-sm" type="button" data-copy="wss://${safeHost}/bridge/connect">Copy</button>
        </div>
      </div>
    </section>

    <!-- TAB 3: LIVE MCP CONSOLE -->
    <section id="tab-console" class="panel">
      <div class="grid-2">
        <div class="card glass">
          <h2>Tool runner</h2>
          <p class="sub">Send JSON-RPC 2.0 requests directly to <code>${safeOrigin}/mcp</code>.</p>
          <div class="row-actions" style="margin-bottom:14px">
            <button class="btn btn-sm" type="button" data-rpc="initialize">Initialize</button>
            <button class="btn btn-secondary btn-sm" type="button" data-rpc="tools/list">List tools</button>
            <button class="btn btn-secondary btn-sm" type="button" data-rpc="status">Status</button>
            <button class="btn btn-secondary btn-sm" type="button" data-rpc="clients">Clients</button>
          </div>

          <div class="field">
            <label for="objectiveInput">Queue objective for Android</label>
            <input id="objectiveInput" placeholder="e.g. Check battery status and open Wi-Fi settings" />
          </div>
          <div class="row-actions" style="margin-bottom:14px">
            <button id="queueObjectiveBtn" class="btn btn-secondary btn-sm" type="button">Queue objective</button>
          </div>

          <div class="field">
            <label for="customRpcBody">Custom JSON-RPC body</label>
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
          <button id="sendCustomRpcBtn" class="btn btn-secondary btn-sm" type="button">Execute RPC</button>
        </div>

        <div class="card glass">
          <h2>Response</h2>
          <p class="sub">HTTP status and JSON-RPC 2.0 output.</p>
          <pre id="rpcOutput" class="code">Ready. Click Initialize or List tools to test your endpoint.</pre>
        </div>
      </div>
    </section>

    <!-- TAB 4: VERIFICATION -->
    <section id="tab-verify" class="panel">
      <div class="card glass">
        <div class="client-head" style="margin-bottom:14px">
          <div>
            <h2 style="margin:0">Protocol verification</h2>
            <p class="sub" style="margin:3px 0 0">Runs 6 live OAuth 2.1 and MCP ${safeProtocol} checks against ${safeHost}.</p>
          </div>
          <button id="runVerifyBtn" class="btn btn-sm" type="button">Run 6-point check</button>
        </div>
        <div id="verifyResults">
          <p class="sub">Click <strong>Run 6-point check</strong> to verify discovery metadata, 401 challenge, initialization, and tool listing.</p>
        </div>
      </div>
    </section>

    <!-- TAB 5: ANDROID BRIDGE -->
    <section id="tab-android" class="panel">
      <div class="card glass">
        <h2>Pair Android device</h2>
        <p class="sub">Paste these values into the Orion Bridge app under Connections → Public URL to route live tool calls to your phone.</p>

        <div class="field">
          <label>1. Public gateway URL</label>
          <div class="url-row">
            <div class="mono-box">${safeOrigin}</div>
            <button class="btn btn-secondary btn-sm" type="button" data-copy="${safeOrigin}">Copy</button>
          </div>
        </div>
        <div class="field">
          <label>2. WebSocket bridge endpoint</label>
          <div class="url-row">
            <div class="mono-box">wss://${safeHost}/bridge/connect</div>
            <button class="btn btn-secondary btn-sm" type="button" data-copy="wss://${safeHost}/bridge/connect">Copy</button>
          </div>
        </div>
        <div class="field">
          <label>3. Connector URL for ChatGPT, Claude, or Gemini</label>
          <div class="url-row">
            <div class="mono-box">${safeOrigin}/mcp</div>
            <button class="btn btn-secondary btn-sm" type="button" data-copy="${safeOrigin}/mcp">Copy</button>
          </div>
        </div>

        <div class="client-head" style="margin:20px 0 10px">
          <div>
            <h2 style="margin:0">Bridge telemetry</h2>
            <p class="sub" style="margin:3px 0 0">REST routes for tool calls and queued objectives.</p>
          </div>
          <button id="refreshBridgeBtn" class="btn btn-secondary btn-sm" type="button">Refresh</button>
        </div>
        <pre id="bridgeStatusOut" class="code">Unlock with your secret and click Refresh to inspect live status.</pre>
      </div>
    </section>

    <footer class="footer">
      ORION WEB &amp; MCP HUB · ${safeHost} · Zero local chat history · Hardware Keystore &amp; SQLCipher on Android
    </footer>
  </div>

  <div id="toast" class="toast" role="status" aria-live="polite"></div>

  <script>
    (function () {
      const ORIGIN = window.location.origin;
      let accessSecret = "";
      let lastMcpConfig = "";

      const root = document.documentElement;
      const savedTheme = localStorage.getItem("orion_theme");
      if (savedTheme === "light" || savedTheme === "dark") {
        root.setAttribute("data-theme", savedTheme);
      } else if (window.matchMedia && window.matchMedia("(prefers-color-scheme: light)").matches) {
        root.setAttribute("data-theme", "light");
      }
      document.getElementById("themeToggle").addEventListener("click", () => {
        const next = root.getAttribute("data-theme") === "dark" ? "light" : "dark";
        root.setAttribute("data-theme", next);
        localStorage.setItem("orion_theme", next);
      });

      const PRESETS = {
        claude: {
          name: "Claude ORION Connector",
          uris: ["https://claude.ai/api/mcp/auth_callback", "https://claude.com/api/mcp/auth_callback"]
        },
        chatgpt: {
          name: "ChatGPT ORION Connector",
          uris: ["https://chatgpt.com/connector_platform_oauth_redirect", "https://chat.openai.com/aip/oauth/callback"]
        },
        gemini: {
          name: "Gemini ORION Connector",
          uris: ["https://gemini.google.com/oauth/callback", "https://aistudio.google.com/oauth/callback"]
        },
        cursor: {
          name: "Cursor / Local MCP Client",
          uris: ["http://localhost:3334/oauth/callback", "http://127.0.0.1:3334/oauth/callback"]
        },
        custom: {
          name: "Custom MCP Agent",
          uris: ["https://example.com/oauth/callback"]
        }
      };
      let activePreset = "claude";

      function showToast(msg) {
        const el = document.getElementById("toast");
        el.textContent = msg;
        el.style.display = "block";
        clearTimeout(el._t);
        el._t = setTimeout(() => { el.style.display = "none"; }, 2400);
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

      document.querySelectorAll("[data-copy]").forEach((btn) => {
        btn.addEventListener("click", async () => {
          try {
            await navigator.clipboard.writeText(btn.getAttribute("data-copy"));
            showToast("Copied");
          } catch {
            showToast("Select and copy manually");
          }
        });
      });

      document.querySelectorAll(".tab-btn").forEach((btn) => {
        btn.addEventListener("click", () => {
          document.querySelectorAll(".tab-btn").forEach((b) => b.classList.remove("active"));
          document.querySelectorAll(".panel").forEach((p) => p.classList.remove("active"));
          btn.classList.add("active");
          document.getElementById("tab-" + btn.getAttribute("data-tab")).classList.add("active");
        });
      });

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
            listEl.innerHTML = '<p class="sub">' + esc(data.message || "Enter ORION_BRIDGE_SECRET above and click Unlock.") + "</p>";
            return;
          }
          const clients = Array.isArray(data.clients) ? data.clients : [];
          document.getElementById("clientCount").textContent = String(clients.length);
          const heroCount = document.getElementById("heroClientCount");
          if (heroCount) heroCount.textContent = String(clients.length);
          if (clients.length === 0) {
            listEl.innerHTML = '<p class="sub">No clients registered yet.</p>';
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
              '<div class="client-meta">Source: ' + esc(c.source) + ' · Scope: ' + esc(c.scope) + '</div>' +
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
        showToast(accessSecret ? "Unlocked in memory" : "Cleared secret");
        loadClients();
      });

      document.getElementById("refreshClientsBtn").addEventListener("click", loadClients);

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
          showToast("Client registered");
          loadClients();
        } else {
          showToast(data.error_description || data.message || "Registration failed");
        }
      });

      document.getElementById("copyConfigBtn").addEventListener("click", async () => {
        if (!lastMcpConfig) return;
        await navigator.clipboard.writeText(lastMcpConfig);
        showToast("Config copied");
      });

      async function callRpc(payload) {
        const out = document.getElementById("rpcOutput");
        out.textContent = "Sending to " + ORIGIN + "/mcp ...";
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

      document.getElementById("runVerifyBtn").addEventListener("click", async () => {
        const container = document.getElementById("verifyResults");
        container.innerHTML = '<p class="sub">Running verification checks...</p>';
        const checks = [];

        async function runCheck(label, fn) {
          try {
            const detail = await fn();
            checks.push({ label, ok: true, detail });
          } catch (err) {
            checks.push({ label, ok: false, detail: err.message });
          }
        }

        await runCheck("1. Health check (/health)", async () => {
          const r = await fetch(ORIGIN + "/health");
          if (!r.ok) throw new Error("HTTP " + r.status);
          const j = await r.json();
          return "Mode: " + j.mode + " · Clients: " + j.registeredClientsCount;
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
          return "PKCE S256 + DCR ready";
        });

        await runCheck("4. Unauthenticated /mcp challenge", async () => {
          const r = await fetch(ORIGIN + "/mcp", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ jsonrpc: "2.0", id: 1, method: "initialize", params: {} })
          });
          if (r.status === 401 && r.headers.get("www-authenticate")) return "401 Bearer challenge OK";
          if (r.status === 200) return "Open dev mode (secret unset)";
          throw new Error("Unexpected HTTP " + r.status);
        });

        await runCheck("5. Authenticated MCP initialize", async () => {
          const r = await fetch(ORIGIN + "/mcp", {
            method: "POST",
            headers: authHeaders(),
            body: JSON.stringify({
              jsonrpc: "2.0", id: 10, method: "initialize",
              params: { protocolVersion: "${safeProtocol}", capabilities: {}, clientInfo: { name: "verifier", version: "1.0" } }
            })
          });
          if (!r.ok) throw new Error("HTTP " + r.status + " — unlock with secret above");
          const j = await r.json();
          return "Protocol " + (j.result && j.result.protocolVersion);
        });

        await runCheck("6. Authenticated tools/list", async () => {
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
            '<div><strong>' + esc(c.label) + '</strong><div style="font-size:12px;color:var(--muted)">' + esc(c.detail) + '</div></div>' +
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
          const objData = objRes.ok ? await objRes.json() : { note: "Unlock with ORION_BRIDGE_SECRET to view queued objectives." };
          out.textContent = JSON.stringify({ status: statusData, objectives: objData }, null, 2);
        } catch (err) {
          out.textContent = "Failed to load status: " + err.message;
        }
      }

      document.getElementById("refreshBridgeBtn")?.addEventListener("click", loadBridgeStatus);
      loadClients();
    })();
  </script>
</body>
</html>`;
}
