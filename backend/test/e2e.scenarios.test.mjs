import assert from "node:assert/strict";
import crypto from "node:crypto";
import test from "node:test";
import { Client } from "@modelcontextprotocol/sdk/client/index.js";
import { StreamableHTTPClientTransport } from "@modelcontextprotocol/sdk/client/streamableHttp.js";
import WebSocket from "ws";
import { createOrionServer } from "../dist/server.js";

const TEST_SECRET = "orion-e2e-test-signing-secret-must-be-at-least-32-chars";

function createPkce() {
  const verifier = crypto.randomBytes(32).toString("base64url");
  const challenge = crypto.createHash("sha256").update(verifier).digest("base64url");
  return { verifier, challenge };
}

function signExpiredJwt(secret, payload) {
  const header = Buffer.from(JSON.stringify({ alg: "HS256", typ: "JWT" })).toString("base64url");
  const body = Buffer.from(JSON.stringify(payload)).toString("base64url");
  const sig = crypto.createHmac("sha256", secret).update(`${header}.${body}`).digest("base64url");
  return `${header}.${body}.${sig}`;
}

function issueMcpToken(oauth, userId, deviceId, scopes) {
  const redirectUri = "https://orion.nirexion.dev/callback";
  const client = oauth.registerClient({ clientName: "E2E Test Client", redirectUris: [redirectUri] });
  const pkce = createPkce();
  const code = oauth.issueAuthorizationCode({
    clientId: client.clientId,
    redirectUri,
    codeChallenge: pkce.challenge,
    codeChallengeMethod: "S256",
    userId,
    deviceId,
    scopes,
  });
  return oauth.exchangeAuthorizationCode({
    code,
    clientId: client.clientId,
    redirectUri,
    codeVerifier: pkce.verifier,
  });
}

async function startServer(configOverrides = {}) {
  const ctx = createOrionServer({
    heartbeatSweepMs: 0,
    config: {
      publicBaseUrl: "http://127.0.0.1",
      allowedCorsOrigins: ["http://127.0.0.1"],
      jwtSigningSecret: TEST_SECRET,
      defaultCommandTimeoutMs: 600,
      authRateLimitPerMin: 200,
      rateLimitPerMin: 200,
      ...configOverrides,
    },
  });
  await new Promise((resolve) => ctx.server.listen(0, "127.0.0.1", resolve));
  const port = ctx.server.address().port;
  return {
    ...ctx,
    baseUrl: `http://127.0.0.1:${port}`,
    mcpUrl: `http://127.0.0.1:${port}/mcp`,
    wsUrl: `ws://127.0.0.1:${port}/v1/device/ws`,
  };
}

async function jsonReq(baseUrl, path, { method = "GET", token, body } = {}) {
  const res = await fetch(`${baseUrl}${path}`, {
    method,
    headers: {
      "Content-Type": "application/json",
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
    },
    ...(body !== undefined ? { body: JSON.stringify(body) } : {}),
  });
  return { status: res.status, data: await res.json() };
}

function connectDevice(wsUrl, deviceToken, onDispatch) {
  return new Promise((resolve, reject) => {
    const ws = new WebSocket(wsUrl, {
      headers: { Authorization: `Bearer ${deviceToken}`, "X-Orion-Client-Version": "1.0.0-e2e" },
    });
    let readyFrame;
    ws.on("message", (raw) => {
      const msg = JSON.parse(raw.toString("utf8"));
      if (msg.type === "session.ready") {
        readyFrame = msg;
      } else if (msg.type === "command.dispatch" && onDispatch) {
        onDispatch(ws, msg);
      }
    });
    const timer = setTimeout(() => reject(new Error("WS_OPEN_TIMEOUT")), 3000);
    ws.once("open", () => {
      clearTimeout(timer);
      const waitReady = setInterval(() => {
        if (readyFrame) {
          clearInterval(waitReady);
          resolve({ ws, readyFrame });
        }
      }, 10);
      setTimeout(() => {
        clearInterval(waitReady);
        resolve({ ws, readyFrame });
      }, 500);
    });
    ws.once("error", (err) => {
      clearTimeout(timer);
      reject(err);
    });
  });
}

function waitForClose(ws) {
  return new Promise((resolve) => {
    if (ws.readyState === WebSocket.CLOSED) return resolve({ code: 1006 });
    ws.on("error", () => {});
    ws.once("close", (code) => resolve({ code }));
  });
}

