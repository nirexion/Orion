import assert from "node:assert/strict";
import crypto from "node:crypto";
import test from "node:test";
import { Client } from "@modelcontextprotocol/sdk/client/index.js";
import { StreamableHTTPClientTransport } from "@modelcontextprotocol/sdk/client/streamableHttp.js";
import WebSocket from "ws";
import { createOrionServer } from "../dist/server.js";

function createPkce() {
  const verifier = crypto.randomBytes(32).toString("base64url");
  const challenge = crypto.createHash("sha256").update(verifier).digest("base64url");
  return { verifier, challenge };
}

async function startServer(configOverrides = {}) {
  const ctx = createOrionServer({
    heartbeatSweepMs: 0,
    config: {
      publicBaseUrl: "http://127.0.0.1",
      allowedCorsOrigins: ["http://127.0.0.1"],
      defaultCommandTimeoutMs: 250,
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

async function setupUserAndDevice(srv, email, deviceName) {
  const user = srv.authService.registerUser({ email, password: "StrongProviderPassword!1" });
  const pairing = srv.authService.createPairingSession(user.user.userId, { deviceName });
  const paired = srv.authService.completePairingSession({
    pairingId: pairing.pairingId,
    pairingCode: pairing.pairingCode,
    challengeNonce: pairing.challengeNonce,
    model: "Pixel 9",
    androidVersion: "16",
  });
  return { user: user.user, userToken: user.access_token, deviceId: pairing.deviceId, deviceToken: paired.access_token };
}

async function connectSimulatedAndroid(srv, deviceToken, options = {}) {
  const ws = new WebSocket(srv.wsUrl, {
    headers: { Authorization: `Bearer ${deviceToken}` },
  });
  await new Promise((resolve) => ws.once("open", resolve));
  ws.on("message", (raw) => {
    const msg = JSON.parse(raw.toString("utf8"));
    if (msg.type === "command.dispatch" && !options.ignoreCommands) {
      ws.send(
        JSON.stringify({
          v: 1,
          type: "command.result",
          id: msg.id,
          ts: Date.now(),
          nonce: `res_${msg.id}_${Date.now()}`,
          payload: {
            ok: true,
            data: {
              handled_by: "android_engine",
              tool: msg.payload.tool,
              args: msg.payload.args,
            },
            durationMs: 7,
          },
        })
      );
    }
  });
  if (options.capabilities) {
    ws.send(
      JSON.stringify({
        v: 1,
        type: "capabilities.report",
        id: `cap_${Date.now()}`,
        ts: Date.now(),
        nonce: `cap_nonce_${crypto.randomBytes(8).toString("hex")}`,
        payload: options.capabilities,
      })
    );
    await new Promise((r) => setTimeout(r, 25));
  }
  return ws;
}

async function oauthPkceFlow(srv, { clientName, redirectUri, userId, deviceId, scopes }) {
  // Real HTTP Dynamic Client Registration
  const regRes = await fetch(`${srv.baseUrl}/oauth/register`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ client_name: clientName, redirect_uris: [redirectUri] }),
  });
  assert.equal(regRes.status, 201, `DCR failed for ${clientName}`);
  const client = await regRes.json();

  const pkce = createPkce();
  const code = srv.oauth.issueAuthorizationCode({
    clientId: client.client_id,
    redirectUri,
    codeChallenge: pkce.challenge,
    codeChallengeMethod: "S256",
    userId,
    deviceId,
    scopes,
  });

  const tokenRes = await fetch(`${srv.baseUrl}/oauth/token`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      grant_type: "authorization_code",
      code,
      client_id: client.client_id,
      redirect_uri: redirectUri,
      code_verifier: pkce.verifier,
    }),
  });
  assert.equal(tokenRes.status, 200, `Token exchange failed for ${clientName}`);
  return tokenRes.json();
}

