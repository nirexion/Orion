#!/usr/bin/env node
/**
 * ORION Peer AI Orchestrator MCP Server (Zero-Dependency Node.js 22+)
 *
 * Implements the AI-to-ORION MCP federation workflow:
 *   [External AI Client / AI Server]
 *        │  MCP 2025-06-18 (Streamable HTTP)
 *        ▼
 *   [This AI Orchestrator MCP Server]
 *        │  MCP 2025-06-18 Client (JSON-RPC 2.0 + Bearer Auth + Mcp-Session-Id)
 *        ▼
 *   [ORION Android MCP Server (Local LAN or Public Cloudflare Gateway)]
 *        │
 *        ▼
 *   [Autonomous Multi-Step Workflows on Local Android System]
 *
 * Environment variables:
 *   PORT                  - HTTP listen port (default: 8790)
 *   ORION_MCP_URL         - Target ORION MCP Server URL (e.g. http://192.168.1.40:8765/mcp or https://.../mcp)
 *   ORION_MCP_TOKEN       - Bearer pairing token or OAuth access token for ORION MCP Server
 *   AI_MCP_SERVER_SECRET  - Optional Bearer token required for incoming calls to this AI MCP Server
 */

import http from "node:http";
import crypto from "node:crypto";
import {
  MCP_PROTOCOL_VERSION,
  constantTimeEqual,
  corsHeaders,
  jsonResponse,
  randomToken,
} from "../shared/mcp-edge-core.mjs";

const PORT = Number(process.env.PORT || 8790);
const DEFAULT_ORION_URL = (process.env.ORION_MCP_URL || "").trim();
const DEFAULT_ORION_TOKEN = (process.env.ORION_MCP_TOKEN || "").trim();
const DEFAULT_SERVER_SECRET = (process.env.AI_MCP_SERVER_SECRET || "").trim();
const MAX_BODY_BYTES = 256 * 1024;

/**
 * Real MCP 2025-06-18 Streamable HTTP Client that talks to ORION MCP Server.
 */
export class OrionRemoteMcpClient {
  constructor({ orionUrl, orionToken }) {
    this.orionUrl = String(orionUrl || "").trim();
    this.orionToken = String(orionToken || "").trim();
    this.sessionId = "";
    this.initialized = false;
    this.rpcSeq = 1;
  }

  updateTarget(url, token) {
    if (url && url !== this.orionUrl) {
      this.orionUrl = url.trim();
      this.sessionId = "";
      this.initialized = false;
    }
    if (token !== undefined && token !== null && String(token).trim() !== "") {
      this.orionToken = String(token).trim();
    }
  }

  async postRpc(payload) {
    if (!this.orionUrl) {
      throw new Error("ORION_MCP_URL is not configured. Provide orion_url or set ORION_MCP_URL env var.");
    }
    const headers = {
      "Content-Type": "application/json",
      Accept: "application/json, text/event-stream",
      "MCP-Protocol-Version": MCP_PROTOCOL_VERSION,
      "User-Agent": "ORION-AI-Orchestrator-MCP/1.0",
    };
    if (this.orionToken) {
      headers.Authorization = `Bearer ${this.orionToken}`;
    }
    if (this.sessionId) {
      headers["Mcp-Session-Id"] = this.sessionId;
    }

    const res = await fetch(this.orionUrl, {
      method: "POST",
      headers,
      body: JSON.stringify(payload),
    });

    const returnedSession = res.headers.get("mcp-session-id");
    if (returnedSession) this.sessionId = returnedSession;

    if (res.status === 202 || res.status === 204) {
      return { status: res.status, json: null };
    }

    const rawText = await res.text();
    let parsed = null;
    try {
      parsed = JSON.parse(rawText);
    } catch {
      const dataLine = rawText
        .split(/\r?\n/)
        .map((l) => l.trim())
        .filter((l) => l.startsWith("data:"))
        .map((l) => l.slice(5).trim())
        .filter((l) => l.startsWith("{"))
        .pop();
      if (dataLine) parsed = JSON.parse(dataLine);
    }

    if (!res.ok) {
      const errMsg = parsed?.error?.message || rawText.slice(0, 240) || `HTTP ${res.status}`;
      throw new Error(`ORION MCP Server returned HTTP ${res.status}: ${errMsg}`);
    }
    if (parsed?.error) {
      throw new Error(`ORION MCP RPC error (${parsed.error.code}): ${parsed.error.message}`);
    }
    return { status: res.status, json: parsed };
  }

