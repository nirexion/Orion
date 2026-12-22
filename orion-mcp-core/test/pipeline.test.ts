import assert from "node:assert/strict";
import crypto from "node:crypto";
import fs from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import { after, before, describe, it } from "node:test";
import {
  approveAction,
  denyAction,
  listPendingActions,
  type PendingActionRow,
} from "../src/approval/approvalService.js";
import type { SqlClient } from "../src/db/pool.js";
import { executeWithValidation } from "../src/validation/middleware.js";

interface AuditRecord {
  id: number;
  tool_name: string;
  params: Record<string, unknown>;
  tier: string;
  decision: string;
  result: Record<string, unknown>;
  action_id: string | null;
  created_at: Date;
}

/**
 * In-memory stand-in for Postgres `SqlClient` matching the parameterized queries
 * used by middleware, approvalService, and auditLogger. Simulates atomic
 * conditional `UPDATE ... WHERE id = $1 AND status = 'pending' RETURNING *`
 * semantics for testing concurrent double-approval races.
 */
function createInMemoryDb() {
  const pending = new Map<string, PendingActionRow>();
  const audit: AuditRecord[] = [];
  let nextAuditId = 1;

  const client = {
    async query(sql: string, params: unknown[] = []) {
      const normalized = sql.replace(/\s+/g, " ").trim();

      if (normalized.startsWith("INSERT INTO audit_log")) {
        const [toolName, rawParams, tier, decision, rawResult, actionId] = params;
        const row: AuditRecord = {
          id: nextAuditId++,
          tool_name: String(toolName),
          params: JSON.parse(String(rawParams)) as Record<string, unknown>,
          tier: String(tier),
          decision: String(decision),
          result: JSON.parse(String(rawResult)) as Record<string, unknown>,
          action_id: actionId ? String(actionId) : null,
          created_at: new Date(),
        };
        audit.push(row);
        return { rows: [], rowCount: 1 };
      }

      if (normalized.startsWith("INSERT INTO pending_actions")) {
        const [toolName, rawParams] = params;
        const id = crypto.randomUUID();
        const row: PendingActionRow = {
          id,
          tool_name: String(toolName),
          params: JSON.parse(String(rawParams)) as Record<string, unknown>,
          tier: "T2",
          status: "pending",
          created_at: new Date(),
          decided_at: null,
          executed_at: null,
          execution_result: null,
        };
        pending.set(id, row);
        return { rows: [{ id }], rowCount: 1 };
      }

      if (normalized.startsWith("SELECT") && normalized.includes("FROM pending_actions")) {
        const rows = Array.from(pending.values())
          .filter((r) => r.status === "pending")
          .sort((a, b) => a.created_at.getTime() - b.created_at.getTime())
          .map((r) => ({ ...r, params: { ...r.params } }));
        return { rows, rowCount: rows.length };
      }

      if (normalized.startsWith("UPDATE pending_actions SET status = 'approved'")) {
        // Yield once so concurrent Promise.all callers actually interleave before the atomic check-and-set
        await Promise.resolve();
        const id = String(params[0]);
        const row = pending.get(id);
        if (!row || row.status !== "pending") {
          return { rows: [], rowCount: 0 };
        }
        row.status = "approved";
        row.decided_at = new Date();
        return { rows: [{ ...row, params: { ...row.params } }], rowCount: 1 };
      }

      if (normalized.startsWith("UPDATE pending_actions SET status = 'denied'")) {
        const id = String(params[0]);
        const row = pending.get(id);
        if (!row || row.status !== "pending") {
          return { rows: [], rowCount: 0 };
        }
        row.status = "denied";
        row.decided_at = new Date();
        return { rows: [{ ...row, params: { ...row.params } }], rowCount: 1 };
      }

      if (normalized.startsWith("UPDATE pending_actions SET executed_at = NOW()")) {
        const id = String(params[0]);
        const rawResult = String(params[1]);
        const row = pending.get(id);
        if (!row) {
          return { rows: [], rowCount: 0 };
        }
        row.executed_at = new Date();
        row.execution_result = JSON.parse(rawResult) as Record<string, unknown>;
        return { rows: [], rowCount: 1 };
      }

      throw new Error(`Unsupported query in in-memory DB test double: ${normalized}`);
    },
  };

  return {
    db: client as unknown as SqlClient,
    pending,
    audit,
  };
}

