import assert from "node:assert/strict";
import crypto from "node:crypto";
import test from "node:test";
import { Client } from "@modelcontextprotocol/sdk/client/index.js";
import { StreamableHTTPClientTransport } from "@modelcontextprotocol/sdk/client/streamableHttp.js";
import WebSocket from "ws";
import { createOrionServer } from "../dist/server.js";

const EXPECTED_TOOLS = [
  "device_get_info",
  "device_get_battery",
  "device_get_network_status",
  "device_list_apps",
  "device_launch_app",
  "device_get_screen",
  "device_tap",
  "device_scroll",
  "device_type_text",
  "device_press_navigation",
  "device_list_files",
  "device_read_file",
  "device_create_file",
  "device_open_settings",
];

function createPkce() {
  const verifier = crypto.randomBytes(32).toString("base64url");
  const challenge = crypto.createHash("sha256").update(verifier).digest("base64url");
  return { verifier, challenge };
}

function issueMcpAccessToken(oauth, userId, deviceId, scopes) {
  const redirectUri = "https://orion.nirexion.dev/callback";
  const client = oauth.registerClient({ clientName: "MCP Protocol Test Client", redirectUris: [redirectUri] });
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
      defaultCommandTimeoutMs: 500,
      authRateLimitPerMin: 100,
      rateLimitPerMin: 100,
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

test("MCP protocol over Streamable HTTP: discovery, invocation, validation, permissions, T2 confirm, errors, session isolation & termination", async () => {
  const srv = await startServer();
  let ws;
  let client;
  try {
    // 1. Register user + pair Android device
    const user = srv.authService.registerUser({ email: "mcp@nirexion.test", password: "McpStrongPassword!1" });
    const pairing = srv.authService.createPairingSession(user.user.userId, { deviceName: "MCP Pixel" });
    const paired = srv.authService.completePairingSession({
      pairingId: pairing.pairingId,
      pairingCode: pairing.pairingCode,
      challengeNonce: pairing.challengeNonce,
      model: "Pixel 9",
      androidVersion: "15",
    });

    // 2. Unauthenticated /mcp request must return 401 with WWW-Authenticate metadata pointer
    const unauth = await fetch(srv.mcpUrl, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ jsonrpc: "2.0", id: 1, method: "initialize", params: {} }),
    });
    assert.equal(unauth.status, 401);
    assert.ok(unauth.headers.get("www-authenticate")?.includes("oauth-protected-resource"));

    // 3. Connect simulated Android outbound WSS executor
    ws = new WebSocket(srv.wsUrl, {
      headers: { Authorization: `Bearer ${paired.access_token}` },
    });
    await new Promise((resolve) => ws.once("open", resolve));
    ws.on("message", (raw) => {
      const msg = JSON.parse(raw.toString("utf8"));
      if (msg.type === "command.dispatch") {
        ws.send(
          JSON.stringify({
            v: 1,
            type: "command.result",
            id: msg.id,
            ts: Date.now(),
            nonce: `mcp_res_${msg.id}`,
            payload: {
              ok: true,
              data: {
                handled_by: "android_engine",
                tool: msg.payload.tool,
                args: msg.payload.args,
                battery_percent: 91,
                is_charging: false,
              },
              durationMs: 9,
            },
          })
        );
      }
    });

    // 4. Issue full-scope OAuth 2.1 token and connect official MCP SDK Client over Streamable HTTP
    const fullTokens = issueMcpAccessToken(srv.oauth, user.user.userId, pairing.deviceId, [
      "device:read",
      "device:actions",
      "device:ui",
      "device:sensitive",
    ]);
    const transport = new StreamableHTTPClientTransport(new URL(srv.mcpUrl), {
      requestInit: {
        headers: { Authorization: `Bearer ${fullTokens.access_token}` },
      },
    });
    client = new Client({ name: "orion-protocol-test", version: "1.0.0" });
    await client.connect(transport);
    assert.ok(transport.sessionId, "Streamable HTTP server must issue Mcp-Session-Id");

    // 5. Tool discovery returns ONLY the exact 14 implemented tools
    const listed = await client.listTools();
    const discoveredNames = listed.tools.map((t) => t.name).sort();
    assert.deepEqual(discoveredNames, [...EXPECTED_TOOLS].sort());

    // 6. Read-only tool invocation returns structured result
    const battery = await client.callTool({ name: "device_get_battery", arguments: {} });
    assert.equal(battery.isError, false);
    assert.equal(battery.structuredContent.ok, true);
    assert.equal(battery.structuredContent.permission_class, "read_only");
    assert.equal(battery.structuredContent.risk_tier, "T0");
    assert.equal(battery.structuredContent.data.battery_percent, 91);

    // 7. Normal tool invocation (device_create_file, device_launch_app, device_open_settings)
    const launch = await client.callTool({
      name: "device_launch_app",
      arguments: { package_name: "com.android.settings" },
    });
    assert.equal(launch.isError, false);
    assert.equal(launch.structuredContent.permission_class, "normal");
    assert.equal(launch.structuredContent.risk_tier, "T1");

    const createFile = await client.callTool({
      name: "device_create_file",
      arguments: { directory: "notes", file_name: "hello.txt", content: "hi from mcp" },
    });
    assert.equal(createFile.isError, false);

    // 8. Validation blocks path traversal, denylisted packages, and unimplemented tools
    const traversal = await client.callTool({
      name: "device_read_file",
      arguments: { path: "../../etc/passwd" },
    });
    assert.equal(traversal.isError, true);

    const blockedPkg = await client.callTool({
      name: "device_launch_app",
      arguments: { package_name: "com.nirexion.orion" },
    });
    assert.equal(blockedPkg.isError, true);

    // Unknown/shell tool must fail (never executed)
    const unknownRes = await client.callTool({ name: "device_exec_shell", arguments: { cmd: "id" } });
    assert.equal(unknownRes.isError, true);
    assert.ok(JSON.stringify(unknownRes.content).toLowerCase().includes("not found"));

    // 9. Sensitive T2 tools require explicit confirmation (never auto-execute)
    const tap = await client.callTool({
      name: "device_tap",
      arguments: { text: "Send", summary: "Tap Send button" },
    });
    assert.equal(tap.isError, false);
    assert.equal(tap.structuredContent.permission_class, "confirm_required");
    assert.equal(tap.structuredContent.status, "awaiting_approval");
    assert.ok(tap.structuredContent.data.action_id);

    const typeText = await client.callTool({
      name: "device_type_text",
      arguments: { target: "Search", text: "weather" },
    });
    assert.equal(typeText.isError, false);
    assert.equal(typeText.structuredContent.status, "awaiting_approval");

    // 10. Cross-user session hijack attempt must be rejected with 403
    const otherUser = srv.authService.registerUser({ email: "mallory@nirexion.test", password: "MalloryPassword!1" });
    const otherTokens = issueMcpAccessToken(srv.oauth, otherUser.user.userId, "dev_other", ["device:read"]);
    const hijack = await fetch(srv.mcpUrl, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${otherTokens.access_token}`,
        "Mcp-Session-Id": transport.sessionId,
      },
      body: JSON.stringify({ jsonrpc: "2.0", id: 99, method: "tools/list", params: {} }),
    });
    assert.equal(hijack.status, 403);

    // 11. Scope enforcement: read-only token cannot invoke device_launch_app
    const roTokens = issueMcpAccessToken(srv.oauth, user.user.userId, pairing.deviceId, ["device:read"]);
    const roTransport = new StreamableHTTPClientTransport(new URL(srv.mcpUrl), {
      requestInit: { headers: { Authorization: `Bearer ${roTokens.access_token}` } },
    });
    const roClient = new Client({ name: "readonly-client", version: "1.0.0" });
    await roClient.connect(roTransport);
    const denied = await roClient.callTool({
      name: "device_launch_app",
      arguments: { package_name: "com.android.settings" },
    });
    assert.equal(denied.isError, true);
    assert.equal(denied.structuredContent.error.code, "PERMISSION_MISSING");
    await roTransport.terminateSession();
    await roClient.close();

    // 12. Tool catalogue REST endpoint exposes the 14 tools and blocked ops
    const catRes = await fetch(`${srv.baseUrl}/v1/mcp/tools`);
    assert.equal(catRes.status, 200);
    const catalogue = await catRes.json();
    assert.equal(catalogue.tools.length, 14);
    assert.ok(catalogue.blockedOperations.length >= 5);

    // 13. Non-initialize POST without Mcp-Session-Id returns 400
    const noSession = await fetch(srv.mcpUrl, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${fullTokens.access_token}`,
      },
      body: JSON.stringify({ jsonrpc: "2.0", id: 2, method: "tools/list", params: {} }),
    });
    assert.equal(noSession.status, 400);

    // 14. Clean session termination via DELETE /mcp
    const sessionIdToClose = transport.sessionId;
    await transport.terminateSession();
    await client.close();
    client = undefined;

    const afterDelete = await fetch(srv.mcpUrl, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${fullTokens.access_token}`,
        "Mcp-Session-Id": sessionIdToClose,
      },
      body: JSON.stringify({ jsonrpc: "2.0", id: 3, method: "tools/list", params: {} }),
    });
    assert.equal(afterDelete.status, 404);
  } finally {
    await client?.close().catch(() => {});
    if (ws && ws.readyState === WebSocket.OPEN) ws.close();
    await srv.close();
  }
});

test("MCP tool invocation handles offline device and timeout honestly without fake results", async () => {
  const srv = await startServer({ defaultCommandTimeoutMs: 120 });
  let client;
  try {
    const user = srv.authService.registerUser({ email: "offline@nirexion.test", password: "OfflinePassword!1" });
    const pairing = srv.authService.createPairingSession(user.user.userId, { deviceName: "Offline Phone" });
    srv.authService.completePairingSession({
      pairingId: pairing.pairingId,
      pairingCode: pairing.pairingCode,
      challengeNonce: pairing.challengeNonce,
    });

    const tokens = issueMcpAccessToken(srv.oauth, user.user.userId, pairing.deviceId, ["device:read"]);
    const transport = new StreamableHTTPClientTransport(new URL(srv.mcpUrl), {
      requestInit: { headers: { Authorization: `Bearer ${tokens.access_token}` } },
    });
    client = new Client({ name: "offline-test", version: "1.0.0" });
    await client.connect(transport);

    const res = await client.callTool({ name: "device_get_info", arguments: {} });
    assert.equal(res.isError, true);
    assert.equal(res.structuredContent.ok, false);
    assert.equal(res.structuredContent.error.code, "DEVICE_OFFLINE");
    assert.deepEqual(res.structuredContent.data, {});

    await transport.terminateSession();
  } finally {
    await client?.close().catch(() => {});
    await srv.close();
  }
});
