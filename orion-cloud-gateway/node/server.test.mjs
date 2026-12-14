import test from "node:test";
import assert from "node:assert/strict";
import net from "node:net";
import crypto from "node:crypto";
import { createOrionGatewayServer } from "./server.mjs";

function encodeMaskedClientTextFrame(text) {
  const payload = Buffer.from(text, "utf8");
  const mask = crypto.randomBytes(4);
  const len = payload.length;
  let header;
  if (len < 126) {
    header = Buffer.alloc(6);
    header[0] = 0x81;
    header[1] = 0x80 | len;
    mask.copy(header, 2);
  } else {
    header = Buffer.alloc(8);
    header[0] = 0x81;
    header[1] = 0x80 | 126;
    header.writeUInt16BE(len, 2);
    mask.copy(header, 4);
  }
  const masked = Buffer.alloc(len);
  for (let i = 0; i < len; i++) masked[i] = payload[i] ^ mask[i & 3];
  return Buffer.concat([header, masked]);
}

function decodeServerTextFrame(buf) {
  if (buf.length < 2) return null;
  let len = buf[1] & 0x7f;
  let offset = 2;
  if (len === 126) {
    if (buf.length < 4) return null;
    len = buf.readUInt16BE(2);
    offset = 4;
  }
  if (buf.length < offset + len) return null;
  return buf.subarray(offset, offset + len).toString("utf8");
}

test("ORION Node Public Gateway serves offline website, enforces bridge secret, and forwards live HTTP over WebSocket", async () => {
  const secret = "test_gateway_secret_12345";
  const server = createOrionGatewayServer({ bridgeSecret: secret });
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  const { port } = server.address();
  const baseUrl = `http://127.0.0.1:${port}`;

  try {
    // 1. Offline website returns HTTP 200 HTML with CSP
    const offlineSite = await fetch(`${baseUrl}/`);
    assert.equal(offlineSite.status, 200);
    assert.ok(offlineSite.headers.get("content-security-policy")?.includes("frame-ancestors 'none'"));
    const offlineHtml = await offlineSite.text();
    assert.ok(offlineHtml.includes("ORION ANDROID MCP GATEWAY"));

    // 2. Offline /mcp returns 503
    const offlineMcp = await fetch(`${baseUrl}/mcp`, { method: "POST", body: "{}" });
    assert.equal(offlineMcp.status, 503);

    // 3. Reject wrong bridge secret with 401
    const badStatus = await new Promise((resolve, reject) => {
      const sock = net.connect(port, "127.0.0.1", () => {
        sock.write(
          `GET /bridge/connect HTTP/1.1\r\nHost: 127.0.0.1:${port}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\nSec-WebSocket-Version: 13\r\nX-Orion-Bridge-Secret: wrong\r\n\r\n`
        );
      });
      sock.once("data", (d) => {
        resolve(d.toString("utf8").split("\r\n")[0]);
        sock.destroy();
      });
      sock.once("error", reject);
    });
    assert.ok(badStatus.includes("401"));

    // 4. Connect valid simulated Android bridge & verify live request forwarding
    const deviceSock = await new Promise((resolve, reject) => {
      const sock = net.connect(port, "127.0.0.1", () => {
        sock.write(
          `GET /bridge/connect?device=orion-pixel HTTP/1.1\r\nHost: 127.0.0.1:${port}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\nSec-WebSocket-Version: 13\r\nX-Orion-Bridge-Secret: ${secret}\r\n\r\n`
        );
      });
      sock.once("data", (d) => {
        const line = d.toString("utf8").split("\r\n")[0];
        if (!line.includes("101")) reject(new Error(`Expected 101, got ${line}`));
        else resolve(sock);
      });
      sock.once("error", reject);
    });

    deviceSock.on("data", (chunk) => {
      const text = decodeServerTextFrame(chunk);
      if (!text) return;
      const req = JSON.parse(text);
      if (req.type === "http_request") {
        const reply = JSON.stringify({
          type: "http_response",
          requestId: req.requestId,
          statusCode: 200,
          statusText: "OK",
          contentType: "application/json; charset=utf-8",
          headers: { "Mcp-Session-Id": "sess-999" },
          body: JSON.stringify({ ok: true, echoedPath: req.path, forwardedHost: req.headers["x-forwarded-host"] }),
        });
        deviceSock.write(encodeMaskedClientTextFrame(reply));
      }
    });

    const liveResp = await fetch(`${baseUrl}/mcp`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ jsonrpc: "2.0", id: 1, method: "ping" }),
    });
    assert.equal(liveResp.status, 200);
    assert.equal(liveResp.headers.get("mcp-session-id"), "sess-999");
    const json = await liveResp.json();
    assert.equal(json.ok, true);
    assert.equal(json.echoedPath, "/mcp");

    deviceSock.destroy();
  } finally {
    server.closeAllConnections?.();
    server.close();
  }
});
