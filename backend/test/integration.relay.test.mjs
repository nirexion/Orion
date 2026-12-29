import assert from "node:assert/strict";
import test from "node:test";
import WebSocket from "ws";
import { createOrionServer } from "../dist/server.js";

async function startTestServer(configOverrides = {}) {
  const ctx = createOrionServer({
    heartbeatSweepMs: 0,
    config: {
      publicBaseUrl: "http://127.0.0.1",
      allowedCorsOrigins: ["http://127.0.0.1"],
      defaultCommandTimeoutMs: 400,
      authRateLimitPerMin: 100,
      rateLimitPerMin: 100,
      ...configOverrides,
    },
  });
  await new Promise((resolve) => ctx.server.listen(0, "127.0.0.1", resolve));
  const address = ctx.server.address();
  const port = typeof address === "object" && address ? address.port : 0;
  return {
    ...ctx,
    baseUrl: `http://127.0.0.1:${port}`,
    wsUrl: `ws://127.0.0.1:${port}/v1/device/ws`,
  };
}

async function jsonReq(baseUrl, path, { method = "GET", token, body, headers = {} } = {}) {
  const res = await fetch(`${baseUrl}${path}`, {
    method,
    headers: {
      "Content-Type": "application/json",
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...headers,
    },
    ...(body !== undefined ? { body: JSON.stringify(body) } : {}),
  });
  const data = await res.json();
  return { status: res.status, data, headers: res.headers };
}

function connectDeviceWs(wsUrl, token) {
  return new Promise((resolve, reject) => {
    const ws = new WebSocket(wsUrl, {
      headers: token ? { Authorization: `Bearer ${token}`, "X-Orion-Client-Version": "1.0.0-test" } : {},
    });
    const buffered = [];
    const onEarlyMessage = (raw) => {
      buffered.push(JSON.parse(raw.toString("utf8")));
    };
    ws.on("message", onEarlyMessage);
    const timer = setTimeout(() => reject(new Error("WS_OPEN_TIMEOUT")), 3000);
    ws.once("open", () => {
      clearTimeout(timer);
      resolve({ ws, buffered, stopBuffering: () => ws.off("message", onEarlyMessage) });
    });
    ws.once("error", (err) => {
      clearTimeout(timer);
      reject(err);
    });
  });
}

function waitForClose(ws) {
  return new Promise((resolve) => {
    if (ws.readyState === WebSocket.CLOSED) return resolve({ code: 1006, reason: "" });
    ws.on("error", () => {});
    ws.once("close", (code, reason) => resolve({ code, reason: reason.toString("utf8") }));
  });
}