test("Provider Compatibility Registry: metadata, snippets, and explicit consumer-mobile / transport rejections", async () => {
  const srv = await startServer();
  try {
    const res = await fetch(`${srv.baseUrl}/v1/integrations/providers`);
    assert.equal(res.status, 200);
    const body = await res.json();
    assert.equal(body.role, "mcp_device_capability_provider");
    const ids = body.providers.map((p) => p.providerId).sort();
    assert.deepEqual(ids, ["chatgpt", "claude", "gemini", "other_mcp"]);

    for (const p of body.providers) {
      assert.ok(p.providerName && p.clientHost && p.compatibilityStatus);
      assert.ok(Array.isArray(p.supportedTransports) && p.supportedTransports.length >= 1);
      assert.ok(Array.isArray(p.connectionInstructions) && p.connectionInstructions.length >= 3);
      assert.ok(p.endpointConfig?.mcpEndpoint.endsWith("/mcp"));
      assert.ok(p.endpointConfig?.providerSnippet?.snippet);
    }

    // Consumer Gemini mobile must be flagged as incompatible (UNSUPPORTED_MCP_CLIENT)
    const geminiMobile = await fetch(`${srv.baseUrl}/v1/integrations/check-client`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ providerId: "gemini", surface: "mobile_consumer" }),
    });
    assert.equal(geminiMobile.status, 400);
    const gmBody = await geminiMobile.json();
    assert.equal(gmBody.compatible, false);
    assert.equal(gmBody.errorCode, "UNSUPPORTED_MCP_CLIENT");

    // Legacy SSE rejected for Gemini (Streamable HTTP required)
    const geminiSse = await fetch(`${srv.baseUrl}/v1/integrations/check-client`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ providerId: "gemini", transport: "sse" }),
    });
    assert.equal(geminiSse.status, 400);
    assert.equal((await geminiSse.json()).errorCode, "UNSUPPORTED_MCP_CLIENT");

    // stdio transport rejected for remote gateway
    const stdioCheck = await fetch(`${srv.baseUrl}/v1/integrations/check-client`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ providerId: "other_mcp", transport: "stdio" }),
    });
    assert.equal(stdioCheck.status, 400);
    assert.equal((await stdioCheck.json()).errorCode, "UNSUPPORTED_MCP_CLIENT");

    // Unsupported MCP protocol version rejected
    const badVer = await fetch(`${srv.baseUrl}/v1/integrations/check-client`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ providerId: "chatgpt", protocolVersion: "2099-01-01" }),
    });
    assert.equal(badVer.status, 400);
    assert.equal((await badVer.json()).errorCode, "UNSUPPORTED_MCP_CLIENT");

    // Valid Streamable HTTP web surface accepted
    const validChatGpt = await fetch(`${srv.baseUrl}/v1/integrations/check-client`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        providerId: "chatgpt",
        surface: "web",
        transport: "streamable-http",
        protocolVersion: "2025-06-18",
      }),
    });
    assert.equal(validChatGpt.status, 200);
    assert.equal((await validChatGpt.json()).compatible, true);
  } finally {
    await srv.close();
  }
});

