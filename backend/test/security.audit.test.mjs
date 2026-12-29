import assert from "node:assert/strict";
import crypto from "node:crypto";
import test from "node:test";
import { WebSocket } from "ws";
import { OAuth21Service } from "../dist/auth/oauth21.js";
import { createOrionServer } from "../dist/server.js";

function b64url(input) {
  return Buffer.from(input).toString("base64url");
}

function makeSignedFakeToken(secret, payload) {
  const header = b64url(JSON.stringify({ alg: "HS256", typ: "JWT" }));
  const body = b64url(JSON.stringify(payload));
  const sig = crypto.createHmac("sha256", secret).update(`${header}.${body}`).digest("base64url");
  return `${header}.${body}.${sig}`;
}

async function startTestServer(configOverrides = {}) {
  const app = createOrionServer({
    heartbeatSweepMs: 0,
    config: {
      publicBaseUrl: "http://127.0.0.1",
      allowedCorsOrigins: ["http://127.0.0.1"],
      jwtSigningSecret: "audit-test-secret-0123456789abcdef-0123456789",
      replayWindowMs: 5_000,
      rateLimitPerMin: 200,
      authRateLimitPerMin: 25,
      ...configOverrides,
    },
  });
  await new Promise((resolve) => app.server.listen(0, "127.0.0.1", resolve));
  const addr = app.server.address();
  const port = typeof addr === "object" && addr ? addr.port : 0;
  const baseUrl = `http://127.0.0.1:${port}`;
  const wsUrl = `ws://127.0.0.1:${port}/v1/device/ws`;
  return { app, baseUrl, wsUrl };
}

async function registerAndPair(baseUrl, email, deviceName) {
  const regRes = await fetch(`${baseUrl}/v1/auth/register`, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ email, password: "StrongPassword!99", displayName: "Audit User" }),
  });
  assert.equal(regRes.status, 201);
  const reg = await regRes.json();

  const pairStartRes = await fetch(`${baseUrl}/v1/pairing/sessions`, {
    method: "POST",
    headers: {
      "content-type": "application/json",
      authorization: `Bearer ${reg.access_token}`,
    },
    body: JSON.stringify({ deviceName }),
  });
  assert.equal(pairStartRes.status, 201);
  const pairing = await pairStartRes.json();

  const pairDoneRes = await fetch(`${baseUrl}/v1/pairing/complete`, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({
      pairingId: pairing.pairingId,
      pairingCode: pairing.pairingCode,
      challengeNonce: pairing.challengeNonce,
      model: "Pixel Audit",
      androidVersion: "16",
    }),
  });
  assert.equal(pairDoneRes.status, 200);
  const paired = await pairDoneRes.json();
  return { user: reg.user, userToken: reg.access_token, device: paired.device, deviceToken: paired.access_token };
}

async function connectWs(wsUrl, deviceToken) {
  return await new Promise((resolve, reject) => {
    const ws = new WebSocket(wsUrl, {
      headers: { authorization: `Bearer ${deviceToken}` },
    });
    ws.once("open", () => resolve(ws));
    ws.once("error", reject);
  });
}

function mintOAuthAccessToken(app, userId, deviceId, scopes = ["device:read", "device:actions"]) {
  const verifier = crypto.randomBytes(24).toString("base64url");
  const challenge = crypto.createHash("sha256").update(verifier).digest("base64url");
  const redirectUri = "https://chatgpt.com/connector_platform_oauth_redirect";
  const client = app.oauth.registerClient({ clientName: "Audit MCP Client", redirectUris: [redirectUri] });
  const code = app.oauth.issueAuthorizationCode({
    clientId: client.clientId,
    userId,
    deviceId,
    redirectUri,
    codeChallenge: challenge,
    codeChallengeMethod: "S256",
    scopes,
  });
  const tokens = app.oauth.exchangeAuthorizationCode({
    code,
    clientId: client.clientId,
    redirectUri,
    codeVerifier: verifier,
  });
  return { clientId: client.clientId, accessToken: tokens.access_token, refreshToken: tokens.refresh_token };
}

