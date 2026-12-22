#!/usr/bin/env node
/**
 * ORION Web App + Public Cloud Gateway (Zero-Dependency Node.js 22+)
 *
 * Deployable to Google Cloud Run, Render, Railway, Fly.io, Docker, or any VPS.
 * Serves the full ORION Web Version with MCP Registration (RFC 7591 + OAuth 2.1 PKCE),
 * handles standalone Cloud MCP 2025-06-18 when the Android device is offline, and forwards
 * live MCP/OAuth traffic over native RFC 6455 WebSocket (/bridge/connect) when Android is online.
 *
 * Environment variables:
 *   PORT                - HTTP listen port (default: 8080)
 *   ORION_BRIDGE_SECRET - Shared secret required for /bridge/connect and Web Admin/MCP access
 *   PUBLIC_BASE_URL     - Optional canonical origin override (e.g. https://orion.example.com)
 */

import http from "node:http";
import crypto from "node:crypto";
import {
  OrionEdgeMcpCore,
  CLOUD_MCP_TOOLS,
  constantTimeEqual,
  corsHeaders,
  htmlResponse,
  isEdgeManagedApiRoute,
  jsonResponse,
} from "../shared/mcp-edge-core.mjs";
import { buildOrionWebAppHtml } from "../shared/web-app-html.mjs";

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
  const mcpCore = new OrionEdgeMcpCore();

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

      const deviceConnected = Boolean(
        activeDeviceSocket &&
        !activeDeviceSocket.destroyed &&
        !activeDeviceSocket.writableEnded &&
        activeDeviceSocket.writable
      );

      // 1. Always serve ORION Web App UI at /, /index.html, /web, /portal
      if (
        req.method === "GET" &&
        (parsedUrl.pathname === "/" || parsedUrl.pathname === "/index.html" || parsedUrl.pathname === "/web" || parsedUrl.pathname === "/portal")
      ) {
        await mcpCore.ensureLoaded();
        const html = buildOrionWebAppHtml({
          origin,
          deviceConnected,
          deviceInfo: deviceMeta,
          registeredClientsCount: mcpCore.state.clients.length,
          authProtected: bridgeSecret.length > 0,
        });
        const out = htmlResponse(html, 200, { "X-Orion-Public-Gateway": "node-edge" });
        res.writeHead(out.status, out.headers);
        res.end(out.body);
        return;
      }

      if (isEdgeManagedApiRoute(parsedUrl.pathname)) {
        const handled = await mcpCore.handleRequest({
          method: req.method,
          pathname: parsedUrl.pathname,
          query: queryObj,
          headers: headersObj,
          body: bodyStr,
          origin,
          configuredSecret: bridgeSecret,
          deviceConnected,
          deviceInfo: deviceMeta,
        });
        if (handled) {
          res.writeHead(handled.status, { ...handled.headers, "X-Orion-Public-Gateway": "node-edge" });
          res.end(handled.status === 204 ? undefined : handled.body);
          return;
        }
      }

      // 2. REST-to-MCP Bridge Proxy (/api/bridge/tools & /api/bridge/tools/call)
      if (
        (req.method === "GET" && parsedUrl.pathname === "/api/bridge/tools") ||
        (req.method === "POST" && parsedUrl.pathname === "/api/bridge/tools/call")
      ) {
        const cors = corsHeaders(headersObj["origin"]);
        await mcpCore.ensureLoaded();
        const authResult = mcpCore.isBearerAuthorized(headersObj, bridgeSecret);
        if (!authResult.ok) {
          const out = jsonResponse(
            { error: "unauthorized", message: "Provide Authorization: Bearer token or X-Orion-Bridge-Secret." },
            401,
            cors
          );
          res.writeHead(out.status, { ...out.headers, "X-Orion-Public-Gateway": "node-edge" });
          res.end(out.body);
          return;
        }

        const isList = parsedUrl.pathname === "/api/bridge/tools";
        if (!deviceConnected) {
          const out = isList
            ? jsonResponse(
                {
                  deviceConnected: false,
                  mode: "web_cloud_standalone",
                  tools: CLOUD_MCP_TOOLS,
                },
                200,
                cors
              )
            : jsonResponse(
                {
                  error: "device_offline",
                  message: "ORION Android device is offline. Connect the Android bridge or queue an objective via POST /api/bridge/objectives.",
                },
                503,
                cors
              );
          res.writeHead(out.status, { ...out.headers, "X-Orion-Public-Gateway": "node-edge" });
          res.end(out.body);
          return;
        }

        let rpcPayload;
        if (isList) {
          rpcPayload = { jsonrpc: "2.0", id: crypto.randomUUID(), method: "tools/list", params: {} };
        } else {
          let parsed;
          try {
            parsed = JSON.parse(bodyStr || "{}");
          } catch {
            const out = jsonResponse({ error: "invalid_json", message: "Malformed JSON body." }, 400, cors);
            res.writeHead(out.status, out.headers);
            res.end(out.body);
            return;
          }
          const toolName = String(parsed.name || parsed.tool || "").trim();
          const toolArgs = parsed.arguments && typeof parsed.arguments === "object" && !Array.isArray(parsed.arguments)
            ? parsed.arguments
            : {};
          if (!toolName) {
            const out = jsonResponse({ error: "invalid_request", message: "Field 'name' (tool name) is required." }, 400, cors);
            res.writeHead(out.status, out.headers);
            res.end(out.body);
            return;
          }
          rpcPayload = {
            jsonrpc: "2.0",
            id: crypto.randomUUID(),
            method: "tools/call",
            params: { name: toolName, arguments: toolArgs },
          };
        }

        const proxyReqId = crypto.randomUUID();
        const proxyPromise = new Promise((resolve, reject) => {
          const timer = setTimeout(() => {
            pending.delete(proxyReqId);
            reject(new Error("Timed out waiting for ORION Android device"));
          }, FORWARD_TIMEOUT_MS);
          pending.set(proxyReqId, { resolve, reject, timer });
        });

        const sent = sendWsText(
          activeDeviceSocket,
          JSON.stringify({
            type: "http_request",
            requestId: proxyReqId,
            method: "POST",
            path: "/mcp",
            query: {},
            headers: {
              ...headersObj,
              "content-type": "application/json",
              accept: "application/json",
            },
            body: JSON.stringify(rpcPayload),
          })
        );
        if (!sent) {
          const entry = pending.get(proxyReqId);
          if (entry) {
            clearTimeout(entry.timer);
            pending.delete(proxyReqId);
          }
          const out = jsonResponse({ error: "bridge_unavailable", message: "Android bridge unavailable." }, 502, cors);
          res.writeHead(out.status, out.headers);
          res.end(out.body);
          return;
        }

        try {
          const reply = await proxyPromise;
          const status = Number(reply.statusCode) || 200;
          res.writeHead(status, { ...cors, "Content-Type": "application/json; charset=utf-8", "X-Orion-Public-Gateway": "node-edge" });
          res.end(String(reply.body ?? ""));
        } catch (err) {
          const out = jsonResponse({ error: "gateway_timeout", message: String(err.message || "Gateway timeout") }, 504, cors);
          res.writeHead(out.status, out.headers);
          res.end(out.body);
        }
        return;
      }

      // 3. Offline standalone Web Cloud Mode (full OAuth 2.1, RFC 7591, Discovery, and Cloud MCP)
      if (!deviceConnected) {
        const handled = await mcpCore.handleRequest({
          method: req.method,
          pathname: parsedUrl.pathname,
          query: queryObj,
          headers: headersObj,
          body: bodyStr,
          origin,
          configuredSecret: bridgeSecret,
          deviceConnected: false,
          deviceInfo: deviceMeta,
        });
        if (handled) {
          res.writeHead(handled.status, { ...handled.headers, "X-Orion-Public-Gateway": "node-edge" });
          res.end(handled.status === 204 || handled.status === 202 ? undefined : handled.body);
          return;
        }
        res.writeHead(404, { "Content-Type": "application/json; charset=utf-8" });
        res.end(JSON.stringify({ error: "Not found", path: parsedUrl.pathname }));
        return;
      }

      // 4. Online Android Device Bridge forwarding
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

    socket.on("end", onDisconnect);
    socket.on("close", onDisconnect);
    socket.on("error", onDisconnect);
  });

  return server;
}

if (import.meta.url === `file://${process.argv[1]}`) {
  const srv = createOrionGatewayServer();
  srv.listen(PORT, "0.0.0.0", () => {
    console.log(`[ORION Web & MCP Gateway] Listening on 0.0.0.0:${PORT} (bridge auth: ${BRIDGE_SECRET ? "enabled" : "open"})`);
  });
}
