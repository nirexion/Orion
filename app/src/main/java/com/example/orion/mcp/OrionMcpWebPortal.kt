package com.example.orion.mcp

/**
 * Generates the live ORION MCP Website & Interactive Web Console served at GET / (and /portal).
 *
 * Security invariants:
 * - Zero secrets or pairing tokens embedded in HTML.
 * - Operator Bearer token is kept exclusively in browser JS memory (never localStorage/sessionStorage).
 * - Strict Content-Security-Policy and X-Content-Type-Options headers returned by the HTTP server.
 * - All dynamic values are HTML-escaped on render and DOM updates use textContent (no innerHTML sinks).
 */
object OrionMcpWebPortal {

    fun buildWebsiteHtml(
        serverOrigin: String,
        runtimeState: McpServerRuntimeState
    ): String {
        val cleanOrigin = serverOrigin.trimEnd('/')
        val mcpUrl = "$cleanOrigin/mcp"
        val sseUrl = "$cleanOrigin/sse"
        val prmUrl = "$cleanOrigin/.well-known/oauth-protected-resource"
        val asUrl = "$cleanOrigin/.well-known/oauth-authorization-server"
        val healthUrl = "$cleanOrigin/health"

        val safeOrigin = escapeHtml(cleanOrigin)
        val safeMcpUrl = escapeHtml(mcpUrl)
        val safeSseUrl = escapeHtml(sseUrl)
        val safePrmUrl = escapeHtml(prmUrl)
        val safeAsUrl = escapeHtml(asUrl)
        val safeHealthUrl = escapeHtml(healthUrl)
        val safeName = escapeHtml(runtimeState.sanitizedAddressName)
        val safeScope = escapeHtml(runtimeState.scopeDisplayLabel)
        val statusLabel = when {
            runtimeState.emergencyStopped -> "EMERGENCY STOPPED"
            runtimeState.isPaused -> "PAUSED"
            runtimeState.isRunning -> "ONLINE • LIVE ANDROID DEVICE"
            else -> "STANDBY"
        }
        val statusClass = when {
            runtimeState.emergencyStopped -> "badge-err"
            runtimeState.isPaused -> "badge-warn"
            runtimeState.isRunning -> "badge-ok"
            else -> "badge-warn"
        }

        return """
            <!doctype html>
            <html lang="en">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width,initial-scale=1" />
              <title>ORION — Live Android MCP Server &amp; Portal</title>
              <style>
                :root {
                  --bg: #070b14;
                  --surface: #0f172a;
                  --surface-2: #141f38;
                  --border: rgba(148, 163, 184, 0.22);
                  --text: #f1f5f9;
                  --muted: #94a3b8;
                  --cyan: #38bdf8;
                  --blue: #2563eb;
                  --ok: #34d399;
                  --warn: #fbbf24;
                  --err: #f87171;
                }
                * { box-sizing: border-box; }
                body {
                  margin: 0;
                  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Inter, sans-serif;
                  background: radial-gradient(circle at 50% 0%, rgba(37,99,235,0.22), transparent 52%), var(--bg);
                  color: var(--text);
                  min-height: 100vh;
                  padding: 24px 16px 48px;
                }
                .wrap { max-width: 960px; margin: 0 auto; display: flex; flex-direction: column; gap: 18px; }
                .hero {
                  background: linear-gradient(145deg, rgba(15,23,42,0.96), rgba(20,31,56,0.92));
                  border: 1px solid var(--border);
                  border-radius: 20px;
                  padding: 24px;
                  box-shadow: 0 20px 60px rgba(0,0,0,0.45);
                }
                .top-row { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 12px; }
                .brand { display: flex; align-items: center; gap: 10px; }
                .orb {
                  width: 14px; height: 14px; border-radius: 50%;
                  background: var(--cyan);
                  box-shadow: 0 0 18px var(--cyan);
                }
                h1 { margin: 0; font-size: 24px; letter-spacing: 0.04em; }
                .sub { margin: 8px 0 0; color: var(--muted); font-size: 14px; line-height: 1.5; }
                .badge {
                  font-size: 11px; font-weight: 700; letter-spacing: 0.06em;
                  padding: 6px 12px; border-radius: 999px; border: 1px solid transparent;
                }
                .badge-ok { background: rgba(52,211,153,0.14); color: var(--ok); border-color: rgba(52,211,153,0.45); }
                .badge-warn { background: rgba(251,191,36,0.14); color: var(--warn); border-color: rgba(251,191,36,0.45); }
                .badge-err { background: rgba(248,113,113,0.14); color: var(--err); border-color: rgba(248,113,113,0.45); }
                .stats {
                  margin-top: 18px;
                  display: grid;
                  grid-template-columns: repeat(auto-fit, minmax(170px, 1fr));
                  gap: 10px;
                }
                .stat {
                  background: rgba(7,11,20,0.65);
                  border: 1px solid var(--border);
                  border-radius: 12px;
                  padding: 12px;
                }
                .stat-k { font-size: 11px; color: var(--muted); text-transform: uppercase; letter-spacing: 0.05em; }
                .stat-v { font-size: 15px; font-weight: 600; margin-top: 4px; color: var(--text); word-break: break-word; }
                .card {
                  background: var(--surface);
                  border: 1px solid var(--border);
                  border-radius: 18px;
                  padding: 20px;
                }
                h2 { margin: 0 0 12px; font-size: 16px; color: var(--cyan); letter-spacing: 0.02em; }
                .ep-list { display: flex; flex-direction: column; gap: 10px; }
                .ep {
                  display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 10px;
                  background: var(--surface-2);
                  border: 1px solid var(--border);
                  border-radius: 12px;
                  padding: 10px 12px;
                }
                .ep-label { font-size: 12px; color: var(--muted); font-weight: 600; }
                .ep-url { font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace; font-size: 13px; color: var(--ok); word-break: break-all; }
                .btn {
                  background: var(--blue); color: #fff; border: 0; border-radius: 10px;
                  padding: 9px 14px; font-size: 13px; font-weight: 600; cursor: pointer;
                }
                .btn:hover { filter: brightness(1.1); }
                .btn-ghost {
                  background: rgba(148,163,184,0.12); color: var(--text);
                  border: 1px solid var(--border); border-radius: 10px;
                  padding: 7px 12px; font-size: 12px; font-weight: 600; cursor: pointer;
                }
                .btn-ghost:hover { border-color: var(--cyan); color: var(--cyan); }
                .row { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; }
                input, textarea, select {
                  width: 100%; background: #070b14; color: var(--text);
                  border: 1px solid var(--border); border-radius: 10px;
                  padding: 10px 12px; font-size: 13px; font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
                }
                label { display: block; font-size: 12px; color: var(--muted); margin: 10px 0 5px; }
                pre {
                  margin: 12px 0 0; background: #050810; border: 1px solid var(--border);
                  border-radius: 12px; padding: 14px; overflow-x: auto; max-height: 360px;
                  font-size: 12px; line-height: 1.5; color: #cbd5e1; white-space: pre-wrap; word-break: break-word;
                }
                .note { font-size: 12px; color: var(--muted); margin-top: 8px; }
                .toast {
                  position: fixed; bottom: 20px; right: 20px; background: #0f172a;
                  border: 1px solid var(--cyan); color: var(--text); padding: 10px 16px;
                  border-radius: 12px; font-size: 13px; display: none; box-shadow: 0 10px 30px rgba(0,0,0,0.5);
                }
              </style>
            </head>
            <body>
              <div class="wrap">
                <section class="hero">
                  <div class="top-row">
                    <div class="brand">
                      <span class="orb"></span>
                      <h1>ORION ANDROID MCP</h1>
                    </div>
                    <span class="badge $statusClass" id="liveBadge">$statusLabel</span>
                  </div>
                  <p class="sub">
                    Production Android Model Context Protocol (MCP ${OrionMcpProtocolEngine.LATEST_PROTOCOL_VERSION}) server &amp; live web console.
                    Connect ChatGPT Custom Connectors (OAuth 2.1 + PKCE S256), Claude, Gemini, or SPIKE directly to this device.
                  </p>
                  <div class="stats">
                    <div class="stat">
                      <div class="stat-k">Device Node</div>
                      <div class="stat-v">$safeName</div>
                    </div>
                    <div class="stat">
                      <div class="stat-k">Autonomy Guardrail</div>
                      <div class="stat-v">Level ${runtimeState.autonomyLevel}</div>
                    </div>
                    <div class="stat">
                      <div class="stat-k">Work Scope</div>
                      <div class="stat-v">$safeScope</div>
                    </div>
                    <div class="stat">
                      <div class="stat-k">Auth Modes</div>
                      <div class="stat-v">OAuth 2.1 + Bearer</div>
                    </div>
                  </div>
                </section>

                <section class="card">
                  <h2>Live Server &amp; Website Endpoints</h2>
                  <div class="ep-list">
                    <div class="ep">
                      <div>
                        <div class="ep-label">Website Portal URL</div>
                        <div class="ep-url" id="epSite">$safeOrigin/</div>
                      </div>
                      <button class="btn-ghost" type="button" data-copy="$safeOrigin/">Copy</button>
                    </div>
                    <div class="ep">
                      <div>
                        <div class="ep-label">MCP Streamable HTTP Endpoint (ChatGPT / Claude / Gemini / SPIKE)</div>
                        <div class="ep-url" id="epMcp">$safeMcpUrl</div>
                      </div>
                      <button class="btn-ghost" type="button" data-copy="$safeMcpUrl">Copy</button>
                    </div>
                    <div class="ep">
                      <div>
                        <div class="ep-label">OAuth 2.1 Protected Resource Metadata (RFC 9728)</div>
                        <div class="ep-url">$safePrmUrl</div>
                      </div>
                      <button class="btn-ghost" type="button" data-copy="$safePrmUrl">Copy</button>
                    </div>
                    <div class="ep">
                      <div>
                        <div class="ep-label">OAuth 2.1 Authorization Server Discovery (RFC 8414)</div>
                        <div class="ep-url">$safeAsUrl</div>
                      </div>
                      <button class="btn-ghost" type="button" data-copy="$safeAsUrl">Copy</button>
                    </div>
                    <div class="ep">
                      <div>
                        <div class="ep-label">Legacy SSE &amp; Health Check</div>
                        <div class="ep-url">$safeSseUrl &nbsp;|&nbsp; $safeHealthUrl</div>
                      </div>
                      <button class="btn-ghost" type="button" data-copy="$safeHealthUrl">Copy Health</button>
                    </div>
                  </div>
                </section>

                <section class="card">
                  <h2>Interactive Live MCP Web Console</h2>
                  <p class="note">
                    Paste your ORION Bearer token from the Android app to run live JSON-RPC calls against this device.
                    Your token stays strictly in page memory and is never saved to browser storage.
                  </p>
                  <label for="tokenInput">ORION Bearer Pairing Token (memory only)</label>
                  <input id="tokenInput" type="password" autocomplete="off" placeholder="orion_mcp_..." />

                  <div class="row" style="margin-top:12px;">
                    <button class="btn" type="button" id="btnHealth">Probe /health</button>
                    <button class="btn" type="button" id="btnInit">MCP initialize</button>
                    <button class="btn-ghost" type="button" id="btnTools">tools/list</button>
                    <button class="btn-ghost" type="button" id="btnPrompts">prompts/list</button>
                    <button class="btn-ghost" type="button" id="btnDevice">get_device_status</button>
                    <button class="btn-ghost" type="button" id="btnSearch">search ("chrome")</button>
                  </div>

                  <label for="rpcMethod">Custom JSON-RPC Method</label>
                  <input id="rpcMethod" type="text" value="tools/call" />
                  <label for="rpcParams">JSON Params</label>
                  <textarea id="rpcParams" rows="3">{"name":"get_device_status","arguments":{}}</textarea>
                  <div class="row" style="margin-top:10px;">
                    <button class="btn" type="button" id="btnRunCustom">Send Live MCP Request</button>
                    <span class="note" id="rpcMeta">Ready</span>
                  </div>
                  <pre id="rpcOutput">{ "status": "Ready. Run Probe /health or enter your Bearer token to test live Android MCP tools." }</pre>
                </section>
              </div>
              <div class="toast" id="toast"></div>
              <script>
                (function () {
                  let activeSessionId = "";
                  const out = document.getElementById("rpcOutput");
                  const meta = document.getElementById("rpcMeta");
                  const toast = document.getElementById("toast");
                  const tokenInput = document.getElementById("tokenInput");

                  function showToast(msg) {
                    toast.textContent = msg;
                    toast.style.display = "block";
                    setTimeout(() => { toast.style.display = "none"; }, 2200);
                  }

                  document.querySelectorAll("[data-copy]").forEach((btn) => {
                    btn.addEventListener("click", () => {
                      const val = btn.getAttribute("data-copy") || "";
                      if (navigator.clipboard) {
                        navigator.clipboard.writeText(val).then(() => showToast("Copied endpoint URL"));
                      }
                    });
                  });

                  async function runHealth() {
                    const t0 = performance.now();
                    meta.textContent = "Probing /health...";
                    try {
                      const res = await fetch("/health");
                      const txt = await res.text();
                      meta.textContent = "HTTP " + res.status + " (" + Math.round(performance.now() - t0) + " ms)";
                      try { out.textContent = JSON.stringify(JSON.parse(txt), null, 2); } catch (_) { out.textContent = txt; }
                    } catch (err) {
                      meta.textContent = "Network error";
                      out.textContent = String(err);
                    }
                  }

                  async function sendMcp(method, params) {
                    const token = (tokenInput.value || "").trim();
                    if (!token) {
                      showToast("Paste your ORION Bearer token first");
                      return;
                    }
                    const t0 = performance.now();
                    meta.textContent = "Calling " + method + "...";
                    const headers = {
                      "Content-Type": "application/json",
                      "Accept": "application/json",
                      "Authorization": "Bearer " + token,
                      "MCP-Protocol-Version": "${OrionMcpProtocolEngine.LATEST_PROTOCOL_VERSION}"
                    };
                    if (activeSessionId) headers["Mcp-Session-Id"] = activeSessionId;
                    try {
                      const res = await fetch("/mcp", {
                        method: "POST",
                        headers,
                        body: JSON.stringify({ jsonrpc: "2.0", id: Date.now(), method, params })
                      });
                      const sid = res.headers.get("Mcp-Session-Id");
                      if (sid) activeSessionId = sid;
                      const txt = await res.text();
                      meta.textContent = "HTTP " + res.status + " • " + Math.round(performance.now() - t0) + " ms" + (activeSessionId ? " • session active" : "");
                      try { out.textContent = JSON.stringify(JSON.parse(txt), null, 2); } catch (_) { out.textContent = txt; }
                    } catch (err) {
                      meta.textContent = "Request failed";
                      out.textContent = String(err);
                    }
                  }

                  document.getElementById("btnHealth").addEventListener("click", runHealth);
                  document.getElementById("btnInit").addEventListener("click", () => sendMcp("initialize", {
                    protocolVersion: "${OrionMcpProtocolEngine.LATEST_PROTOCOL_VERSION}",
                    capabilities: {},
                    clientInfo: { name: "ORION Web Portal", version: "2.1" }
                  }));
                  document.getElementById("btnTools").addEventListener("click", () => sendMcp("tools/list", {}));
                  document.getElementById("btnPrompts").addEventListener("click", () => sendMcp("prompts/list", {}));
                  document.getElementById("btnDevice").addEventListener("click", () => sendMcp("tools/call", {
                    name: "get_device_status", arguments: {}
                  }));
                  document.getElementById("btnSearch").addEventListener("click", () => sendMcp("tools/call", {
                    name: "search", arguments: { query: "chrome" }
                  }));
                  document.getElementById("btnRunCustom").addEventListener("click", () => {
                    const m = (document.getElementById("rpcMethod").value || "").trim();
                    let p = {};
                    try { p = JSON.parse(document.getElementById("rpcParams").value || "{}"); }
                    catch (e) { meta.textContent = "Invalid JSON params"; return; }
                    sendMcp(m, p);
                  });
                })();
              </script>
            </body>
            </html>
        """.trimIndent()
    }

    fun escapeHtml(raw: String): String {
        return raw
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")
    }
}
