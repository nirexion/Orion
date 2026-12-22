import test from "node:test";
import assert from "node:assert/strict";
import net from "node:net";
import crypto from "node:crypto";
import { createOrionGatewayServer } from "./server.mjs";
import { sha256Base64Url } from "../shared/mcp-edge-core.mjs";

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

test("ORION Web App serves interactive MCP Registration UI, OAuth 2.1 PKCE, Cloud MCP, and Android WebSocket Bridge", async () => {
  const secret = "test_gateway_secret_12345";
  const server = createOrionGatewayServer({ bridgeSecret: secret });
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  const { port } = server.address();
  const baseUrl = `http://127.0.0.1:${port}`;

  let deviceSock = null;
  try {
    // 1. Web App UI returns HTTP 200 HTML with CSP and MCP Registration Hub
    const webRes = await fetch(`${baseUrl}/`);
    assert.equal(webRes.status, 200);
    assert.ok(webRes.headers.get("content-security-policy")?.includes("frame-ancestors 'none'"));
    const webHtml = await webRes.text();
    assert.ok(webHtml.includes("ORION WEB &amp; MCP HUB"));
    assert.ok(webHtml.includes("Register New MCP Client"));

    // 2. OAuth 2.1 Discovery Metadata (RFC 9728 + RFC 8414)
    const prRes = await fetch(`${baseUrl}/.well-known/oauth-protected-resource`);
    assert.equal(prRes.status, 200);
    const prJson = await prRes.json();
    assert.equal(prJson.resource, `${baseUrl}/mcp`);

    const asRes = await fetch(`${baseUrl}/.well-known/oauth-authorization-server`);
    assert.equal(asRes.status, 200);
    const asJson = await asRes.json();
    assert.equal(asJson.registration_endpoint, `${baseUrl}/oauth/register`);
    assert.deepEqual(asJson.code_challenge_methods_supported, ["S256"]);

    // 3. Unauthenticated /mcp returns 401 with WWW-Authenticate discovery header
    const unauthMcp = await fetch(`${baseUrl}/mcp`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ jsonrpc: "2.0", id: 1, method: "initialize", params: {} }),
    });
    assert.equal(unauthMcp.status, 401);
    assert.ok(unauthMcp.headers.get("www-authenticate")?.includes("resource_metadata="));

    // 4. RFC 7591 Dynamic Client Registration (Claude callback)
    const regRes = await fetch(`${baseUrl}/oauth/register`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        client_name: "Claude Android Test",
        redirect_uris: ["https://claude.ai/api/mcp/auth_callback", "https://claude.com/api/mcp/auth_callback"],
        token_endpoint_auth_method: "none",
      }),
    });
    assert.equal(regRes.status, 201);
    const regJson = await regRes.json();
    assert.ok(regJson.client_id.startsWith("orion_client_"));

    // 5. Admin /api/mcp/clients requires secret and returns registered client
    const unauthClients = await fetch(`${baseUrl}/api/mcp/clients`);
    assert.equal(unauthClients.status, 401);

    const authClients = await fetch(`${baseUrl}/api/mcp/clients`, {
      headers: { "X-Orion-Bridge-Secret": secret },
    });
    assert.equal(authClients.status, 200);
    const clientsJson = await authClients.json();
    assert.equal(clientsJson.clients.length, 1);
    assert.equal(clientsJson.clients[0].client_id, regJson.client_id);

    // 6. Full OAuth 2.1 + PKCE S256 authorization flow -> Bearer access token -> Cloud MCP calls
    const codeVerifier = "a".repeat(64);
    const codeChallenge = await sha256Base64Url(codeVerifier);
    const authPageRes = await fetch(
      `${baseUrl}/oauth/authorize?response_type=code&client_id=${encodeURIComponent(regJson.client_id)}&redirect_uri=${encodeURIComponent("https://claude.com/api/mcp/auth_callback")}&state=xyz123&code_challenge=${encodeURIComponent(codeChallenge)}&code_challenge_method=S256`
    );
    assert.equal(authPageRes.status, 200);
    const authHtml = await authPageRes.text();
    const nonceMatch = authHtml.match(/name="form_nonce" value="([^"]+)"/);
    assert.ok(nonceMatch, "Expected CSRF form_nonce in consent page");

    const approveRes = await fetch(`${baseUrl}/oauth/authorize`, {
      method: "POST",
      redirect: "manual",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body: new URLSearchParams({
        form_nonce: nonceMatch[1],
        bridge_secret: secret,
        action: "approve",
      }).toString(),
    });
    assert.equal(approveRes.status, 302);
    const redirectLocation = new URL(approveRes.headers.get("location"));
    assert.equal(redirectLocation.searchParams.get("state"), "xyz123");
    const authCode = redirectLocation.searchParams.get("code");
    assert.ok(authCode?.startsWith("orion_code_"));

    const tokenRes = await fetch(`${baseUrl}/oauth/token`, {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body: new URLSearchParams({
        grant_type: "authorization_code",
        code: authCode,
        client_id: regJson.client_id,
        redirect_uri: "https://claude.com/api/mcp/auth_callback",
        code_verifier: codeVerifier,
      }).toString(),
    });
    assert.equal(tokenRes.status, 200);
    const tokenJson = await tokenRes.json();
    assert.ok(tokenJson.access_token?.startsWith("orion_at_"));

    // 7. Authenticated standalone Cloud MCP (initialize + tools/list + queue_android_objective)
    const initRes = await fetch(`${baseUrl}/mcp`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${tokenJson.access_token}`,
      },
      body: JSON.stringify({
        jsonrpc: "2.0",
        id: 1,
        method: "initialize",
        params: { protocolVersion: "2025-06-18", capabilities: {}, clientInfo: { name: "claude", version: "1.0" } },
      }),
    });
    assert.equal(initRes.status, 200);
    const initJson = await initRes.json();
    assert.equal(initJson.result.protocolVersion, "2025-06-18");

    const queueRes = await fetch(`${baseUrl}/mcp`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${tokenJson.access_token}`,
      },
      body: JSON.stringify({
        jsonrpc: "2.0",
        id: 2,
        method: "tools/call",
        params: { name: "queue_android_objective", arguments: { objective: "Open Calendar" } },
      }),
    });
    assert.equal(queueRes.status, 200);
    const queueJson = await queueRes.json();
    assert.ok(queueJson.result.content[0].text.includes("Open Calendar"));

    // 8. Delete registered client via Web API
    const delRes = await fetch(`${baseUrl}/api/mcp/clients/${encodeURIComponent(regJson.client_id)}`, {
      method: "DELETE",
      headers: { "X-Orion-Bridge-Secret": secret },
    });
    assert.equal(delRes.status, 200);

    // 9. Reject wrong bridge secret on /bridge/connect with 401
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

    // 10. Connect valid simulated Android bridge & verify live request forwarding
    deviceSock = await new Promise((resolve, reject) => {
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

    // 11. Website Bridge Status & Objectives Lifecycle (queue -> claim -> double-claim 409 -> complete)
    const statusLiveRes = await fetch(`${baseUrl}/api/bridge/status`);
    assert.equal(statusLiveRes.status, 200);
    const statusLiveJson = await statusLiveRes.json();
    assert.equal(statusLiveJson.deviceConnected, true);
    assert.equal(statusLiveJson.deviceSlug, "orion-pixel");

    // Token revoked in step 8 must be rejected with 401
    const revokedObjRes = await fetch(`${baseUrl}/api/bridge/objectives`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${tokenJson.access_token}`,
      },
      body: JSON.stringify({ objective: "Should be denied" }),
    });
    assert.equal(revokedObjRes.status, 401);

    const createObjRes = await fetch(`${baseUrl}/api/bridge/objectives`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "X-Orion-Bridge-Secret": secret,
      },
      body: JSON.stringify({ objective: "Read latest unread SMS summary" }),
    });
    assert.equal(createObjRes.status, 201);
    const createdObj = await createObjRes.json();
    assert.equal(createdObj.status, "queued_for_android");

    const claimUnauth = await fetch(`${baseUrl}/api/bridge/objectives/${encodeURIComponent(createdObj.id)}/claim`, {
      method: "POST",
      headers: { Authorization: "Bearer invalid_token" },
    });
    assert.equal(claimUnauth.status, 401);

    const claimOk = await fetch(`${baseUrl}/api/bridge/objectives/${encodeURIComponent(createdObj.id)}/claim`, {
      method: "POST",
      headers: { "X-Orion-Bridge-Secret": secret },
    });
    assert.equal(claimOk.status, 200);
    assert.equal((await claimOk.json()).status, "in_progress");

    const doubleClaim = await fetch(`${baseUrl}/api/bridge/objectives/${encodeURIComponent(createdObj.id)}/claim`, {
      method: "POST",
      headers: { "X-Orion-Bridge-Secret": secret },
    });
    assert.equal(doubleClaim.status, 409);

    const completeOk = await fetch(`${baseUrl}/api/bridge/objectives/${encodeURIComponent(createdObj.id)}/complete`, {
      method: "POST",
      headers: { "Content-Type": "application/json", "X-Orion-Bridge-Secret": secret },
      body: JSON.stringify({ result: "Summarized 2 messages" }),
    });
    assert.equal(completeOk.status, 200);
    assert.equal((await completeOk.json()).status, "completed");

    // 12. REST-to-MCP Tool Proxy forwards live /api/bridge/tools/call over WebSocket
    const toolCallUnauth = await fetch(`${baseUrl}/api/bridge/tools/call`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ name: "get_device_status", arguments: {} }),
    });
    assert.equal(toolCallUnauth.status, 401);

    const toolCallOk = await fetch(`${baseUrl}/api/bridge/tools/call`, {
      method: "POST",
      headers: { "Content-Type": "application/json", "X-Orion-Bridge-Secret": secret },
      body: JSON.stringify({ name: "get_device_status", arguments: {} }),
    });
    assert.equal(toolCallOk.status, 200);
    const toolCallJson = await toolCallOk.json();
    assert.equal(toolCallJson.ok, true);
    assert.equal(toolCallJson.echoedPath, "/mcp");

    deviceSock.destroy();

    // 13. Offline behavior: /api/bridge/tools returns cloud fallback, /api/bridge/tools/call returns 503
    await new Promise((r) => setTimeout(r, 40));
    const offlineTools = await fetch(`${baseUrl}/api/bridge/tools`, {
      headers: { "X-Orion-Bridge-Secret": secret },
    });
    assert.equal(offlineTools.status, 200);
    const offlineToolsJson = await offlineTools.json();
    assert.equal(offlineToolsJson.deviceConnected, false);
    assert.ok(offlineToolsJson.tools.length >= 4);

    const offlineCall = await fetch(`${baseUrl}/api/bridge/tools/call`, {
      method: "POST",
      headers: { "Content-Type": "application/json", "X-Orion-Bridge-Secret": secret },
      body: JSON.stringify({ name: "get_device_status", arguments: {} }),
    });
    assert.equal(offlineCall.status, 503);
  } finally {
    deviceSock?.destroy();
    server.closeAllConnections?.();
    server.close();
  }
});