test("end-to-end relay flow: auth, pairing, outbound WS, command routing, replay guard, T2 approval, revocation & isolation", async () => {
  const srv = await startTestServer();
  let ws;
  try {
    // 1. Register user A & user B
    const regA = await jsonReq(srv.baseUrl, "/v1/auth/register", {
      method: "POST",
      body: { email: "alice@nirexion.test", password: "AliceStrongPassword!1" },
    });
    assert.equal(regA.status, 201);
    assert.ok(regA.headers.get("strict-transport-security"));
    const tokenA = regA.data.access_token;

    const regB = await jsonReq(srv.baseUrl, "/v1/auth/register", {
      method: "POST",
      body: { email: "bob@nirexion.test", password: "BobStrongPassword!1" },
    });
    assert.equal(regB.status, 201);
    const tokenB = regB.data.access_token;

    // 2. Create pairing session & complete from Android
    const pairing = await jsonReq(srv.baseUrl, "/v1/pairing/sessions", {
      method: "POST",
      token: tokenA,
      body: { deviceName: "Alice Pixel" },
    });
    assert.equal(pairing.status, 201);
    const deviceId = pairing.data.deviceId;

    const completed = await jsonReq(srv.baseUrl, "/v1/pairing/complete", {
      method: "POST",
      body: {
        pairingId: pairing.data.pairingId,
        pairingCode: pairing.data.pairingCode,
        challengeNonce: pairing.data.challengeNonce,
        model: "Pixel 9 Pro",
        androidVersion: "15",
      },
    });
    assert.equal(completed.status, 200);
    const deviceToken = completed.data.access_token;

    // Pairing code reuse is rejected
    const reused = await jsonReq(srv.baseUrl, "/v1/pairing/complete", {
      method: "POST",
      body: {
        pairingId: pairing.data.pairingId,
        pairingCode: pairing.data.pairingCode,
        challengeNonce: pairing.data.challengeNonce,
      },
    });
    assert.equal(reused.status, 400);

    // 3. Reject unauthenticated outbound WS connection
    const badWs = new WebSocket(srv.wsUrl);
    const badClose = await waitForClose(badWs);
    assert.equal(badClose.code, 4001);

    // 4. Establish authenticated outbound Android WS connection
    const conn = await connectDeviceWs(srv.wsUrl, deviceToken);
    ws = conn.ws;
    const readyFrame =
      conn.buffered.find((m) => m.type === "session.ready") ??
      (await new Promise((resolve) => {
        ws.once("message", (raw) => resolve(JSON.parse(raw.toString("utf8"))));
      }));
    conn.stopBuffering();
    assert.equal(readyFrame.type, "session.ready");
    assert.equal(readyFrame.payload.deviceId, deviceId);

    // Simulate Android command executor handling command.dispatch
    ws.on("message", (raw) => {
      const msg = JSON.parse(raw.toString("utf8"));
      if (msg.type === "command.dispatch") {
        ws.send(
          JSON.stringify({
            v: 1,
            type: "command.result",
            id: msg.id,
            ts: Date.now(),
            nonce: `res_${msg.id}`,
            payload: {
              ok: true,
              data: { battery_percent: 87, network: "wifi", handledTool: msg.payload.tool },
              durationMs: 12,
            },
          })
        );
      }
    });

    // 5. Cross-user isolation: Bob cannot see or command Alice's device
    const bobRead = await jsonReq(srv.baseUrl, `/v1/devices/${deviceId}`, { token: tokenB });
    assert.equal(bobRead.status, 404);
    const bobCmd = await jsonReq(srv.baseUrl, "/v1/commands", {
      method: "POST",
      token: tokenB,
      body: { deviceId, tool: "device.get_status", args: {} },
    });
    assert.equal(bobCmd.status, 400);
    assert.equal(bobCmd.data.errorCode, "DEVICE_NOT_FOUND");

    // 6. Execute authorized T0 command with replay nonce
    const nonce = "rest-nonce-abc12345";
    const ts = Date.now();
    const cmdOk = await jsonReq(srv.baseUrl, "/v1/commands", {
      method: "POST",
      token: tokenA,
      headers: { "X-Orion-Nonce": nonce, "X-Orion-Timestamp": String(ts) },
      body: { deviceId, tool: "device.get_status", args: {} },
    });
    assert.equal(cmdOk.status, 200);
    assert.equal(cmdOk.data.ok, true);
    assert.equal(cmdOk.data.data.battery_percent, 87);

    // Verify command tracking endpoint
    const tracked = await jsonReq(srv.baseUrl, `/v1/commands/${cmdOk.data.commandId}`, { token: tokenA });
    assert.equal(tracked.status, 200);
    assert.equal(tracked.data.command.status, "completed");

    // Duplicate nonce rejected with 409 REPLAY_DETECTED
    const cmdReplay = await jsonReq(srv.baseUrl, "/v1/commands", {
      method: "POST",
      token: tokenA,
      headers: { "X-Orion-Nonce": nonce, "X-Orion-Timestamp": String(ts) },
      body: { deviceId, tool: "device.get_status", args: {} },
    });
    assert.equal(cmdReplay.status, 409);
    assert.equal(cmdReplay.data.errorCode, "REPLAY_DETECTED");

    // 7. Arbitrary remote shell command blocked
    const badTool = await jsonReq(srv.baseUrl, "/v1/commands", {
      method: "POST",
      token: tokenA,
      body: { deviceId, tool: "shell.exec", args: { cmd: "id" } },
    });
    assert.equal(badTool.status, 400);
    assert.equal(badTool.data.errorCode, "UNKNOWN_TOOL");

    // 8. T2 command enqueues approval & Android approves exactly once
    const t2 = await jsonReq(srv.baseUrl, "/v1/commands", {
      method: "POST",
      token: tokenA,
      body: {
        deviceId,
        tool: "comms.send_confirmation",
        args: { target_app: "Messages", summary: "Confirm sending reply to Alex" },
      },
    });
    assert.equal(t2.status, 200);
    assert.equal(t2.data.data.status, "awaiting_approval");
    const actionId = t2.data.data.action_id;

    const approve1 = await jsonReq(srv.baseUrl, `/v1/approvals/${actionId}/decision`, {
      method: "POST",
      token: deviceToken,
      body: { decision: "approve" },
    });
    assert.equal(approve1.status, 200);
    assert.equal(approve1.data.status, "approved_executed");

    const approve2 = await jsonReq(srv.baseUrl, `/v1/approvals/${actionId}/decision`, {
      method: "POST",
      token: deviceToken,
      body: { decision: "approve" },
    });
    assert.equal(approve2.status, 409);

    // 9. Audit log contains metadata only (no password/token/conversation leaks)
    const auditRes = await jsonReq(srv.baseUrl, "/v1/audit?limit=50", { token: tokenA });
    assert.equal(auditRes.status, 200);
    const serializedAudit = JSON.stringify(auditRes.data);
    assert.ok(!serializedAudit.includes("AliceStrongPassword!1"));
    assert.ok(!serializedAudit.includes(deviceToken));
    assert.ok(!serializedAudit.includes("Confirm sending reply to Alex"));

    const summaryRes = await jsonReq(srv.baseUrl, "/v1/audit/summary", { token: tokenA });
    assert.equal(summaryRes.status, 200);
    assert.equal(summaryRes.data.replayBlockedCount, 1);

    // 10. Revoking device immediately drops live WS connection and rejects reconnect
    const closePromise = waitForClose(ws);
    const revokeRes = await jsonReq(srv.baseUrl, `/v1/devices/${deviceId}/revoke`, {
      method: "POST",
      token: tokenA,
    });
    assert.equal(revokeRes.status, 200);
    assert.equal(revokeRes.data.closedSockets, 1);
    const revokedClose = await closePromise;
    assert.equal(revokedClose.code, 4003);

    const postRevokeWs = new WebSocket(srv.wsUrl, {
      headers: { Authorization: `Bearer ${deviceToken}` },
    });
    const postRevokeClose = await waitForClose(postRevokeWs);
    assert.equal(postRevokeClose.code, 4001);
  } finally {
    if (ws && ws.readyState === WebSocket.OPEN) ws.close();
    await srv.close();
  }
});