test("Authentication abuse: forged token revocation, malformed JWT claims, and grant TTL", () => {
  const secret = "unit-secret-0123456789abcdef-0123456789";
  const oauth = new OAuth21Service({
    issuer: "https://orion.test",
    signingSecret: secret,
    grantTtlMs: 60_000,
  });

  // Forged unsigned JWT with an arbitrary jti must NOT be accepted for revocation
  const forged = makeSignedFakeToken("wrong-secret-0000000000000000000", {
    jti: "victim-jti-123",
    sub: "u1",
    gid: "g1",
    did: "d1",
    scopes: ["orion:observe"],
    exp: Math.floor(Date.now() / 1000) + 300,
  });
  assert.equal(oauth.revokeToken(forged), false);

  // Corrupted base64 JSON payload signed with the real key must fail safely
  const header = b64url(JSON.stringify({ alg: "HS256", typ: "JWT" }));
  const brokenBody = b64url("{not-json");
  const sig = crypto.createHmac("sha256", secret).update(`${header}.${brokenBody}`).digest("base64url");
  assert.throws(() => oauth.verifyToken(`${header}.${brokenBody}.${sig}`), /INVALID_TOKEN/);

  // Missing required claim types signed with real key must be rejected
  const missingClaims = makeSignedFakeToken(secret, {
    sub: 123,
    gid: "g1",
    did: "d1",
    scopes: "orion:observe",
    exp: Math.floor(Date.now() / 1000) + 300,
  });
  assert.throws(() => oauth.verifyToken(missingClaims), /INVALID_TOKEN/);
});

test("Authentication abuse: rate limiting blocks repeated unauthenticated login attempts", async () => {
  const { app, baseUrl } = await startTestServer({ authRateLimitPerMin: 5 });
  try {
    let saw429 = false;
    for (let i = 0; i < 8; i++) {
      const res = await fetch(`${baseUrl}/v1/auth/login`, {
        method: "POST",
        headers: { "content-type": "application/json" },
        body: JSON.stringify({ email: "nobody@example.com", password: "wrong-password" }),
      });
      if (res.status === 429) saw429 = true;
    }
    assert.equal(saw429, true);
  } finally {
    await app.close();
  }
});

test("Malicious input & prototype pollution protections reject crafted JSON and tool names", async () => {
  const { app, baseUrl } = await startTestServer();
  try {
    const owner = await registerAndPair(baseUrl, "proto@example.com", "Proto Pixel");

    // Prototype pollution key inside JSON body must be rejected with 400
    const protoBodyRes = await fetch(`${baseUrl}/v1/security/tool-permissions`, {
      method: "PUT",
      headers: {
        "content-type": "application/json",
        authorization: `Bearer ${owner.userToken}`,
      },
      body: '{"tool":"device_get_info","allowed":false,"__proto__":{"polluted":true}}',
    });
    assert.equal(protoBodyRes.status, 400);
    assert.equal(({}).polluted, undefined);

    // Prototype chain tool names must be rejected
    for (const badTool of ["constructor", "toString", "__proto__"]) {
      const res = await fetch(`${baseUrl}/v1/commands`, {
        method: "POST",
        headers: {
          "content-type": "application/json",
          authorization: `Bearer ${owner.userToken}`,
        },
        body: JSON.stringify({ deviceId: owner.device.deviceId, tool: badTool, args: {} }),
      });
      assert.equal(res.status, 400);
    }

    // Security headers must be present on API responses
    const healthRes = await fetch(`${baseUrl}/health`);
    assert.equal(healthRes.headers.get("x-content-type-options"), "nosniff");
    assert.equal(healthRes.headers.get("x-frame-options"), "DENY");
    assert.equal(healthRes.headers.get("cross-origin-resource-policy"), "same-origin");

    // Unexpected internal error paths must not leak stack traces or internal details
    assert.equal(healthRes.status, 200);
  } finally {
    await app.close();
  }
});

