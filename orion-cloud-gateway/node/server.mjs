#!/usr/bin/env node
/**
 * ORION Public Cloud Gateway & Live Website (Zero-Dependency Node.js 20+)
 *
 * Deployable to Google Cloud Run, Render, Railway, Fly.io, Docker, or any VPS (e.g. https://orion.open).
 * Implements native RFC 6455 WebSocket reverse-bridge for Android (/bridge/connect) and forwards
 * all public HTTPS Website (GET /), OAuth 2.1 (/.well-known/*, /oauth/*), and MCP (/mcp) requests
 * directly to the connected ORION Android device.
 *
 * Environment variables:
 *   PORT                - HTTP listen port (default: 8080)
 *   ORION_BRIDGE_SECRET - Shared secret required on X-Orion-Bridge-Secret for /bridge/connect
 *   PUBLIC_BASE_URL     - Optional canonical origin override (e.g. https://orion.open)
 */

import http from "node:http";
import crypto from "node:crypto";

const PORT = Number(process.env.PORT || 8080);
const BRIDGE_SECRET = (process.env.ORION_BRIDGE_SECRET || "").trim();
const PUBLIC_BASE_URL = (process.env.PUBLIC_BASE_URL || "").trim().replace(/\/+$/, "");
const MAX_BODY_BYTES = 256 * 1024;
const MAX_WS_FRAME_BYTES = 512 * 1024;
const FORWARD_TIMEOUT_MS = 28_000;
const WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";

