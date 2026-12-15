/**
 * ORION Web App + Public Cloud Edge Gateway (Cloudflare Workers + Durable Objects)
 *
 * Full-featured always-online Web Version of Project ORION with MCP Registration:
 *   - Web App & MCP Registration Hub: https://<your-worker-or-domain>/
 *   - ChatGPT/Claude/Gemini MCP:      https://<your-worker-or-domain>/mcp
 *   - RFC 7591 Dynamic Registration:  https://<your-worker-or-domain>/oauth/register
 *   - OAuth 2.1 Discovery:            https://<your-worker-or-domain>/.well-known/oauth-protected-resource
 *   - OAuth 2.1 Auth Server:          https://<your-worker-or-domain>/.well-known/oauth-authorization-server
 *   - Android Outbound Bridge:        wss://<your-worker-or-domain>/bridge/connect
 *
 * Works 24/7 in Web Cloud Mode (full OAuth 2.1 + PKCE + RFC 7591 Registration + Cloud MCP tools)
 * and seamlessly routes live /mcp calls to your ORION Android phone whenever the bridge is online.
 */

import { OrionEdgeMcpCore, constantTimeEqual, htmlResponse } from "../shared/mcp-edge-core.mjs";
import { buildOrionWebAppHtml } from "../shared/web-app-html.mjs";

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
    this.mcpCore = new OrionEdgeMcpCore({
      load: () => this.state.storage.get("orion_web_mcp_state"),
      save: (data) => this.state.storage.put("orion_web_mcp_state", data),
    });
  }

  async fetch(request) {
    const url = new URL(request.url);
    const origin = `${url.protocol}//${url.host}`;
    const configuredSecret = (this.env.ORION_BRIDGE_SECRET || "").trim();

    // 1. Android outbound persistent WebSocket bridge endpoint
    if (url.pathname === "/bridge/connect") {
      if ((request.headers.get("Upgrade") || "").toLowerCase() !== "websocket") {
        return new Response(JSON.stringify({ error: "WebSocket upgrade required" }), {
          status: 426,
          headers: { "Content-Type": "application/json; charset=utf-8" },
        });
      }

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
        serverVersion: request.headers.get("X-Orion-Server-Version") || "2.2.0",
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

    const deviceConnected = Boolean(this.deviceSocket && this.deviceSocket.readyState === 1);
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

    // 2. Always serve the full ORION Web App UI at /, /index.html, /web, /portal
    if (
      request.method === "GET" &&
      (url.pathname === "/" || url.pathname === "/index.html" || url.pathname === "/web" || url.pathname === "/portal")
    ) {
      await this.mcpCore.ensureLoaded();
      const html = buildOrionWebAppHtml({
        origin,
        deviceConnected,
        deviceInfo: this.deviceInfo,
        registeredClientsCount: this.mcpCore.state.clients.length,
        authProtected: configuredSecret.length > 0,
      });
      const res = htmlResponse(html, 200, { "X-Orion-Public-Gateway": "cloudflare-edge" });
      return new Response(res.body, { status: res.status, headers: res.headers });
    }

    // 3. Always handle Web MCP Registration Management API at the edge (/api/mcp/clients*)
    if (url.pathname === "/api/mcp/clients" || url.pathname.startsWith("/api/mcp/clients/")) {
      const handled = await this.mcpCore.handleRequest({
        method: request.method,
        pathname: url.pathname,
        query: queryObj,
        headers: headersObj,
        body: rawBody,
        origin,
        configuredSecret,
        deviceConnected,
        deviceInfo: this.deviceInfo,
      });
      if (handled) {
        return new Response(handled.status === 204 ? null : handled.body, {
          status: handled.status,
          headers: { ...handled.headers, "X-Orion-Public-Gateway": "cloudflare-edge" },
        });
      }
    }

    // 4. When Android phone is offline, serve full standalone Cloud OAuth 2.1 + RFC 7591 + MCP 2025-06-18
    if (!deviceConnected) {
      const handled = await this.mcpCore.handleRequest({
        method: request.method,
        pathname: url.pathname,
        query: queryObj,
        headers: headersObj,
        body: rawBody,
        origin,
        configuredSecret,
        deviceConnected: false,
        deviceInfo: this.deviceInfo,
      });
      if (handled) {
        return new Response(handled.status === 204 || handled.status === 202 ? null : handled.body, {
          status: handled.status,
          headers: { ...handled.headers, "X-Orion-Public-Gateway": "cloudflare-edge" },
        });
      }
      return new Response(JSON.stringify({ error: "Not found", path: url.pathname }), {
        status: 404,
        headers: { "Content-Type": "application/json; charset=utf-8" },
      });
    }

    // 5. When Android phone IS connected, forward MCP/OAuth/Health requests live to Android over WebSocket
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
    } catch (_) {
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
