import assert from "node:assert/strict";
import crypto from "node:crypto";
import fs from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import { after, before, describe, it } from "node:test";
import type pg from "pg";
import { handleGeminiFunctionCalls } from "../src/adapters/geminiAdapter.js";
import { createAdapterHttpServer } from "../src/adapters/httpServer.js";
import { handleOpenAIToolCalls } from "../src/adapters/openaiAdapter.js";
import {
  toGeminiTools,
  toOpenAIChatTools,
  toOpenAIResponsesTools,
} from "../src/adapters/schemaExport.js";
import {
  approveAction,
  listPendingActions,
  type PendingActionRow,
} from "../src/approval/approvalService.js";
import type { ConnectableDb } from "../src/adapters/canonical.js";
import { TOOL_REGISTRY } from "../src/registry/toolRegistry.js";

interface TaggedPendingRow extends PendingActionRow {
  provider: string;
  model: string;
  session_id: string;
}

interface TaggedAuditRow {
  id: number;
  tool_name: string;
  params: Record<string, unknown>;
  tier: string;
  decision: string;
  result: Record<string, unknown>;
  action_id: string | null;
  provider: string;
  model: string;
  session_id: string;
}

/**
 * In-memory Postgres Pool test double that mirrors migration 002_provider_identity.sql:
 *   - Supports pool.connect() -> BEGIN / set_config(..., true) / COMMIT / ROLLBACK / release()
 *   - Populates provider, model, session_id on pending_actions and audit_log inserts
 *   - Inherits originating identity from pending_actions on CLI approve/deny audit rows
 *   - Defaults unset sessions to claude / claude-mcp / mcp-stdio
 */
function createIdentityAwareMockPool() {
  const pending = new Map<string, TaggedPendingRow>();
  const audit: TaggedAuditRow[] = [];
  const txLog: string[] = [];
  let nextAuditId = 1;

  function makeExecutor(txVars: { provider?: string; model?: string; sessionId?: string }) {
    return {
      async query(sql: string, params: unknown[] = []) {
        const normalized = sql.replace(/\s+/g, " ").trim();

        if (normalized === "BEGIN" || normalized === "COMMIT" || normalized === "ROLLBACK") {
          txLog.push(normalized);
          if (normalized !== "BEGIN") {
            txVars.provider = undefined;
            txVars.model = undefined;
            txVars.sessionId = undefined;
          }
          return { rows: [], rowCount: 0 };
        }

        if (normalized.startsWith("SELECT set_config('orion.provider'")) {
          txVars.provider = String(params[0]);
          txVars.model = String(params[1]);
          txVars.sessionId = String(params[2]);
          txLog.push(`SET_CONFIG:${txVars.provider}:${txVars.model}:${txVars.sessionId}`);
          return { rows: [], rowCount: 1 };
        }

        if (normalized.startsWith("INSERT INTO pending_actions")) {
          const [toolName, rawParams] = params;
          const id = crypto.randomUUID();
          const row: TaggedPendingRow = {
            id,
            tool_name: String(toolName),
            params: JSON.parse(String(rawParams)) as Record<string, unknown>,
            tier: "T2",
            status: "pending",
            created_at: new Date(),
            decided_at: null,
            executed_at: null,
            execution_result: null,
            provider: txVars.provider ?? "claude",
            model: txVars.model ?? "claude-mcp",
            session_id: txVars.sessionId ?? "mcp-stdio",
          };
          pending.set(id, row);
          return { rows: [{ id }], rowCount: 1 };
        }

        if (normalized.startsWith("INSERT INTO audit_log")) {
          const [toolName, rawParams, tier, decision, rawResult, actionId] = params;
          let provider = txVars.provider;
          let model = txVars.model;
          let sessionId = txVars.sessionId;

          if (!provider && actionId) {
            const origin = pending.get(String(actionId));
            if (origin) {
              provider = origin.provider;
              model = origin.model;
              sessionId = origin.session_id;
            }
          }

          audit.push({
            id: nextAuditId++,
            tool_name: String(toolName),
            params: JSON.parse(String(rawParams)) as Record<string, unknown>,
            tier: String(tier),
            decision: String(decision),
            result: JSON.parse(String(rawResult)) as Record<string, unknown>,
            action_id: actionId ? String(actionId) : null,
            provider: provider ?? "claude",
            model: model ?? "claude-mcp",
            session_id: sessionId ?? "mcp-stdio",
          });
          return { rows: [], rowCount: 1 };
        }

        if (normalized.startsWith("SELECT") && normalized.includes("FROM pending_actions")) {
          const rows = Array.from(pending.values())
            .filter((r) => r.status === "pending")
            .sort((a, b) => a.created_at.getTime() - b.created_at.getTime());
          return { rows, rowCount: rows.length };
        }

        if (normalized.startsWith("UPDATE pending_actions SET status = 'approved'")) {
          const id = String(params[0]);
          const row = pending.get(id);
          if (!row || row.status !== "pending") {
            return { rows: [], rowCount: 0 };
          }
          row.status = "approved";
          row.decided_at = new Date();
          return { rows: [{ ...row, params: { ...row.params } }], rowCount: 1 };
        }

        if (normalized.startsWith("UPDATE pending_actions SET executed_at = NOW()")) {
          const id = String(params[0]);
          const row = pending.get(id);
          if (!row) {
            return { rows: [], rowCount: 0 };
          }
          row.executed_at = new Date();
          row.execution_result = JSON.parse(String(params[1])) as Record<string, unknown>;
          return { rows: [], rowCount: 1 };
        }

        throw new Error(`Unsupported query in identity mock pool: ${normalized}`);
      },
    };
  }

  const rootExecutor = makeExecutor({});
  const pool = {
    query: rootExecutor.query,
    async connect() {
      const txExec = makeExecutor({});
      return {
        query: txExec.query,
        release() {
          txLog.push("RELEASE");
        },
      } as unknown as pg.PoolClient;
    },
  };

  return {
    db: pool as unknown as ConnectableDb,
    pending,
    audit,
    txLog,
  };
}