describe("Orion MCP Core validation pipeline & approval flow", () => {
  let tempBaseDir: string;
  let sandboxRoot: string;
  let outsideDir: string;
  let outsideSecretFile: string;

  before(async () => {
    tempBaseDir = await fs.mkdtemp(path.join(os.tmpdir(), "orion-mcp-test-"));
    sandboxRoot = path.join(tempBaseDir, "sandbox");
    outsideDir = path.join(tempBaseDir, "outside");
    await fs.mkdir(sandboxRoot, { recursive: true });
    await fs.mkdir(outsideDir, { recursive: true });
    sandboxRoot = await fs.realpath(sandboxRoot);
    outsideDir = await fs.realpath(outsideDir);

    outsideSecretFile = path.join(outsideDir, "secret.txt");
    await fs.writeFile(outsideSecretFile, "top-secret-outside-data", "utf8");
  });

  after(async () => {
    await fs.rm(tempBaseDir, { recursive: true, force: true });
  });

  it("rejects unknown tools by default and writes an audit row", async () => {
    const store = createInMemoryDb();
    const outcome = await executeWithValidation(
      { db: store.db, sandboxRoot },
      "shell_exec",
      { command: "ls" }
    );

    assert.equal(outcome.status, "rejected");
    assert.equal(outcome.stage, "registry");
    assert.equal(outcome.tier, "UNKNOWN");
    assert.equal(store.audit.length, 1);
    assert.equal(store.audit[0]?.tool_name, "shell_exec");
    assert.equal(store.audit[0]?.decision, "rejected");
  });

  it("rejects missing required fields and spoofed risk tier parameters", async () => {
    const store = createInMemoryDb();

    const missingPath = await executeWithValidation(
      { db: store.db, sandboxRoot },
      "fs_read_file",
      {}
    );
    assert.equal(missingPath.status, "rejected");
    assert.equal(missingPath.stage, "schema");

    const spoofedTier = await executeWithValidation(
      { db: store.db, sandboxRoot },
      "fs_delete_file",
      { path: "notes.txt", tier: "T0", risk_tier: "T0" }
    );
    assert.equal(spoofedTier.status, "rejected");
    assert.equal(spoofedTier.stage, "schema");
    assert.equal(store.pending.size, 0);
    assert.equal(store.audit.length, 2);
    assert.equal(store.audit[1]?.tier, "T2");
  });

  it("blocks path traversal, out-of-root absolute paths, null bytes, root delete, and symlink escapes", async () => {
    const store = createInMemoryDb();

    const traversal = await executeWithValidation(
      { db: store.db, sandboxRoot },
      "fs_read_file",
      { path: "../outside/secret.txt" }
    );
    assert.equal(traversal.status, "rejected");
    assert.equal(traversal.stage, "path_scope");

    const absoluteOutside = await executeWithValidation(
      { db: store.db, sandboxRoot },
      "fs_read_file",
      { path: outsideSecretFile }
    );
    assert.equal(absoluteOutside.status, "rejected");
    assert.equal(absoluteOutside.stage, "path_scope");

    const nullByte = await executeWithValidation(
      { db: store.db, sandboxRoot },
      "fs_read_file",
      { path: "ok.txt\0.jpg" }
    );
    assert.equal(nullByte.status, "rejected");
    assert.equal(nullByte.stage, "path_scope");

    const deleteRoot = await executeWithValidation(
      { db: store.db, sandboxRoot },
      "fs_delete_file",
      { path: "." }
    );
    assert.equal(deleteRoot.status, "rejected");
    assert.equal(deleteRoot.stage, "path_scope");

    // Symlink pointing outside the sandbox must be blocked for read and write
    const escapeLink = path.join(sandboxRoot, "escape-dir");
    await fs.symlink(outsideDir, escapeLink);

    const symlinkRead = await executeWithValidation(
      { db: store.db, sandboxRoot },
      "fs_read_file",
      { path: "escape-dir/secret.txt" }
    );
    assert.equal(symlinkRead.status, "rejected");
    assert.equal(symlinkRead.stage, "path_scope");

    const symlinkWrite = await executeWithValidation(
      { db: store.db, sandboxRoot },
      "fs_write_file",
      { path: "escape-dir/nested/pwn.txt", content: "nope" }
    );
    assert.equal(symlinkWrite.status, "rejected");
    assert.equal(symlinkWrite.stage, "path_scope");

    const symlinkDeleteInsideOutside = await executeWithValidation(
      { db: store.db, sandboxRoot },
      "fs_delete_file",
      { path: "escape-dir/secret.txt" }
    );
    assert.equal(symlinkDeleteInsideOutside.status, "rejected");
    assert.equal(symlinkDeleteInsideOutside.stage, "path_scope");

    await fs.unlink(escapeLink);
    assert.equal(store.audit.length, 7);
    assert.ok(store.audit.every((row) => row.decision === "rejected"));
  });

  it("auto-runs T0 and T1 operations inside the sandbox and records audit rows", async () => {
    const store = createInMemoryDb();

    const writeRes = await executeWithValidation(
      { db: store.db, sandboxRoot },
      "fs_write_file",
      { path: "notes/summary.md", content: "# Summary\nHello Orion!" }
    );
    assert.equal(writeRes.status, "ok");
    assert.equal(writeRes.tier, "T1");
    assert.equal(writeRes.decision, "auto_run");

    const listRes = await executeWithValidation(
      { db: store.db, sandboxRoot },
      "fs_list_dir",
      { path: "notes" }
    );
    assert.equal(listRes.status, "ok");
    assert.equal(listRes.tier, "T0");
    assert.deepEqual(
      (listRes.data as { entries: Array<{ name: string; type: string }> }).entries.map(
        (e) => ({ name: e.name, type: e.type })
      ),
      [{ name: "summary.md", type: "file" }]
    );

    const readRes = await executeWithValidation(
      { db: store.db, sandboxRoot },
      "fs_read_file",
      { path: "notes/summary.md" }
    );
    assert.equal(readRes.status, "ok");
    assert.equal(readRes.tier, "T0");
    assert.equal(
      (readRes.data as { content: string }).content,
      "# Summary\nHello Orion!"
    );

    assert.equal(store.audit.length, 3);
    assert.deepEqual(
      store.audit.map((r) => ({ tool: r.tool_name, tier: r.tier, decision: r.decision })),
      [
        { tool: "fs_write_file", tier: "T1", decision: "auto_run" },
        { tool: "fs_list_dir", tier: "T0", decision: "auto_run" },
        { tool: "fs_read_file", tier: "T0", decision: "auto_run" },
      ]
    );
  });

  it("queues T2 delete for approval and executes exactly once under concurrent approvals", async () => {
    const store = createInMemoryDb();
    const targetPath = path.join(sandboxRoot, "temp-to-delete.txt");
    await fs.writeFile(targetPath, "delete me after approval", "utf8");

    const queueRes = await executeWithValidation(
      { db: store.db, sandboxRoot },
      "fs_delete_file",
      { path: "temp-to-delete.txt" }
    );
    assert.equal(queueRes.status, "awaiting_approval");
    assert.equal(queueRes.tier, "T2");
    assert.ok(queueRes.action_id);

    // File must still exist before human approval
    assert.equal(await fs.readFile(targetPath, "utf8"), "delete me after approval");

    const pendingRows = await listPendingActions(store.db);
    assert.equal(pendingRows.length, 1);
    assert.equal(pendingRows[0]?.id, queueRes.action_id);

    // Concurrent double-approval: exactly one executes, the other is rejected
    const [first, second] = await Promise.all([
      approveAction(store.db, sandboxRoot, queueRes.action_id),
      approveAction(store.db, sandboxRoot, queueRes.action_id),
    ]);
    const statuses = [first.status, second.status].sort();
    assert.deepEqual(statuses, ["approved_executed", "not_found_or_already_decided"]);

    // File should now be gone
    await assert.rejects(() => fs.access(targetPath), { code: "ENOENT" });

    assert.equal(store.audit.length, 2);
    assert.equal(store.audit[0]?.decision, "awaiting_approval");
    assert.equal(store.audit[1]?.decision, "approved_executed");
    assert.equal(store.audit[1]?.action_id, queueRes.action_id);
  });

  it("denies pending T2 delete without modifying the file", async () => {
    const store = createInMemoryDb();
    const keepPath = path.join(sandboxRoot, "keep-me.txt");
    await fs.writeFile(keepPath, "do not delete", "utf8");

    const queueRes = await executeWithValidation(
      { db: store.db, sandboxRoot },
      "fs_delete_file",
      { path: "keep-me.txt" }
    );
    assert.equal(queueRes.status, "awaiting_approval");

    const denyRes = await denyAction(store.db, queueRes.action_id);
    assert.equal(denyRes.ok, true);
    assert.equal(denyRes.status, "denied");

    // Re-approving a denied action must fail
    const lateApprove = await approveAction(store.db, sandboxRoot, queueRes.action_id);
    assert.equal(lateApprove.ok, false);
    assert.equal(lateApprove.status, "not_found_or_already_decided");

    // File remains intact
    assert.equal(await fs.readFile(keepPath, "utf8"), "do not delete");
    assert.equal(store.audit.at(-1)?.decision, "denied");
  });

  it("aborts approved T2 delete if a parent directory is swapped for a symlink before approval", async () => {
    const store = createInMemoryDb();
    const subDir = path.join(sandboxRoot, "swap-dir");
    await fs.mkdir(subDir, { recursive: true });
    await fs.writeFile(path.join(subDir, "secret.txt"), "sandbox-copy", "utf8");

    const queueRes = await executeWithValidation(
      { db: store.db, sandboxRoot },
      "fs_delete_file",
      { path: "swap-dir/secret.txt" }
    );
    assert.equal(queueRes.status, "awaiting_approval");

    // Simulate attacker swapping `swap-dir` with a symlink pointing outside the sandbox
    await fs.rm(subDir, { recursive: true, force: true });
    await fs.symlink(outsideDir, subDir);

    const approveRes = await approveAction(store.db, sandboxRoot, queueRes.action_id);
    assert.equal(approveRes.ok, false);
    assert.equal(approveRes.status, "approved_failed");

    // Outside file must remain untouched
    assert.equal(
      await fs.readFile(outsideSecretFile, "utf8"),
      "top-secret-outside-data"
    );
    assert.equal(store.audit.at(-1)?.decision, "approved_failed");

    await fs.unlink(subDir);
  });
});