test("device timeout returns 504 COMMAND_TIMEOUT and rate limiting returns 429", async () => {
  const srv = await startTestServer({
    defaultCommandTimeoutMs: 120,
    authRateLimitPerMin: 5,
  });
  let ws;
  try {
    const reg = await jsonReq(srv.baseUrl, "/v1/auth/register", {
      method: "POST",
      body: { email: "timeout@nirexion.test", password: "TimeoutPassword!1" },
    });
    const token = reg.data.access_token;

    const pairing = await jsonReq(srv.baseUrl, "/v1/pairing/sessions", {
      method: "POST",
      token,
      body: { deviceName: "Slow Phone" },
    });
    const paired = await jsonReq(srv.baseUrl, "/v1/pairing/complete", {
      method: "POST",
      body: {
        pairingId: pairing.data.pairingId,
        pairingCode: pairing.data.pairingCode,
        challengeNonce: pairing.data.challengeNonce,
      },
    });
    // Connect but never respond to command.dispatch
    const slowConn = await connectDeviceWs(srv.wsUrl, paired.data.access_token);
    ws = slowConn.ws;
    slowConn.stopBuffering();
    const cmdTimeout = await jsonReq(srv.baseUrl, "/v1/commands", {
      method: "POST",
      token,
      body: { deviceId: pairing.data.deviceId, tool: "device.get_status", args: {} },
    });
    assert.equal(cmdTimeout.status, 504);
    assert.equal(cmdTimeout.data.errorCode, "COMMAND_TIMEOUT");

    // Exhaust auth rate limit (already used 3 auth/pairing calls above; next requests hit 429)
    let hit429 = false;
    for (let i = 0; i < 6; i += 1) {
      const r = await jsonReq(srv.baseUrl, "/v1/auth/login", {
        method: "POST",
        body: { email: "timeout@nirexion.test", password: "wrong" },
      });
      if (r.status === 429) {
        hit429 = true;
        break;
      }
    }
    assert.equal(hit429, true);
  } finally {
    if (ws && ws.readyState === WebSocket.OPEN) ws.close();
    await srv.close();
  }
});