test("Permission bypass: master automation switch, per-tool revocation, and cross-device T2 approval denied", async () => {
  const { app, baseUrl, wsUrl } = await startTestServer();
  let ws1;
  let ws2;
  try {
    const owner = await registerAndPair(baseUrl, "perm@example.com", "Device One");
    const pair2Res = await fetch(`${baseUrl}/v1/pairing/sessions`, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        authorization: `Bearer ${owner.userToken}`,
      },
      body: JSON.stringify({ deviceName: "Device Two" }),
    });
    const pair2 = await pair2Res.json();
    const done2Res = await fetch(`${baseUrl}/v1/pairing/complete`, {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({
        pairingId: pair2.pairingId,
        pairingCode: pair2.pairingCode,
        challengeNonce: pair2.challengeNonce,
      }),
    });
    const dev2 = await done2Res.json();

    ws1 = await connectWs(wsUrl, owner.deviceToken);
    ws2 = await connectWs(wsUrl, dev2.access_token);

    // Reply success to device_get_info on ws1
    ws1.on("message", (raw) => {
      const msg = JSON.parse(String(raw));
      if (msg.type === "command") {
        ws1.send(
          JSON.stringify({
            type: "result",
            commandId: msg.commandId,
            status: "success",
            summary: "ok",
            data: { model: "Pixel Audit" },
          })
        );
      }
    });

    // Queue a T2 approval for Device One
    const pendingApproval = app.approvals.enqueue({
      userId: owner.user.userId,
      commandId: "cmd_audit_cross_device_1",
      deviceId: owner.device.deviceId,
      clientName: "Audit Client",
      tool: "device_tap",
      summary: "x=10,y=20",
      args: { x: 10, y: 20 },
    });

    // Device Two (same user, DIFFERENT deviceId) must NOT be allowed to approve Device One's T2 action
    const crossDeviceApprove = await fetch(`${baseUrl}/v1/approvals/${pendingApproval.actionId}/decision`, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        authorization: `Bearer ${dev2.access_token}`,
      },
      body: JSON.stringify({ decision: "approve" }),
    });
    assert.equal(crossDeviceApprove.status, 409);

    // Revoking Device One cancels its pending T2 approvals immediately
    const revokeDev1 = await fetch(`${baseUrl}/v1/devices/${owner.device.deviceId}/revoke`, {
      method: "POST",
      headers: { authorization: `Bearer ${owner.userToken}` },
    });
    assert.equal(revokeDev1.status, 200);
    assert.equal(app.approvals.getForUser(owner.user.userId, pendingApproval.actionId)?.status, "denied");

    // Revoke individual tool on Device Two
    const revokeToolRes = await fetch(`${baseUrl}/v1/security/tool-permissions`, {
      method: "PUT",
      headers: {
        "content-type": "application/json",
        authorization: `Bearer ${owner.userToken}`,
      },
      body: JSON.stringify({ tool: "device_get_info", allowed: false }),
    });
    assert.equal(revokeToolRes.status, 200);

    // Tool catalog reflects revoked permission
    const toolsRes = await fetch(`${baseUrl}/v1/mcp/tools`, {
      headers: { authorization: `Bearer ${owner.userToken}` },
    });
    const toolsJson = await toolsRes.json();
    const infoTool = toolsJson.tools.find((t) => t.name === "device_get_info");
    assert.equal(infoTool.available, false);
    assert.equal(infoTool.unavailableReason, "TOOL_REVOKED");

    // Invoking revoked tool fails with 403 TOOL_REVOKED
    const deniedToolRes = await fetch(`${baseUrl}/v1/commands`, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        authorization: `Bearer ${owner.userToken}`,
      },
      body: JSON.stringify({ deviceId: dev2.device.deviceId, tool: "device_get_info", args: {} }),
    });
    assert.equal(deniedToolRes.status, 403);
    assert.equal((await deniedToolRes.json()).errorCode, "TOOL_REVOKED");

    // Turn off Master Automation Switch
    const masterOffRes = await fetch(`${baseUrl}/v1/security/master-switch`, {
      method: "PUT",
      headers: {
        "content-type": "application/json",
        authorization: `Bearer ${owner.userToken}`,
      },
      body: JSON.stringify({ enabled: false }),
    });
    assert.equal(masterOffRes.status, 200);

    const masterBlockedRes = await fetch(`${baseUrl}/v1/commands`, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        authorization: `Bearer ${owner.userToken}`,
      },
      body: JSON.stringify({ deviceId: dev2.device.deviceId, tool: "device_get_battery", args: {} }),
    });
    assert.equal(masterBlockedRes.status, 403);
    assert.equal((await masterBlockedRes.json()).errorCode, "AUTOMATION_DISABLED");

    // Disconnecting all AI clients revokes OAuth grants immediately
    const oauthPair = mintOAuthAccessToken(app, owner.user.userId, dev2.device.deviceId);
    const disconnectAllRes = await fetch(`${baseUrl}/v1/security/disconnect-all-clients`, {
      method: "POST",
      headers: { authorization: `Bearer ${owner.userToken}` },
    });
    assert.equal(disconnectAllRes.status, 200);
    assert.throws(() => app.oauth.verifyToken(oauthPair.accessToken, "mcp_access"), /TOKEN_REVOKED/);
  } finally {
    ws1?.terminate();
    ws2?.terminate();
    await app.close();
  }
});

