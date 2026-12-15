import test from "node:test";
import assert from "node:assert/strict";
import http from "node:http";
import { createAiOrchestratorMcpServer } from "./server.mjs";

/**
 * Verifies real end-to-end MCP-to-MCP federation:
 *   External AI Caller -> AI Orchestrator MCP Server -> ORION Android MCP Server
 */
test("AI Orchestrator MCP Server communicates with ORION MCP Server to run autonomous Android workflow plans", async () => {
  const orionToken = "orion_mcp_test_secret_abc";
  const aiServerSecret = "ai_orch_secret_xyz";
  const receivedOrionCalls = [];

  // Simulated local ORION Android MCP Server speaking real MCP 2025-06-18
  const mockOrionServer = http.createServer((req, res) => {
    const chunks = [];
    req.on("data", (c) => chunks.push(c));
    req.on("end", () => {
      assert.equal(req.headers.authorization, `Bearer ${orionToken}`);
      const rpc = JSON.parse(Buffer.concat(chunks).toString("utf8"));
      if (rpc.method === "notifications/initialized") {
        res.writeHead(202);
        res.end();
        return;
      }
      if (rpc.method === "initialize") {
        res.writeHead(200, { "Content-Type": "application/json", "Mcp-Session-Id": "orion-sess-42" });
        res.end(
          JSON.stringify({
            jsonrpc: "2.0",
            id: rpc.id,
            result: {
              protocolVersion: "2025-06-18",
              capabilities: { tools: {} },
              serverInfo: { name: "orion-android-mcp", version: "2.1.0" },
            },
          })
        );
        return;
      }
      if (rpc.method === "tools/list") {
        res.writeHead(200, { "Content-Type": "application/json" });
        res.end(
          JSON.stringify({
            jsonrpc: "2.0",
            id: rpc.id,
            result: {
              tools: [
                { name: "execute_autonomous_workflow_plan", description: "Run local Android workflow plan" },
                { name: "get_device_status", description: "Android device readiness" },
                { name: "get_workflow_status", description: "Workflow telemetry" },
              ],
            },
          })
        );
        return;
      }
      if (rpc.method === "tools/call") {
        receivedOrionCalls.push(rpc.params);
        res.writeHead(200, { "Content-Type": "application/json" });
        res.end(
          JSON.stringify({
            jsonrpc: "2.0",
            id: rpc.id,
            result: {
              isError: false,
              content: [
                {
                  type: "text",
                  text: JSON.stringify({
                    workflow_id: "wf-local123",
                    state: "COMPLETED",
                    executed_steps: rpc.params.arguments?.steps?.length || 1,
                    goal: rpc.params.arguments?.goal || "",
                  }),
                },
              ],
            },
          })
        );
        return;
      }
      res.writeHead(404);
      res.end();
    });
  });

  await new Promise((r) => mockOrionServer.listen(0, "127.0.0.1", r));
  const orionPort = mockOrionServer.address().port;

  const aiServer = createAiOrchestratorMcpServer({
    orionUrl: `http://127.0.0.1:${orionPort}/mcp`,
    orionToken,
    serverSecret: aiServerSecret,
  });
  await new Promise((r) => aiServer.listen(0, "127.0.0.1", r));
  const aiPort = aiServer.address().port;
  const aiUrl = `http://127.0.0.1:${aiPort}/mcp`;

  try {
    // 1. Reject unauthenticated callers with 401
    const unauth = await fetch(aiUrl, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ jsonrpc: "2.0", id: 1, method: "initialize", params: {} }),
    });
    assert.equal(unauth.status, 401);

    // 2. Initialize AI Orchestrator MCP Server
    const init = await fetch(aiUrl, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${aiServerSecret}` },
      body: JSON.stringify({
        jsonrpc: "2.0",
        id: 1,
        method: "initialize",
        params: { protocolVersion: "2025-06-18", clientInfo: { name: "test-ai", version: "1.0" } },
      }),
    });
    assert.equal(init.status, 200);
    const initJson = await init.json();
    assert.equal(initJson.result.serverInfo.name, "orion-ai-orchestrator-mcp");

    // 3. Dispatch autonomous Android workflow -> AI MCP Server communicates with ORION MCP Server
    const dispatchRes = await fetch(aiUrl, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${aiServerSecret}` },
      body: JSON.stringify({
        jsonrpc: "2.0",
        id: 2,
        method: "tools/call",
        params: {
          name: "dispatch_autonomous_android_workflow",
          arguments: {
            workflow_name: "Check Chrome & Observe",
            goal: "Open Chrome and inspect visible screen controls",
            target_app: "Chrome",
          },
        },
      }),
    });
    assert.equal(dispatchRes.status, 200);
    const dispatchJson = await dispatchRes.json();
    assert.equal(dispatchJson.result.isError, false);
    assert.ok(dispatchJson.result.content[0].text.includes("wf-local123"));

    // Verify ORION MCP Server actually received execute_autonomous_workflow_plan with compiled steps
    assert.equal(receivedOrionCalls.length, 1);
    assert.equal(receivedOrionCalls[0].name, "execute_autonomous_workflow_plan");
    assert.ok(receivedOrionCalls[0].arguments.steps.some((s) => s.tool === "open_app" && s.arguments.app === "Chrome"));
  } finally {
    aiServer.closeAllConnections?.();
    aiServer.close();
    mockOrionServer.closeAllConnections?.();
    mockOrionServer.close();
  }
});