  async ensureInitialized() {
    if (this.initialized && this.sessionId) return;
    await this.postRpc({
      jsonrpc: "2.0",
      id: this.rpcSeq++,
      method: "initialize",
      params: {
        protocolVersion: MCP_PROTOCOL_VERSION,
        capabilities: {},
        clientInfo: { name: "orion-ai-orchestrator-mcp", version: "1.0.0" },
      },
    });
    await this.postRpc({
      jsonrpc: "2.0",
      method: "notifications/initialized",
      params: {},
    }).catch(() => {});
    this.initialized = true;
  }

  async listOrionTools() {
    await this.ensureInitialized();
    const { json } = await this.postRpc({
      jsonrpc: "2.0",
      id: this.rpcSeq++,
      method: "tools/list",
      params: {},
    });
    return json?.result?.tools || [];
  }

  async callOrionTool(name, args = {}) {
    await this.ensureInitialized();
    const { json } = await this.postRpc({
      jsonrpc: "2.0",
      id: this.rpcSeq++,
      method: "tools/call",
      params: { name, arguments: args },
    });
    return json?.result || { content: [], isError: false };
  }
}

/**
 * Compiles a safe, structured local Android MCP workflow step plan when an AI caller
 * passes a high-level goal without explicit step definitions.
 */
export function compileAutonomousAndroidPlan(goal, targetApp = "", openUrl = "") {
  const steps = [{ tool: "get_device_status", arguments: {} }];
  if (openUrl) {
    steps.push({ tool: "open_url", arguments: { url: openUrl }, delay_ms: 800 });
  } else if (targetApp) {
    steps.push({ tool: "open_app", arguments: { app: targetApp }, delay_ms: 800 });
  } else {
    const appMatch = String(goal || "").match(/\bopen\s+([A-Za-z0-9._-]+)/i);
    if (appMatch && appMatch[1]) {
      steps.push({ tool: "open_app", arguments: { app: appMatch[1] }, delay_ms: 800 });
    }
  }
  steps.push({ tool: "get_accessibility_tree", arguments: { interactive_only: true, max_nodes: 40 }, delay_ms: 300 });
  steps.push({ tool: "observe_screen", arguments: { include_screenshot: false }, delay_ms: 200 });
  return steps;
}