test("ChatGPT provider harness: OAuth 2.1 DCR + PKCE, Streamable HTTP, execution, session listing & individual revocation", async () => {
  const srv = await startServer();
  let ws;
  let client;
  try {
    const owner = await setupUserAndDevice(srv, "chatgpt@nirexion.test", "ChatGPT Pixel");
    ws = await connectSimulatedAndroid(srv, owner.deviceToken, {
      capabilities: { accessibilityEnabled: true, notificationsGranted: true, androidSdk: 36 },
    });

    const tokens = await oauthPkceFlow(srv, {
      clientName: "ChatGPT Custom Connector",
      redirectUri: "https://chatgpt.com/connector_platform_oauth_redirect",
      userId: owner.user.userId,
      deviceId: owner.deviceId,
      scopes: ["device:read", "device:actions", "device:ui", "device:sensitive"],
    });

    const transport = new StreamableHTTPClientTransport(new URL(srv.mcpUrl), {
      requestInit: { headers: { Authorization: `Bearer ${tokens.access_token}` } },
    });
    client = new Client({ name: "ChatGPT", version: "1.0.0" });
    await client.connect(transport);

    const listed = await client.listTools();
    assert.equal(listed.tools.length, 14);
    assert.ok(listed.tools.every((t) => t.inputSchema && t.inputSchema.type === "object"));

    const info = await client.callTool({ name: "device_get_info", arguments: {} });
    assert.equal(info.isError, false);
    assert.equal(info.structuredContent.status, "completed");

    // Verify provider compatibility MCP resource
    const compatRes = await client.readResource({ uri: "orion://providers/compatibility" });
    const compatJson = JSON.parse(compatRes.contents[0].text);
    assert.equal(compatJson.providers.length, 4);

    // Active session appears with providerId === "chatgpt"
    const sessRes = await fetch(`${srv.baseUrl}/v1/integrations/sessions?deviceId=${owner.deviceId}`, {
      headers: { Authorization: `Bearer ${owner.userToken}` },
    });
    assert.equal(sessRes.status, 200);
    const sessBody = await sessRes.json();
    assert.equal(sessBody.activeSessions.length, 1);
    assert.equal(sessBody.activeSessions[0].providerId, "chatgpt");
    const sid = sessBody.activeSessions[0].sessionId;

    // Terminate that specific session via Connection Management API
    const delRes = await fetch(`${srv.baseUrl}/v1/integrations/sessions/${sid}`, {
      method: "DELETE",
      headers: { Authorization: `Bearer ${owner.userToken}` },
    });
    assert.equal(delRes.status, 200);
    assert.equal((await delRes.json()).status, "terminated");

    // Subsequent call on terminated session must fail with 404
    const afterTerm = await fetch(srv.mcpUrl, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${tokens.access_token}`,
        "Mcp-Session-Id": sid,
      },
      body: JSON.stringify({ jsonrpc: "2.0", id: 2, method: "tools/list", params: {} }),
    });
    assert.equal(afterTerm.status, 404);
  } finally {
    await client?.close().catch(() => {});
    if (ws && ws.readyState === WebSocket.OPEN) ws.close();
    await srv.close();
  }
});

test("Gemini provider harness: live Android permission reflection (Accessibility off -> denied, on -> allowed)", async () => {
  const srv = await startServer();
  let ws;
  let client;
  try {
    const owner = await setupUserAndDevice(srv, "gemini@nirexion.test", "Gemini Pixel");
    // Accessibility initially DISABLED on Android device
    ws = await connectSimulatedAndroid(srv, owner.deviceToken, {
      capabilities: { accessibilityEnabled: false, notificationsGranted: true, androidSdk: 35 },
    });

    const tokens = await oauthPkceFlow(srv, {
      clientName: "Gemini CLI",
      redirectUri: "http://127.0.0.1/gemini-callback",
      userId: owner.user.userId,
      deviceId: owner.deviceId,
      scopes: ["device:read", "device:actions", "device:ui", "device:sensitive"],
    });

    // Tool discovery REST API must reflect real JSON schemas and missing accessibility permission
    const toolsRes = await fetch(`${srv.baseUrl}/v1/mcp/tools?deviceId=${owner.deviceId}`, {
      headers: { Authorization: `Bearer ${owner.userToken}` },
    });
    assert.equal(toolsRes.status, 200);
    const toolsBody = await toolsRes.json();
    assert.equal(toolsBody.deviceContext.online, true);
    assert.equal(toolsBody.deviceContext.hasPermissionSnapshot, true);
    const scrollTool = toolsBody.tools.find((t) => t.name === "device_scroll");
    const batteryTool = toolsBody.tools.find((t) => t.name === "device_get_battery");
    assert.equal(scrollTool.availability.available, false);
    assert.equal(scrollTool.availability.status, "missing_permission");
    assert.ok(scrollTool.availability.missingPermissions.includes("android:accessibility_service"));
    assert.equal(batteryTool.availability.available, true);
    assert.equal(scrollTool.inputSchema.type, "object");

    const transport = new StreamableHTTPClientTransport(new URL(srv.mcpUrl), {
      requestInit: { headers: { Authorization: `Bearer ${tokens.access_token}` } },
    });
    client = new Client({ name: "Gemini CLI", version: "1.0.0" });
    await client.connect(transport);

    // Calling device_scroll while Accessibility is off returns canonical PERMISSION_DENIED
    const denied = await client.callTool({ name: "device_scroll", arguments: { direction: "down" } });
    assert.equal(denied.isError, true);
    assert.equal(denied.structuredContent.error.integration_code, "PERMISSION_DENIED");
    assert.equal(denied.structuredContent.error.code, "ACCESSIBILITY_REQUIRED");

    // Device reports Accessibility enabled
    ws.send(
      JSON.stringify({
        v: 1,
        type: "capabilities.report",
        id: "cap_enable",
        ts: Date.now(),
        nonce: "cap_enable_nonce_123456",
        payload: { accessibilityEnabled: true, androidSdk: 35 },
      })
    );
    await new Promise((r) => setTimeout(r, 25));

    const allowed = await client.callTool({ name: "device_scroll", arguments: { direction: "down" } });
    assert.equal(allowed.isError, false);
    assert.equal(allowed.structuredContent.status, "completed");

    await transport.terminateSession();
  } finally {
    await client?.close().catch(() => {});
    if (ws && ws.readyState === WebSocket.OPEN) ws.close();
    await srv.close();
  }
});

test("Claude provider harness: OAuth 2.1 remote connector, T2 approval, and grant revocation closing active sessions", async () => {
  const srv = await startServer();
  let ws;
  let client;
  try {
    const owner = await setupUserAndDevice(srv, "claude@nirexion.test", "Claude Pixel");
    ws = await connectSimulatedAndroid(srv, owner.deviceToken, {
      capabilities: { accessibilityEnabled: true, androidSdk: 36 },
    });

    const tokens = await oauthPkceFlow(srv, {
      clientName: "Claude Remote MCP",
      redirectUri: "https://claude.ai/api/mcp/auth_callback",
      userId: owner.user.userId,
      deviceId: owner.deviceId,
      scopes: ["device:read", "device:actions", "device:ui", "device:sensitive"],
    });

    const transport = new StreamableHTTPClientTransport(new URL(srv.mcpUrl), {
      requestInit: { headers: { Authorization: `Bearer ${tokens.access_token}` } },
    });
    client = new Client({ name: "Claude", version: "1.0.0" });
    await client.connect(transport);

    // T2 operation must pause for confirmation
    const tap = await client.callTool({ name: "device_tap", arguments: { text: "Confirm" } });
    assert.equal(tap.isError, false);
    assert.equal(tap.structuredContent.status, "awaiting_approval");

    const sessRes = await fetch(`${srv.baseUrl}/v1/integrations/sessions?deviceId=${owner.deviceId}`, {
      headers: { Authorization: `Bearer ${owner.userToken}` },
    });
    const sessBody = await sessRes.json();
    assert.equal(sessBody.activeSessions[0].providerId, "claude");
    const grantId = sessBody.activeSessions[0].grantId;

    // Revoke grant — must revoke token AND close active MCP session immediately
    const revokeRes = await fetch(`${srv.baseUrl}/v1/integrations/grants/${grantId}/revoke`, {
      method: "POST",
      headers: { Authorization: `Bearer ${owner.userToken}` },
    });
    assert.equal(revokeRes.status, 200);
    const revokeBody = await revokeRes.json();
    assert.equal(revokeBody.status, "revoked");
    assert.equal(revokeBody.closedMcpSessions, 1);

    // Token is immediately rejected with AUTHENTICATION_FAILURE
    const afterRevoke = await fetch(srv.mcpUrl, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${tokens.access_token}`,
      },
      body: JSON.stringify({ jsonrpc: "2.0", id: 1, method: "initialize", params: {} }),
    });
    assert.equal(afterRevoke.status, 401);
    assert.equal((await afterRevoke.json()).error, "AUTHENTICATION_FAILURE");
  } finally {
    await client?.close().catch(() => {});
    if (ws && ws.readyState === WebSocket.OPEN) ws.close();
    await srv.close();
  }
});