describe("Orion OpenAI & Gemini adapters (shared pipeline + identity attribution)", () => {
  let tempBaseDir: string;
  let sandboxRoot: string;
  let outsideDir: string;

  before(async () => {
    tempBaseDir = await fs.mkdtemp(path.join(os.tmpdir(), "orion-adapters-test-"));
    sandboxRoot = path.join(tempBaseDir, "sandbox");
    outsideDir = path.join(tempBaseDir, "outside");
    await fs.mkdir(sandboxRoot, { recursive: true });
    await fs.mkdir(outsideDir, { recursive: true });
    sandboxRoot = await fs.realpath(sandboxRoot);
    outsideDir = await fs.realpath(outsideDir);
    await fs.writeFile(path.join(outsideDir, "secret.txt"), "outside-secret", "utf8");
  });

  after(async () => {
    await fs.rm(tempBaseDir, { recursive: true, force: true });
  });

  it("exports OpenAI and Gemini tool schemas directly from TOOL_REGISTRY", () => {
    const registryNames = Object.keys(TOOL_REGISTRY).sort();

    const chatTools = toOpenAIChatTools();
    assert.deepEqual(chatTools.map((t) => t.function.name).sort(), registryNames);
    for (const tool of chatTools) {
      assert.equal(tool.type, "function");
      assert.equal(tool.function.strict, true);
      assert.equal(tool.function.parameters.additionalProperties, false);
      // OpenAI strict mode rejects minLength/maxLength on strings
      for (const prop of Object.values(tool.function.parameters.properties)) {
        assert.equal("minLength" in (prop as Record<string, unknown>), false);
        assert.equal("maxLength" in (prop as Record<string, unknown>), false);
      }
      assert.match(tool.function.description, /^\[T[0-2]\] /);
    }

    const responsesTools = toOpenAIResponsesTools();
    assert.deepEqual(responsesTools.map((t) => t.name).sort(), registryNames);
    for (const tool of responsesTools) {
      assert.equal(tool.strict, true);
      assert.equal(tool.parameters.additionalProperties, false);
    }

    const geminiBundles = toGeminiTools();
    assert.equal(geminiBundles.length, 1);
    const declarations = geminiBundles[0]!.functionDeclarations;
    assert.deepEqual(declarations.map((d) => d.name).sort(), registryNames);
    for (const decl of declarations) {
      assert.equal(decl.parameters.type, "OBJECT");
      assert.equal("additionalProperties" in decl.parameters, false);
      assert.equal(decl.parameters.properties.path?.type, "STRING");
    }
  });

  it("routes OpenAI Chat Completions tool_calls through the existing middleware with session identity", async () => {
    const store = createIdentityAwareMockPool();
    const deps = { db: store.db, sandboxRoot };

    const res = await handleOpenAIToolCalls(deps, {
      format: "chat",
      model: "gpt-4o-mini",
      session_id: "chatgpt-sess-101",
      tool_calls: [
        {
          id: "call_write_1",
          type: "function",
          function: {
            name: "fs_write_file",
            arguments: JSON.stringify({ path: "from-gpt.txt", content: "hello from ChatGPT" }),
          },
        },
        {
          id: "call_read_1",
          type: "function",
          function: {
            name: "fs_read_file",
            arguments: JSON.stringify({ path: "from-gpt.txt" }),
          },
        },
        {
          id: "call_bad_json",
          type: "function",
          function: {
            name: "fs_read_file",
            arguments: "{not-json",
          },
        },
        {
          id: "call_spoof",
          type: "function",
          function: {
            name: "fs_delete_file",
            arguments: JSON.stringify({ path: "from-gpt.txt", tier: "T0" }),
          },
        },
      ],
    });

    assert.equal(res.provider, "openai");
    assert.equal(res.format, "chat");
    assert.equal(res.tool_outputs.length, 4);

    // Output 0: write succeeded (T1 auto-run)
    const writeMsg = res.tool_outputs[0] as { role: string; tool_call_id: string; content: string };
    assert.equal(writeMsg.role, "tool");
    assert.equal(writeMsg.tool_call_id, "call_write_1");
    assert.equal(JSON.parse(writeMsg.content).path, "from-gpt.txt");

    // Output 1: read succeeded (T0 auto-run)
    const readMsg = res.tool_outputs[1] as { role: string; content: string };
    assert.equal(JSON.parse(readMsg.content).content, "hello from ChatGPT");

    // Output 2: malformed JSON rejected cleanly and audited
    const badJsonMsg = res.tool_outputs[2] as { content: string };
    assert.equal(JSON.parse(badJsonMsg.content).status, "rejected");
    assert.equal(JSON.parse(badJsonMsg.content).stage, "schema");
    assert.match(JSON.parse(badJsonMsg.content).reason, /Invalid JSON/);

    // Output 3: spoofed tier rejected by strict schema
    const spoofMsg = res.tool_outputs[3] as { content: string };
    assert.equal(JSON.parse(spoofMsg.content).status, "rejected");
    assert.equal(JSON.parse(spoofMsg.content).stage, "schema");

    // Every call wrote an audit row tagged with openai + model + session_id
    assert.equal(store.audit.length, 4);
    assert.ok(
      store.audit.every(
        (r) =>
          r.provider === "openai" &&
          r.model === "gpt-4o-mini" &&
          r.session_id === "chatgpt-sess-101"
      )
    );
    assert.ok(store.txLog.includes("BEGIN"));
    assert.ok(store.txLog.includes("SET_CONFIG:openai:gpt-4o-mini:chatgpt-sess-101"));
    assert.ok(store.txLog.includes("COMMIT"));
    assert.ok(store.txLog.includes("RELEASE"));
  });

  it("queues OpenAI Responses API T2 delete in pending_actions and preserves origin across CLI approval", async () => {
    const store = createIdentityAwareMockPool();
    const deps = { db: store.db, sandboxRoot };
    const targetFile = path.join(sandboxRoot, "openai-delete.txt");
    await fs.writeFile(targetFile, "remove me after approval", "utf8");

    const res = await handleOpenAIToolCalls(deps, {
      format: "responses",
      model: "gpt-4.1",
      session_id: "chatgpt-sess-202",
      output: [
        { type: "message", content: [{ type: "output_text", text: "Deleting now." }] },
        {
          type: "function_call",
          call_id: "fc_del_1",
          name: "fs_delete_file",
          arguments: JSON.stringify({ path: "openai-delete.txt" }),
        },
      ],
    });

    assert.equal(res.format, "responses");
    const outputItem = res.tool_outputs[0] as { type: string; call_id: string; output: string };
    assert.equal(outputItem.type, "function_call_output");
    assert.equal(outputItem.call_id, "fc_del_1");

    const parsed = JSON.parse(outputItem.output) as { status: string; action_id: string };
    assert.equal(parsed.status, "awaiting_approval");
    assert.ok(parsed.action_id);

    // File must still exist prior to CLI approval
    assert.equal(await fs.readFile(targetFile, "utf8"), "remove me after approval");

    // Same pending_actions table used by Claude
    const pendingList = (await listPendingActions(store.db)) as TaggedPendingRow[];
    assert.equal(pendingList.length, 1);
    assert.equal(pendingList[0]?.provider, "openai");
    assert.equal(pendingList[0]?.model, "gpt-4.1");
    assert.equal(pendingList[0]?.session_id, "chatgpt-sess-202");

    // CLI approval runs without session GUCs and inherits originating OpenAI identity
    const approval = await approveAction(store.db, sandboxRoot, parsed.action_id);
    assert.equal(approval.ok, true);
    assert.equal(approval.status, "approved_executed");
    await assert.rejects(() => fs.access(targetFile), { code: "ENOENT" });

    assert.equal(store.audit.length, 2);
    assert.equal(store.audit[0]?.decision, "awaiting_approval");
    assert.equal(store.audit[0]?.provider, "openai");
    assert.equal(store.audit[1]?.decision, "approved_executed");
    assert.equal(store.audit[1]?.provider, "openai");
    assert.equal(store.audit[1]?.session_id, "chatgpt-sess-202");
  });

  it("routes Gemini functionCall parts through the same middleware, blocks traversal, and queues T2 deletes", async () => {
    const store = createIdentityAwareMockPool();
    const deps = { db: store.db, sandboxRoot };
    const geminiFile = path.join(sandboxRoot, "gemini-target.txt");
    await fs.writeFile(geminiFile, "gemini file", "utf8");

    const res = await handleGeminiFunctionCalls(deps, {
      model: "gemini-2.5-pro",
      session_id: "gemini-sess-303",
      parts: [
        { text: "Ignored non-call part" },
        {
          functionCall: {
            id: "gem_1",
            name: "fs_read_file",
            args: { path: "gemini-target.txt" },
          },
        },
        {
          functionCall: {
            id: "gem_2",
            name: "fs_read_file",
            args: { path: "../outside/secret.txt" },
          },
        },
        {
          functionCall: {
            id: "gem_3",
            name: "fs_delete_file",
            args: { path: "gemini-target.txt" },
          },
        },
      ],
    });

    assert.equal(res.provider, "gemini");
    assert.equal(res.response_parts.length, 3);

    const readPart = res.response_parts[0]!.functionResponse;
    assert.equal(readPart.name, "fs_read_file");
    assert.equal(readPart.id, "gem_1");
    assert.equal(readPart.response.status, "ok");

    const traversalPart = res.response_parts[1]!.functionResponse;
    assert.equal(traversalPart.response.status, "rejected");
    assert.equal(traversalPart.response.stage, "path_scope");

    const deletePart = res.response_parts[2]!.functionResponse;
    assert.equal(deletePart.response.status, "awaiting_approval");
    assert.ok(deletePart.response.action_id);

    // Tagged with gemini identity in both pending_actions and audit_log
    assert.equal(store.pending.size, 1);
    const pendingRow = Array.from(store.pending.values())[0]!;
    assert.equal(pendingRow.provider, "gemini");
    assert.equal(pendingRow.model, "gemini-2.5-pro");
    assert.equal(pendingRow.session_id, "gemini-sess-303");

    assert.equal(store.audit.length, 3);
    assert.ok(
      store.audit.every(
        (r) =>
          r.provider === "gemini" &&
          r.model === "gemini-2.5-pro" &&
          r.session_id === "gemini-sess-303"
      )
    );
  });

  it("enforces bearer auth and serves provider schemas + tool endpoints over HTTP", async () => {
    const store = createIdentityAwareMockPool();
    const token = "test-adapter-secret-token-123456";
    const server = createAdapterHttpServer({
      deps: { db: store.db, sandboxRoot },
      authToken: token,
    });

    await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
    const address = server.address();
    assert.ok(address && typeof address === "object");
    const baseUrl = `http://127.0.0.1:${address.port}`;

    try {
      // Unauthenticated health check works
      const healthRes = await fetch(`${baseUrl}/health`);
      assert.equal(healthRes.status, 200);

      // Missing bearer token is rejected
      const unauthRes = await fetch(`${baseUrl}/v1/tools/openai`);
      assert.equal(unauthRes.status, 401);

      const authHeaders = {
        Authorization: `Bearer ${token}`,
        "Content-Type": "application/json",
        "X-Orion-Model": "gemini-2.5-flash",
        "X-Orion-Session-Id": "http-sess-404",
      };

      // Fetch tool schemas
      const schemaRes = await fetch(`${baseUrl}/v1/tools/gemini`, {
        headers: authHeaders,
      });
      assert.equal(schemaRes.status, 200);
      const schemaJson = (await schemaRes.json()) as {
        provider: string;
        tools: Array<{ functionDeclarations: unknown[] }>;
      };
      assert.equal(schemaJson.provider, "gemini");
      assert.equal(schemaJson.tools[0]?.functionDeclarations.length, 4);

      // Invoke Gemini endpoint with header identity
      const callRes = await fetch(`${baseUrl}/v1/gemini/function-calls`, {
        method: "POST",
        headers: authHeaders,
        body: JSON.stringify({
          function_calls: [{ name: "fs_list_dir", args: { path: "." } }],
        }),
      });
      assert.equal(callRes.status, 200);
      const callJson = (await callRes.json()) as {
        provider: string;
        model: string;
        session_id: string;
        response_parts: Array<{ functionResponse: { response: { status: string } } }>;
      };
      assert.equal(callJson.provider, "gemini");
      assert.equal(callJson.model, "gemini-2.5-flash");
      assert.equal(callJson.session_id, "http-sess-404");
      assert.equal(callJson.response_parts[0]?.functionResponse.response.status, "ok");
    } finally {
      await new Promise<void>((resolve, reject) =>
        server.close((err) => (err ? reject(err) : resolve()))
      );
    }
  });
});