const HOP_BY_HOP = new Set([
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
  const ba = Buffer.from(String(a || ""), "utf8");
  const bb = Buffer.from(String(b || ""), "utf8");
  if (ba.length !== bb.length) return false;
  return crypto.timingSafeEqual(ba, bb);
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
      This public ORION server is online and awaiting your Android device (<strong>${safeSlug}</strong>).
      Open <strong>ORION</strong> on Android, paste this Public Website URL, and start the MCP Server to go live.
    </p>
    <div class="label">Website Portal URL</div>
    <div class="box">${safeOrigin}/</div>
    <div class="label">MCP Endpoint (ChatGPT / Claude / Gemini / SPIKE)</div>
    <div class="box">${safeOrigin}/mcp</div>
    <div class="label">OAuth 2.1 Discovery Metadata</div>
    <div class="box">${safeOrigin}/.well-known/oauth-protected-resource</div>
    <div class="label">Health Check</div>
    <div class="box">${safeOrigin}/health</div>
  </main>
</body>
</html>`;
}

// --- Minimal RFC 6455 WebSocket Frame Encoder / Decoder ---

function encodeWsFrame(opcode, payloadBuf) {
  const payload = Buffer.isBuffer(payloadBuf) ? payloadBuf : Buffer.from(String(payloadBuf || ""), "utf8");
  const len = payload.length;
  let header;
  if (len < 126) {
    header = Buffer.alloc(2);
    header[0] = 0x80 | (opcode & 0x0f);
    header[1] = len;
  } else if (len < 65536) {
    header = Buffer.alloc(4);
    header[0] = 0x80 | (opcode & 0x0f);
    header[1] = 126;
    header.writeUInt16BE(len, 2);
  } else {
    header = Buffer.alloc(10);
    header[0] = 0x80 | (opcode & 0x0f);
    header[1] = 127;
    header.writeBigUInt64BE(BigInt(len), 2);
  }
  return Buffer.concat([header, payload]);
}

function sendWsText(socket, text) {
  if (!socket || socket.destroyed) return false;
  socket.write(encodeWsFrame(0x1, Buffer.from(text, "utf8")));
  return true;
}

function sendWsPong(socket, payload) {
  if (!socket || socket.destroyed) return;
  socket.write(encodeWsFrame(0xA, payload));
}

function sendWsClose(socket, code = 1000) {
  if (!socket || socket.destroyed) return;
  const buf = Buffer.alloc(2);
  buf.writeUInt16BE(code, 0);
  socket.write(encodeWsFrame(0x8, buf));
  socket.end();
}

export function createOrionGatewayServer({ bridgeSecret = BRIDGE_SECRET, publicBaseUrl = PUBLIC_BASE_URL } = {}) {
  let activeDeviceSocket = null;
  let deviceMeta = { deviceSlug: "orion", connectedAt: null };
  const pending = new Map();

  function failAllPending(reason) {
    for (const [id, entry] of pending.entries()) {
      clearTimeout(entry.timer);
      entry.reject(new Error(reason));
      pending.delete(id);
    }
  }

  function resolveOrigin(req) {
    if (publicBaseUrl) return publicBaseUrl;
    const proto = String(req.headers["x-forwarded-proto"] || "http").split(",")[0].trim();
    const host = String(req.headers["x-forwarded-host"] || req.headers.host || `127.0.0.1:${PORT}`).split(",")[0].trim();
    return `${proto}://${host}`;
  }

  function handleDeviceMessage(rawText) {
    let msg;
    try {
      msg = JSON.parse(rawText);
    } catch {
      return;
    }
    if (msg.type === "device_hello") {
      deviceMeta = {
        deviceSlug: String(msg.deviceSlug || deviceMeta.deviceSlug || "orion"),
        connectedAt: new Date().toISOString(),
      };
      return;
    }
    if (msg.type === "http_response" && msg.requestId) {
      const entry = pending.get(msg.requestId);
      if (entry) {
        clearTimeout(entry.timer);
        pending.delete(msg.requestId);
        entry.resolve(msg);
      }
    }
  }

  const server = http.createServer((req, res) => {
    const origin = resolveOrigin(req);
    const parsedUrl = new URL(req.url || "/", origin);

    if (parsedUrl.pathname.includes("..")) {
      res.writeHead(400, { "Content-Type": "application/json; charset=utf-8" });
      res.end(JSON.stringify({ error: "Invalid path" }));
      return;
    }

    if (!activeDeviceSocket || activeDeviceSocket.destroyed) {
      if (req.method === "GET" && (parsedUrl.pathname === "/" || parsedUrl.pathname === "/index.html" || parsedUrl.pathname === "/portal")) {
        res.writeHead(200, {
          "Content-Type": "text/html; charset=utf-8",
          "Content-Security-Policy": "default-src 'self'; style-src 'unsafe-inline'; frame-ancestors 'none'",
          "X-Content-Type-Options": "nosniff",
          "Referrer-Policy": "no-referrer",
          "Cache-Control": "no-store",
        });
        res.end(buildOfflineWebsiteHtml(origin, deviceMeta.deviceSlug));
        return;
      }
      if (req.method === "GET" && parsedUrl.pathname === "/health") {
        res.writeHead(200, { "Content-Type": "application/json; charset=utf-8" });
        res.end(
          JSON.stringify({
            status: "gateway_online",
            deviceConnected: false,
            website: `${origin}/`,
            mcpEndpoint: `${origin}/mcp`,
          })
        );
        return;
      }
      res.writeHead(503, { "Content-Type": "application/json; charset=utf-8" });
      res.end(
        JSON.stringify({
          jsonrpc: "2.0",
          error: { code: -32053, message: "ORION Android device is currently offline." },
        })
      );
      return;
    }

    const chunks = [];
    let bodyLen = 0;
    let aborted = false;

    req.on("data", (chunk) => {
      if (aborted) return;
      bodyLen += chunk.length;
      if (bodyLen > MAX_BODY_BYTES) {
        aborted = true;
        res.writeHead(413, { "Content-Type": "application/json; charset=utf-8" });
        res.end(JSON.stringify({ jsonrpc: "2.0", error: { code: -32013, message: "Request body exceeds 256 KB limit." } }));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });

    req.on("end", async () => {
      if (aborted) return;
      const bodyStr = Buffer.concat(chunks).toString("utf8");
      const headersObj = {};
      for (const [k, v] of Object.entries(req.headers)) {
        const lower = k.toLowerCase();
        if (!HOP_BY_HOP.has(lower) && v !== undefined) {
          headersObj[lower] = Array.isArray(v) ? v.join(", ") : String(v);
        }
      }
      const originUrl = new URL(origin);
      headersObj["x-forwarded-proto"] = originUrl.protocol.replace(":", "");
      headersObj["x-forwarded-host"] = originUrl.host;

      const queryObj = {};
      for (const [k, v] of parsedUrl.searchParams.entries()) {
        queryObj[k] = v;
      }

      const requestId = crypto.randomUUID();
      const responsePromise = new Promise((resolve, reject) => {
        const timer = setTimeout(() => {
          pending.delete(requestId);
          reject(new Error("Timed out waiting for ORION Android device"));
        }, FORWARD_TIMEOUT_MS);
        pending.set(requestId, { resolve, reject, timer });
      });

      const ok = sendWsText(
        activeDeviceSocket,
        JSON.stringify({
          type: "http_request",
          requestId,
          method: (req.method || "GET").toUpperCase(),
          path: parsedUrl.pathname,
          query: queryObj,
          headers: headersObj,
          body: bodyStr,
        })
      );

      if (!ok) {
        const entry = pending.get(requestId);
        if (entry) {
          clearTimeout(entry.timer);
          pending.delete(requestId);
        }
        res.writeHead(502, { "Content-Type": "application/json; charset=utf-8" });
        res.end(JSON.stringify({ jsonrpc: "2.0", error: { code: -32052, message: "Android bridge unavailable." } }));
        return;
      }

      try {
        const reply = await responsePromise;
        const outHeaders = { "X-Orion-Public-Gateway": "node-edge" };
        if (reply.headers && typeof reply.headers === "object") {
          for (const [k, v] of Object.entries(reply.headers)) {
            if (!HOP_BY_HOP.has(k.toLowerCase()) && typeof v === "string") {
              outHeaders[k] = v;
            }
          }
        }
        if (!outHeaders["Content-Type"] && reply.contentType) {
          outHeaders["Content-Type"] = reply.contentType;
        }
        const status = Number(reply.statusCode) || 200;
        res.writeHead(status, outHeaders);
        if (status === 204 || req.method === "HEAD") {
          res.end();
        } else {
          res.end(String(reply.body ?? ""));
        }
      } catch (err) {
        res.writeHead(504, { "Content-Type": "application/json; charset=utf-8" });
        res.end(JSON.stringify({ jsonrpc: "2.0", error: { code: -32054, message: String(err.message || "Gateway timeout") } }));
      }
    });
  });

  server.on("upgrade", (req, socket) => {
    const parsedUrl = new URL(req.url || "/", `http://${req.headers.host || "localhost"}`);
    if (parsedUrl.pathname !== "/bridge/connect") {
      socket.end("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
      return;
    }

    if (bridgeSecret.length > 0) {
      const supplied = String(req.headers["x-orion-bridge-secret"] || "").trim();
      if (!constantTimeEqual(supplied, bridgeSecret)) {
        socket.end("HTTP/1.1 401 Unauthorized\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
        return;
      }
    }

    const wsKey = String(req.headers["sec-websocket-key"] || "").trim();
    if (!wsKey) {
      socket.end("HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
      return;
    }

    const acceptKey = crypto.createHash("sha1").update(wsKey + WS_GUID).digest("base64");
    socket.write(
      "HTTP/1.1 101 Switching Protocols\r\n" +
      "Upgrade: websocket\r\n" +
      "Connection: Upgrade\r\n" +
      `Sec-WebSocket-Accept: ${acceptKey}\r\n` +
      "\r\n"
    );

    if (activeDeviceSocket && !activeDeviceSocket.destroyed) {
      sendWsClose(activeDeviceSocket, 1000);
    }

    activeDeviceSocket = socket;
    deviceMeta = {
      deviceSlug: parsedUrl.searchParams.get("device") || String(req.headers["x-orion-device-slug"] || "orion"),
      connectedAt: new Date().toISOString(),
    };

    let buffer = Buffer.alloc(0);
    let fragmentedParts = [];

    socket.on("data", (chunk) => {
      buffer = Buffer.concat([buffer, chunk]);
      while (buffer.length >= 2) {
        const firstByte = buffer[0];
        const secondByte = buffer[1];
        const fin = (firstByte & 0x80) !== 0;
        const opcode = firstByte & 0x0f;
        const masked = (secondByte & 0x80) !== 0;
        let payloadLen = secondByte & 0x7f;
        let offset = 2;

        if (payloadLen === 126) {
          if (buffer.length < 4) return;
          payloadLen = buffer.readUInt16BE(2);
          offset = 4;
        } else if (payloadLen === 127) {
          if (buffer.length < 10) return;
          const bigLen = buffer.readBigUInt64BE(2);
          if (bigLen > BigInt(MAX_WS_FRAME_BYTES)) {
            sendWsClose(socket, 1009);
            socket.destroy();
            return;
          }
          payloadLen = Number(bigLen);
          offset = 10;
        }

        if (payloadLen > MAX_WS_FRAME_BYTES) {
          sendWsClose(socket, 1009);
          socket.destroy();
          return;
        }

        const maskLen = masked ? 4 : 0;
        if (buffer.length < offset + maskLen + payloadLen) return;

        let payload = buffer.subarray(offset + maskLen, offset + maskLen + payloadLen);
        if (masked) {
          const maskKey = buffer.subarray(offset, offset + 4);
          const unmasked = Buffer.allocUnsafe(payloadLen);
          for (let i = 0; i < payloadLen; i++) {
            unmasked[i] = payload[i] ^ maskKey[i & 3];
          }
          payload = unmasked;
        } else {
          payload = Buffer.from(payload);
        }

        buffer = buffer.subarray(offset + maskLen + payloadLen);

        if (opcode === 0x8) {
          sendWsClose(socket, 1000);
          socket.destroy();
          return;
        } else if (opcode === 0x9) {
          sendWsPong(socket, payload);
        } else if (opcode === 0x1 || opcode === 0x0) {
          fragmentedParts.push(payload);
          if (fin) {
            const fullText = Buffer.concat(fragmentedParts).toString("utf8");
            fragmentedParts = [];
            handleDeviceMessage(fullText);
          }
        }
      }
    });

    const onDisconnect = () => {
      if (activeDeviceSocket === socket) {
        activeDeviceSocket = null;
        failAllPending("ORION Android device disconnected");
      }
    };

    socket.on("close", onDisconnect);
    socket.on("error", onDisconnect);
  });

  return server;
}

if (import.meta.url === `file://${process.argv[1]}`) {
  const srv = createOrionGatewayServer();
  srv.listen(PORT, "0.0.0.0", () => {
    console.log(`[ORION Public Gateway] Listening on 0.0.0.0:${PORT} (bridge auth: ${BRIDGE_SECRET ? "enabled" : "open"})`);
  });
}