const ORCHESTRATOR_TOOLS = [
  {
    name: "dispatch_autonomous_android_workflow",
    description:
      "Communicate directly with the connected ORION Android MCP Server to execute an autonomous multi-step workflow on the local Android system.",
    inputSchema: {
      type: "object",
      properties: {
        workflow_name: { type: "string", description: "Friendly name for this autonomous workflow." },
        goal: { type: "string", description: "Natural-language objective to execute autonomously on Android." },
        target_app: { type: "string", description: "Optional Android app display name or package to launch first." },
        open_url: { type: "string", description: "Optional https:// URL to open on Android." },
        steps: {
          type: "array",
          description: "Optional explicit ordered list of ORION Android MCP steps ({tool, arguments, delay_ms}).",
          items: { type: "object" },
        },
        stop_on_error: { type: "boolean", description: "Stop immediately if any Android step fails (default true)." },
        orion_url: { type: "string", description: "Optional override ORION MCP Server URL." },
        orion_token: { type: "string", description: "Optional override ORION Bearer token." },
      },
      required: ["goal"],
    },
  },
  {
    name: "inspect_orion_android_system",
    description:
      "Query the connected ORION MCP Server for live Android device readiness, foreground app, active workflow status, and current UI observation.",
    inputSchema: {
      type: "object",
      properties: {
        include_tree: { type: "boolean", description: "Also fetch interactive Accessibility UI tree nodes (default false)." },
        orion_url: { type: "string", description: "Optional override ORION MCP Server URL." },
      },
    },
  },
  {
    name: "control_orion_workflow",
    description: "Inspect status or stop an active autonomous workflow running on the local ORION Android MCP Server.",
    inputSchema: {
      type: "object",
      properties: {
        action: { type: "string", enum: ["status", "stop"], description: "Query status or immediately stop workflow." },
        workflow_id: { type: "string", description: "Optional workflow ID." },
        reason: { type: "string", description: "Optional stop reason when action='stop'." },
      },
      required: ["action"],
    },
  },
  {
    name: "list_orion_android_tools",
    description: "Discover all live MCP tools exposed by the connected ORION Android MCP Server.",
    inputSchema: { type: "object", properties: {} },
  },
  {
    name: "call_orion_android_tool",
    description: "Invoke any ORION Android MCP Server tool directly from this AI MCP Server.",
    inputSchema: {
      type: "object",
      properties: {
        tool_name: { type: "string", description: "Exact ORION MCP tool name (e.g., observe_screen, open_app, tap_element)." },
        arguments: { type: "object", description: "JSON arguments object for the ORION tool." },
      },
      required: ["tool_name"],
    },
  },
];