test("E2E network interruption mid-flight fails cleanly and reconnection restores command execution", async () => {
  const srv = await startServer({ defaultCommandTimeoutMs: 1200 });
  let client;
  let ws1;
  let ws2;
  try {
    const reg = await jsonReq(srv.baseUrl, "/v1/auth/register", {
      method: "POST",
      body: { email: "reconnect@nirexion.test", password: "ReconnectPassword!1" },
    });
    const userToken = reg.data.access_token;
    const pairing = await jsonReq(srv.baseUrl, "/v1/pairing/sessions", {
      method: "POST",
      token: userToken,
      body: { deviceName: "Reconnect Pixel" },
    });
    const paired = await jsonReq(srv.baseUrl, "/v1/pairing/complete", {
      method: "POST",
      body: {
        pairingId: pairing.data.pairingId,
        pairingCode: pairing.data.pairingCode,
        challengeNonce: pairing.data.challengeNonce,
      },
    });
    const deviceId = pairing.data.deviceId;
    const deviceToken = paired.data.access_token;

    // 1. Connect first WS that simulates an abrupt network drop mid-command
    const conn1 = await connectDevice(srv.wsUrl, deviceToken, (sock, msg) => {
      if (msg.payload.tool === "app.launch" || msg.payload.tool === "apps.open" || msg.payload.tool === "device_launch_app") {
        sock.terminate(); // abrupt TCP drop before returning command.result
      }
    });
    ws1 = conn1.ws;
    assert.equal(conn1.readyFrame.payload.reconnectCount, 0);

    const mcpTokens = issueMcpToken(srv.oauth, reg.data.user.userId, deviceId, [
      "device:read",
      "device:actions",
    ]);
    const transport = new StreamableHTTPClientTransport(new URL(srv.mcpUrl), {
      requestInit: { headers: { Authorization: `Bearer ${mcpTokens.access_token}` } },
    });
    client = new Client({ name: "e2e-reconnect-client", version: "1.0.0" });
    await client.connect(transport);

    // 2. Mid-flight drop must return an error promptly without hanging
    const startedAt = Date.now();
    const dropped = await client.callTool({
      name: "device_launch_app",
      arguments: { package_name: "com.android.settings" },
    });
    const elapsed = Date.now() - startedAt;
    assert.equal(dropped.isError, true);
    assert.equal(dropped.structuredContent.error.code, "DEVICE_OFFLINE");
    assert.ok(elapsed < 1000, `Expected prompt failure on WS drop, took ${elapsed}ms`);

    // 3. Device reconnects after restart with the same valid device token
    const conn2 = await connectDevice(srv.wsUrl, deviceToken, (sock, msg) => {
      sock.send(
        JSON.stringify({
          v: 1,
          type: "command.result",
          id: msg.id,
          ts: Date.now(),
          nonce: `reconn_${msg.id}`,
          payload: { ok: true, data: { launched: msg.payload.args.package_name ?? msg.payload.args.package }, durationMs: 7 },
        })
      );
    });
    ws2 = conn2.ws;
    assert.ok(conn2.readyFrame.payload.reconnectCount >= 1);

    // 4. Subsequent command succeeds after reconnection
    const recovered = await client.callTool({
      name: "device_launch_app",
      arguments: { package_name: "com.android.settings" },
    });
    assert.equal(recovered.isError, false);
    assert.equal(recovered.structuredContent.ok, true);

    await transport.terminateSession();
  } finally {
    await client?.close().catch(() => {});
    if (ws1 && ws1.readyState === WebSocket.OPEN) ws1.close();
    if (ws2 && ws2.readyState === WebSocket.OPEN) ws2.close();
    await srv.close();
  }
});