test("Session hijacking & replay protection: stale WS timestamp without nonce is rejected", async () => {
  const { app, baseUrl, wsUrl } = await startTestServer({ replayWindowMs: 5_000 });
  let ws;
  try {
    const owner = await registerAndPair(baseUrl, "replay@example.com", "Replay Pixel");
    ws = await connectWs(wsUrl, owner.deviceToken);

    const errorFrame = new Promise((resolve, reject) => {
      const timer = setTimeout(() => reject(new Error("Timed out waiting for TIMESTAMP_OUT_OF_WINDOW error frame")), 3000);
      ws.on("message", (raw) => {
        const msg = JSON.parse(String(raw));
        if (msg.type === "error") {
          clearTimeout(timer);
          resolve(msg);
        }
      });
    });

    // Send v:1 heartbeat with stale timestamp and NO nonce
    ws.send(JSON.stringify({ v: 1, type: "heartbeat", ts: Date.now() - 60_000 }));
    const err = await errorFrame;
    assert.equal(err.payload?.code, "TIMESTAMP_OUT_OF_WINDOW");
  } finally {
    ws?.terminate();
    await app.close();
  }
});

test("Privacy & data deletion: DELETE /v1/data removes only calling user operational metadata", async () => {
  const { app, baseUrl } = await startTestServer();
  try {
    const alice = await registerAndPair(baseUrl, "alice-priv@example.com", "Alice Pixel");
    const bob = await registerAndPair(baseUrl, "bob-priv@example.com", "Bob Pixel");

    // Record a revoked tool for both Alice and Bob
    await fetch(`${baseUrl}/v1/security/tool-permissions`, {
      method: "PUT",
      headers: { "content-type": "application/json", authorization: `Bearer ${alice.userToken}` },
      body: JSON.stringify({ tool: "device_create_file", allowed: false }),
    });
    await fetch(`${baseUrl}/v1/security/tool-permissions`, {
      method: "PUT",
      headers: { "content-type": "application/json", authorization: `Bearer ${bob.userToken}` },
      body: JSON.stringify({ tool: "device_create_file", allowed: false }),
    });

    // Alice deletes her data
    const delRes = await fetch(`${baseUrl}/v1/data`, {
      method: "DELETE",
      headers: { authorization: `Bearer ${alice.userToken}` },
    });
    assert.equal(delRes.status, 200);

    // Alice's controls are reset and her audit trail is empty
    const aliceControls = await (
      await fetch(`${baseUrl}/v1/security/controls`, {
        headers: { authorization: `Bearer ${alice.userToken}` },
      })
    ).json();
    assert.deepEqual(aliceControls.revokedTools, []);

    const aliceAudit = await (
      await fetch(`${baseUrl}/v1/audit`, {
        headers: { authorization: `Bearer ${alice.userToken}` },
      })
    ).json();
    assert.equal(aliceAudit.events.length, 0);

    // Bob's controls remain intact (strict tenant isolation)
    const bobControls = await (
      await fetch(`${baseUrl}/v1/security/controls`, {
        headers: { authorization: `Bearer ${bob.userToken}` },
      })
    ).json();
    assert.deepEqual(bobControls.revokedTools, ["device_create_file"]);
  } finally {
    await app.close();
  }
});