export function createAiOrchestratorMcpServer({
  orionUrl = DEFAULT_ORION_URL,
  orionToken = DEFAULT_ORION_TOKEN,
  serverSecret = DEFAULT_SERVER_SECRET,
} = {}) {
  const orionClient = new OrionRemoteMcpClient({ orionUrl, orionToken });
  const dispatchHistory = [];

  function isAuthorized(reqHeaders) {
    if (!serverSecret) return true;
    const auth = String(reqHeaders["authorization"] || "").trim();
    if (!auth.toLowerCase().startsWith("bearer ")) return false;
    return constantTimeEqual(auth.slice(7).trim(), serverSecret);
  }

  async function handleToolCall(toolName, args) {
    if (args.orion_url || args.orion_token) {
      orionClient.updateTarget(args.orion_url, args.orion_token);
    }

    if (toolName === "list_orion_android_tools") {
      const tools = await orionClient.listOrionTools();
      return {
        isError: false,
        content: [
          {
            type: "text",
            text: JSON.stringify(
              {
                orion_url: orionClient.orionUrl,
                tool_count: tools.length,
                tools: tools.map((t) => ({ name: t.name, description: t.description })),
              },
              null,
              2
            ),
          },
        ],
      };
    }

    if (toolName === "call_orion_android_tool") {
      const targetTool = String(args.tool_name || "").trim();
      if (!targetTool) {
        return { isError: true, content: [{ type: "text", text: "Missing required parameter 'tool_name'." }] };
      }
      const result = await orionClient.callOrionTool(targetTool, args.arguments || {});
      return result;
    }

    if (toolName === "inspect_orion_android_system") {
      const statusRes = await orionClient.callOrionTool("get_device_status", {});
      const wfRes = await orionClient.callOrionTool("get_workflow_status", {});
      const extra = {};
      if (args.include_tree) {
        extra.accessibility_tree = await orionClient.callOrionTool("get_accessibility_tree", {
          interactive_only: true,
          max_nodes: 35,
        });
      }
      return {
        isError: false,
        content: [
          {
            type: "text",
            text: JSON.stringify(
              {
                orion_url: orionClient.orionUrl,
                device_status: statusRes.content?.[0]?.text || "",
                workflow_status: wfRes.content?.[0]?.text || "",
                ...extra,
              },
              null,
              2
            ),
          },
        ],
      };
    }

    if (toolName === "control_orion_workflow") {
      const action = String(args.action || "status").toLowerCase().trim();
      if (action === "stop") {
        return orionClient.callOrionTool("stop_workflow", {
          workflow_id: args.workflow_id || "",
          reason: args.reason || "Stopped by AI Orchestrator MCP Server",
        });
      }
      return orionClient.callOrionTool("get_workflow_status", { workflow_id: args.workflow_id || "" });
    }

    if (toolName === "dispatch_autonomous_android_workflow") {
      const goal = String(args.goal || "").trim();
      if (!goal) {
        return { isError: true, content: [{ type: "text", text: "Missing required parameter 'goal'." }] };
      }
      const workflowName = String(args.workflow_name || "AI-Orchestrated Android Workflow").trim();
      const steps =
        Array.isArray(args.steps) && args.steps.length > 0
          ? args.steps
          : compileAutonomousAndroidPlan(goal, args.target_app || "", args.open_url || "");

      const orionTools = await orionClient.listOrionTools();
      const supportsPlan = orionTools.some((t) => t.name === "execute_autonomous_workflow_plan");

      const execResult = supportsPlan
        ? await orionClient.callOrionTool("execute_autonomous_workflow_plan", {
            workflow_name: workflowName,
            goal,
            steps,
            stop_on_error: args.stop_on_error !== false,
          })
        : await orionClient.callOrionTool("execute_workflow", { goal, max_steps: steps.length });

      const dispatchRecord = {
        dispatch_id: randomToken("ai_wf_", 8),
        workflow_name: workflowName,
        goal,
        orion_url: orionClient.orionUrl,
        dispatched_steps: steps.length,
        ok: !execResult.isError,
        timestamp: new Date().toISOString(),
      };
      dispatchHistory.push(dispatchRecord);
      if (dispatchHistory.length > 50) dispatchHistory.shift();

      return {
        isError: Boolean(execResult.isError),
        content: [
          {
            type: "text",
            text: JSON.stringify(
              {
                orchestrator: "orion-ai-orchestrator-mcp",
                dispatch: dispatchRecord,
                orion_result: execResult.content?.[0]?.text || "",
              },
              null,
              2
            ),
          },
        ],
      };
    }

    return { isError: true, content: [{ type: "text", text: `Unknown AI Orchestrator tool: ${toolName}` }] };
  }

  const server = http.createServer((req, res) => {
    const parsedUrl = new URL(req.url || "/", `http://${req.headers.host || `127.0.0.1:${PORT}`}`);
    const cors = corsHeaders(req.headers.origin);

    if (req.method === "OPTIONS") {
      res.writeHead(204, cors);
      res.end();
      return;
    }

    if (req.method === "GET" && parsedUrl.pathname === "/health") {
      const out = jsonResponse(
        {
          status: "online",
          server: "orion-ai-orchestrator-mcp",
          protocolVersion: MCP_PROTOCOL_VERSION,
          targetOrionMcpUrl: orionClient.orionUrl || "(not set)",
          recentDispatches: dispatchHistory.length,
        },
        200,
        cors
      );
      res.writeHead(out.status, out.headers);
      res.end(out.body);
      return;
    }

    if (parsedUrl.pathname !== "/mcp") {
      const out = jsonResponse({ error: "Not found", hint: "Send MCP 2025-06-18 POST JSON-RPC requests to /mcp" }, 404, cors);
      res.writeHead(out.status, out.headers);
      res.end(out.body);
      return;
    }

    if (!isAuthorized(req.headers)) {
      const out = jsonResponse(
        { jsonrpc: "2.0", error: { code: -32001, message: "Unauthorized: provide Authorization: Bearer <AI_MCP_SERVER_SECRET>." } },
        401,
        { ...cors, "WWW-Authenticate": 'Bearer realm="orion-ai-orchestrator-mcp"' }
      );
      res.writeHead(out.status, out.headers);
      res.end(out.body);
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
        const out = jsonResponse({ jsonrpc: "2.0", error: { code: -32013, message: "Payload exceeds 256 KB." } }, 413, cors);
        res.writeHead(out.status, out.headers);
        res.end(out.body);
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });

    req.on("end", async () => {
      if (aborted) return;
      const bodyStr = Buffer.concat(chunks).toString("utf8");
      let rpc;
      try {
        rpc = JSON.parse(bodyStr || "{}");
      } catch {
        const out = jsonResponse({ jsonrpc: "2.0", id: null, error: { code: -32700, message: "Parse error" } }, 400, cors);
        res.writeHead(out.status, out.headers);
        res.end(out.body);
        return;
      }

      const id = rpc.id ?? null;
      const method = String(rpc.method || "");
      const params = rpc.params && typeof rpc.params === "object" ? rpc.params : {};

      if (method.startsWith("notifications/")) {
        res.writeHead(202, cors);
        res.end();
        return;
      }

      if (method === "ping") {
        const out = jsonResponse({ jsonrpc: "2.0", id, result: {} }, 200, cors);
        res.writeHead(out.status, out.headers);
        res.end(out.body);
        return;
      }

      if (method === "initialize") {
        const out = jsonResponse(
          {
            jsonrpc: "2.0",
            id,
            result: {
              protocolVersion: MCP_PROTOCOL_VERSION,
              capabilities: { tools: { listChanged: false } },
              serverInfo: {
                name: "orion-ai-orchestrator-mcp",
                version: "1.0.0",
                title: "AI-to-ORION Autonomous Android Workflow MCP Server",
              },
              instructions:
                "Use dispatch_autonomous_android_workflow to send autonomous multi-step workflows to the connected ORION Android MCP Server.",
            },
          },
          200,
          { ...cors, "Mcp-Session-Id": `ai-sess-${crypto.randomUUID().slice(0, 12)}` }
        );
        res.writeHead(out.status, out.headers);
        res.end(out.body);
        return;
      }

      if (method === "tools/list") {
        const out = jsonResponse({ jsonrpc: "2.0", id, result: { tools: ORCHESTRATOR_TOOLS } }, 200, cors);
        res.writeHead(out.status, out.headers);
        res.end(out.body);
        return;
      }

      if (method === "tools/call") {
        try {
          const toolName = String(params.name || "").trim();
          const toolArgs = params.arguments && typeof params.arguments === "object" ? params.arguments : {};
          const result = await handleToolCall(toolName, toolArgs);
          const out = jsonResponse({ jsonrpc: "2.0", id, result }, 200, cors);
          res.writeHead(out.status, out.headers);
          res.end(out.body);
        } catch (err) {
          const out = jsonResponse(
            {
              jsonrpc: "2.0",
              id,
              result: {
                isError: true,
                content: [{ type: "text", text: String(err.message || "AI-to-ORION MCP call failed") }],
              },
            },
            200,
            cors
          );
          res.writeHead(out.status, out.headers);
          res.end(out.body);
        }
        return;
      }

      const out = jsonResponse({ jsonrpc: "2.0", id, error: { code: -32601, message: `Method not found: ${method}` } }, 200, cors);
      res.writeHead(out.status, out.headers);
      res.end(out.body);
    });
  });

  return server;
}

if (import.meta.url === `file://${process.argv[1]}`) {
  const srv = createAiOrchestratorMcpServer();
  srv.listen(PORT, "0.0.0.0", () => {
    console.log(
      `[AI-to-ORION Orchestrator MCP] Listening on 0.0.0.0:${PORT}/mcp -> target ORION: ${DEFAULT_ORION_URL || "(pass orion_url per call)"}`
    );
  });
}