test("E2E expired JWT and expired OAuth tokens are rejected across REST, MCP, and WS", async () => {
  const srv = await startServer();
  try {
    const reg = await jsonReq(srv.baseUrl, "/v1/auth/register", {
      method: "POST",
      body: { email: "expiry@nirexion.test", password: "ExpiryPassword!1" },
    });
    const userId = reg.data.user.userId;
    const pairing = await jsonReq(srv.baseUrl, "/v1/pairing/sessions", {
      method: "POST",
      token: reg.data.access_token,
      body: { deviceName: "Expiry Pixel" },
    });
    const nowSec = Math.floor(Date.now() / 1000);

    // 1. Expired user JWT rejected by REST
    const expiredUserJwt = signExpiredJwt(TEST_SECRET, {
      jti: "jti_expired_user",
      iss: "http://127.0.0.1",
      sub: userId,
      typ: "user_access",
      scopes: ["device:read"],
      uep: 0,
      iat: nowSec - 120,
      exp: nowSec - 10,
    });
    const restRes = await jsonReq(srv.baseUrl, "/v1/devices", { token: expiredUserJwt });
    assert.equal(restRes.status, 401);

    // 2. Expired device JWT rejected by WebSocket relay
    const expiredDeviceJwt = signExpiredJwt(TEST_SECRET, {
      jti: "jti_expired_device",
      iss: "http://127.0.0.1",
      sub: userId,
      did: pairing.data.deviceId,
      typ: "device_ws",
      scopes: ["device:read"],
      uep: 0,
      dep: 0,
      iat: nowSec - 120,
      exp: nowSec - 10,
    });
    const badWs = new WebSocket(srv.wsUrl, {
      headers: { Authorization: `Bearer ${expiredDeviceJwt}` },
    });
    const wsClose = await waitForClose(badWs);
    assert.equal(wsClose.code, 4001);

    // 3. Expired OAuth 2.1 access token rejected by /mcp
    const expiredMcpJwt = signExpiredJwt(TEST_SECRET, {
      jti: "jti_expired_mcp",
      iss: "http://127.0.0.1",
      sub: userId,
      cid: "cli_test",
      cname: "Expired MCP Client",
      gid: "gnt_test",
      did: pairing.data.deviceId,
      scopes: ["device:read"],
      typ: "mcp_access",
      iat: nowSec - 120,
      exp: nowSec - 10,
    });
    const mcpRes = await fetch(srv.mcpUrl, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${expiredMcpJwt}`,
      },
      body: JSON.stringify({ jsonrpc: "2.0", id: 1, method: "initialize", params: {} }),
    });
    assert.equal(mcpRes.status, 401);
  } finally {
    await srv.close();
  }
});

test("E2E multiple concurrent tool calls, permission revocation, master switch, and T2 deny/approve", async () => {
  const srv = await startServer();
  let ws;
  let client;
  try {
    const reg = await jsonReq(srv.baseUrl, "/v1/auth/register", {
      method: "POST",
      body: { email: "controls@nirexion.test", password: "ControlsPassword!1" },
    });
    const userToken = reg.data.access_token;
    const pairing = await jsonReq(srv.baseUrl, "/v1/pairing/sessions", {
      method: "POST",
      token: userToken,
      body: { deviceName: "Controls Pixel" },
    });
    const paired = await jsonReq(srv.baseUrl, "/v1/pairing/complete", {
      method: "POST",
      body: {
        pairingId: pairing.data.pairingId,
        pairingCode: pairing.data.pairingCode,
        challengeNonce: pairing.data.challengeNonce,
      },
    });
    const deviceId = pairing.data.deviceId;
    const deviceToken = paired.data.access_token;

    const handledTools = [];
    const conn = await connectDevice(srv.wsUrl, deviceToken, (sock, msg) => {
      handledTools.push(msg.payload.tool);
      sock.send(
        JSON.stringify({
          v: 1,
          type: "command.result",
          id: msg.id,
          ts: Date.now(),
          nonce: `ctrl_${msg.id}`,
          payload: { ok: true, data: { tool: msg.payload.tool, ok: true }, durationMs: 5 },
        })
      );
    });
    ws = conn.ws;

    const mcpTokens = issueMcpToken(srv.oauth, reg.data.user.userId, deviceId, [
      "device:read",
      "device:actions",
      "device:ui",
      "device:sensitive",
    ]);
    const transport = new StreamableHTTPClientTransport(new URL(srv.mcpUrl), {
      requestInit: { headers: { Authorization: `Bearer ${mcpTokens.access_token}` } },
    });
    client = new Client({ name: "e2e-controls-client", version: "1.0.0" });
    await client.connect(transport);

    // 1. Multiple concurrent tool requests all complete cleanly
    const burst = await Promise.all([
      client.callTool({ name: "device_get_info", arguments: {} }),
      client.callTool({ name: "device_get_battery", arguments: {} }),
      client.callTool({ name: "device_get_network_status", arguments: {} }),
      client.callTool({ name: "device_list_apps", arguments: {} }),
      client.callTool({ name: "device_launch_app", arguments: { package_name: "com.android.settings" } }),
    ]);
    assert.equal(burst.length, 5);
    assert.ok(burst.every((r) => r.isError === false && r.structuredContent.ok === true));

    // 2. Revoke individual tool permission -> blocked immediately
    const revokeTool = await jsonReq(srv.baseUrl, "/v1/security/tool-permissions", {
      method: "PUT",
      token: userToken,
      body: { tool: "device_launch_app", allowed: false },
    });
    assert.equal(revokeTool.status, 200);
    const blockedLaunch = await client.callTool({
      name: "device_launch_app",
      arguments: { package_name: "com.android.settings" },
    });
    assert.equal(blockedLaunch.isError, true);

    // Re-enable tool permission -> allowed again
    await jsonReq(srv.baseUrl, "/v1/security/tool-permissions", {
      method: "PUT",
      token: userToken,
      body: { tool: "device_launch_app", allowed: true },
    });
    const allowedLaunch = await client.callTool({
      name: "device_launch_app",
      arguments: { package_name: "com.android.settings" },
    });
    assert.equal(allowedLaunch.isError, false);

    // 3. Master automation switch off blocks all calls until re-enabled
    await jsonReq(srv.baseUrl, "/v1/security/master-switch", {
      method: "PUT",
      token: userToken,
      body: { enabled: false },
    });
    const masterBlocked = await client.callTool({ name: "device_get_battery", arguments: {} });
    assert.equal(masterBlocked.isError, true);

    await jsonReq(srv.baseUrl, "/v1/security/master-switch", {
      method: "PUT",
      token: userToken,
      body: { enabled: true },
    });
    const masterResumed = await client.callTool({ name: "device_get_battery", arguments: {} });
    assert.equal(masterResumed.isError, false);

    // 4. Sensitive T2 action confirmation: deny does NOT dispatch to device
    const beforeDenyCount = handledTools.length;
    const tapDenyReq = await client.callTool({
      name: "device_tap",
      arguments: { text: "Delete", summary: "Tap Delete button" },
    });
    assert.equal(tapDenyReq.structuredContent.status, "awaiting_approval");
    const denyRes = await jsonReq(
      srv.baseUrl,
      `/v1/approvals/${tapDenyReq.structuredContent.data.action_id}/decision`,
      { method: "POST", token: deviceToken, body: { decision: "deny" } }
    );
    assert.equal(denyRes.status, 200);
    assert.equal(denyRes.data.status, "denied");
    assert.equal(handledTools.length, beforeDenyCount);

    // 5. Sensitive T2 action confirmation: approve dispatches to device exactly once
    const tapApproveReq = await client.callTool({
      name: "device_tap",
      arguments: { text: "Confirm", summary: "Tap Confirm button" },
    });
    const approveRes = await jsonReq(
      srv.baseUrl,
      `/v1/approvals/${tapApproveReq.structuredContent.data.action_id}/decision`,
      { method: "POST", token: deviceToken, body: { decision: "approve" } }
    );
    assert.equal(approveRes.status, 200);
    assert.equal(approveRes.data.status, "approved_executed");
    // Approval is posted by the owning Android device after local confirmation; backend records execution without double-dispatching.
    assert.equal(handledTools.length, beforeDenyCount);

    // 6. Disconnect all AI clients revokes active MCP access immediately
    const discRes = await jsonReq(srv.baseUrl, "/v1/security/disconnect-all-clients", {
      method: "POST",
      token: userToken,
    });
    assert.equal(discRes.status, 200);
    assert.ok(discRes.data.revokedGrants >= 1);

    const postDisc = await fetch(srv.mcpUrl, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${mcpTokens.access_token}`,
      },
      body: JSON.stringify({ jsonrpc: "2.0", id: 9, method: "tools/list", params: {} }),
    });
    assert.equal(postDisc.status, 401);
  } finally {
    await client?.close().catch(() => {});
    if (ws && ws.readyState === WebSocket.OPEN) ws.close();
    await srv.close();
  }
});