test("Other MCP client harness: all 6 canonical error classes and cross-user isolation", async () => {
  const srv = await startServer({ defaultCommandTimeoutMs: 120 });
  let ws;
  let client;
  try {
    const owner = await setupUserAndDevice(srv, "other@nirexion.test", "Other Pixel");
    const otherUser = await setupUserAndDevice(srv, "intruder@nirexion.test", "Intruder Pixel");

    // 1. AUTHENTICATION_FAILURE (missing / bad token)
    const noAuth = await fetch(srv.mcpUrl, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ jsonrpc: "2.0", id: 1, method: "initialize", params: {} }),
    });
    assert.equal(noAuth.status, 401);
    assert.equal((await noAuth.json()).error, "AUTHENTICATION_FAILURE");

    const badAuth = await fetch(srv.mcpUrl, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: "Bearer not-a-real-token" },
      body: JSON.stringify({ jsonrpc: "2.0", id: 1, method: "initialize", params: {} }),
    });
    assert.equal(badAuth.status, 401);
    assert.equal((await badAuth.json()).error, "AUTHENTICATION_FAILURE");

    // Authorize via /v1/integrations/authorize management API
    const authRes = await fetch(`${srv.baseUrl}/v1/integrations/authorize`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${owner.userToken}`,
      },
      body: JSON.stringify({
        deviceId: owner.deviceId,
        clientName: "MCP Inspector Agent",
        redirectUri: "http://127.0.0.1/callback",
        scopes: ["device:read"],
      }),
    });
    assert.equal(authRes.status, 201);
    const tokens = await authRes.json();

    // 2. UNSUPPORTED_MCP_CLIENT on initialize with unsupported protocolVersion
    const badProto = await fetch(srv.mcpUrl, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${tokens.access_token}`,
      },
      body: JSON.stringify({
        jsonrpc: "2.0",
        id: 1,
        method: "initialize",
        params: { protocolVersion: "2020-01-01", capabilities: {}, clientInfo: { name: "Old", version: "0.1" } },
      }),
    });
    assert.equal(badProto.status, 400);
    const badProtoBody = await badProto.json();
    assert.equal(badProtoBody.error.data.error, "UNSUPPORTED_MCP_CLIENT");

    // Connect official MCP SDK client while Android is offline
    const transport = new StreamableHTTPClientTransport(new URL(srv.mcpUrl), {
      requestInit: { headers: { Authorization: `Bearer ${tokens.access_token}` } },
    });
    client = new Client({ name: "MCP Inspector Agent", version: "1.0.0" });
    await client.connect(transport);

    // 3. DEVICE_OFFLINE
    const offline = await client.callTool({ name: "device_get_info", arguments: {} });
    assert.equal(offline.isError, true);
    assert.equal(offline.structuredContent.error.integration_code, "DEVICE_OFFLINE");
    assert.equal(offline.structuredContent.error.retryable, true);

    // 4. PERMISSION_DENIED (missing OAuth scope)
    const noScope = await client.callTool({ name: "device_launch_app", arguments: { package_name: "com.android.settings" } });
    assert.equal(noScope.isError, true);
    assert.equal(noScope.structuredContent.error.integration_code, "PERMISSION_DENIED");

    // 5. TOOL_UNAVAILABLE (unimplemented / blocked shell tool)
    const unavailable = await client.callTool({ name: "device_exec_shell", arguments: { cmd: "whoami" } });
    assert.equal(unavailable.isError, true);

    // 6. EXECUTION_TIMEOUT (device online but does not respond)
    ws = await connectSimulatedAndroid(srv, owner.deviceToken, { ignoreCommands: true });
    const timedOut = await client.callTool({ name: "device_get_battery", arguments: {} });
    assert.equal(timedOut.isError, true);
    assert.equal(timedOut.structuredContent.error.integration_code, "EXECUTION_TIMEOUT");
    assert.equal(timedOut.structuredContent.error.retryable, true);

    // Cross-user isolation: intruder cannot see owner's live permission snapshot via /v1/mcp/tools
    const intruderTools = await fetch(`${srv.baseUrl}/v1/mcp/tools?deviceId=${owner.deviceId}`, {
      headers: { Authorization: `Bearer ${otherUser.userToken}` },
    });
    assert.equal(intruderTools.status, 200);
    assert.equal((await intruderTools.json()).deviceContext, null);

    // Cross-user isolation: intruder cannot read owner's device capabilities
    const intruderCaps = await fetch(`${srv.baseUrl}/v1/devices/${owner.deviceId}/capabilities`, {
      headers: { Authorization: `Bearer ${otherUser.userToken}` },
    });
    assert.equal(intruderCaps.status, 404);

    // Cross-user isolation: intruder cannot terminate owner's MCP session
    const intruderDel = await fetch(`${srv.baseUrl}/v1/integrations/sessions/${transport.sessionId}`, {
      method: "DELETE",
      headers: { Authorization: `Bearer ${otherUser.userToken}` },
    });
    assert.equal(intruderDel.status, 403);

    await transport.terminateSession();
  } finally {
    await client?.close().catch(() => {});
    if (ws && ws.readyState === WebSocket.OPEN) ws.close();
    await srv.close();
  }
});
