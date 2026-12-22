import { writeAuditLog } from "../audit/auditLogger.js";
import type { SqlClient } from "../db/pool.js";
import { lookupTool, type RegisteredToolName } from "../registry/toolRegistry.js";
import { runValidatedFsTool } from "../tools/fsTools.js";
import { resolveAndValidatePath } from "../validation/pathGuard.js";

export interface PendingActionRow {
  id: string;
  tool_name: string;
  params: Record<string, unknown>;
  tier: "T2";
  status: "pending" | "approved" | "denied";
  created_at: Date;
  decided_at: Date | null;
  executed_at: Date | null;
  execution_result: unknown;
}

export interface ApprovalOutcome {
  ok: boolean;
  actionId: string;
  status: "approved_executed" | "approved_failed" | "denied" | "not_found_or_already_decided";
  message: string;
  data?: unknown;
}

const UUID_REGEX =
  /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export async function listPendingActions(db: SqlClient): Promise<PendingActionRow[]> {
  const res = await db.query<PendingActionRow>(
    `SELECT id, tool_name, params, tier, status, created_at, decided_at, executed_at, execution_result
     FROM pending_actions
     WHERE status = 'pending'
     ORDER BY created_at ASC`
  );
  return res.rows;
}

/**
 * Atomically approves a single pending T2 action and executes it exactly once.
 *
 * Uses a single atomic SQL UPDATE (`WHERE id=$1 AND status='pending' RETURNING *`)
 * so concurrent or repeated approval attempts for the same ID cannot double-execute.
 * Re-validates the path right before execution to guard against symlink swaps
 * between request time and approval time.
 */
export async function approveAction(
  db: SqlClient,
  sandboxRoot: string,
  actionId: string
): Promise<ApprovalOutcome> {
  if (!UUID_REGEX.test(actionId)) {
    return {
      ok: false,
      actionId,
      status: "not_found_or_already_decided",
      message: `Invalid action ID format '${actionId}'. Expected a UUID.`,
    };
  }

  // Atomic single-statement claim prevents double-execution races
  const claimRes = await db.query<PendingActionRow>(
    `UPDATE pending_actions
     SET status = 'approved', decided_at = NOW()
     WHERE id = $1 AND status = 'pending'
     RETURNING *`,
    [actionId]
  );

  const action = claimRes.rows[0];
  if (!action) {
    return {
      ok: false,
      actionId,
      status: "not_found_or_already_decided",
      message: `Action '${actionId}' not found or already approved/denied.`,
    };
  }

  const toolDef = lookupTool(action.tool_name);
  if (!toolDef || toolDef.riskTier !== "T2") {
    const reason = `Tool '${action.tool_name}' is not a valid T2 tool in the registry.`;
    await recordExecutionFailure(db, action, reason);
    return {
      ok: false,
      actionId,
      status: "approved_failed",
      message: reason,
    };
  }

  // Strip server-added `resolved_path` before re-running strict schema validation
  const { resolved_path: storedResolvedPath, ...modelParams } = action.params;
  const parsed = toolDef.inputSchema.safeParse(modelParams);
  if (!parsed.success) {
    const reason = `Stored parameters failed schema re-validation: ${parsed.error.message}`;
    await recordExecutionFailure(db, action, reason);
    return {
      ok: false,
      actionId,
      status: "approved_failed",
      message: reason,
    };
  }

  const validatedParams = parsed.data as Record<string, unknown>;
  const requestedPath = String(validatedParams.path);

  // Re-check path scope at execution time (blocks symlink swaps made after queueing)
  const pathCheck = await resolveAndValidatePath(requestedPath, sandboxRoot, {
    allowRoot: false,
    followLeafSymlink: action.tool_name !== "fs_delete_file",
  });
  if (!pathCheck.ok) {
    await recordExecutionFailure(db, action, pathCheck.reason);
    return {
      ok: false,
      actionId,
      status: "approved_failed",
      message: pathCheck.reason,
    };
  }

  // Ensure the path being acted upon still matches the exact path captured at approval queue time
  if (
    typeof storedResolvedPath === "string" &&
    storedResolvedPath !== pathCheck.resolvedPath
  ) {
    const reason = `Approval binding mismatch: path resolved to '${pathCheck.resolvedPath}' instead of queued '${storedResolvedPath}'. Aborting.`;
    await recordExecutionFailure(db, action, reason);
    return {
      ok: false,
      actionId,
      status: "approved_failed",
      message: reason,
    };
  }

  try {
    const data = await runValidatedFsTool(
      toolDef.name as RegisteredToolName,
      validatedParams,
      pathCheck.resolvedPath,
      sandboxRoot
    );
    await db.query(
      `UPDATE pending_actions
       SET executed_at = NOW(), execution_result = $2::jsonb
       WHERE id = $1`,
      [action.id, JSON.stringify({ status: "ok", data })]
    );
    await writeAuditLog(db, {
      toolName: action.tool_name,
      params: action.params,
      tier: "T2",
      decision: "approved_executed",
      actionId: action.id,
      result: { status: "ok", data },
    });
    return {
      ok: true,
      actionId: action.id,
      status: "approved_executed",
      message: `Approved and executed '${action.tool_name}' on '${requestedPath}'.`,
      data,
    };
  } catch (err) {
    const reason = err instanceof Error ? err.message : String(err);
    await recordExecutionFailure(db, action, reason);
    return {
      ok: false,
      actionId: action.id,
      status: "approved_failed",
      message: `Approved, but execution failed: ${reason}`,
    };
  }
}

async function recordExecutionFailure(
  db: SqlClient,
  action: PendingActionRow,
  reason: string
): Promise<void> {
  await db.query(
    `UPDATE pending_actions
     SET executed_at = NOW(), execution_result = $2::jsonb
     WHERE id = $1`,
    [action.id, JSON.stringify({ status: "error", reason })]
  );
  await writeAuditLog(db, {
    toolName: action.tool_name,
    params: action.params,
    tier: "T2",
    decision: "approved_failed",
    actionId: action.id,
    result: { status: "error", reason },
  });
}

export async function denyAction(
  db: SqlClient,
  actionId: string
): Promise<ApprovalOutcome> {
  if (!UUID_REGEX.test(actionId)) {
    return {
      ok: false,
      actionId,
      status: "not_found_or_already_decided",
      message: `Invalid action ID format '${actionId}'. Expected a UUID.`,
    };
  }

  const res = await db.query<PendingActionRow>(
    `UPDATE pending_actions
     SET status = 'denied', decided_at = NOW()
     WHERE id = $1 AND status = 'pending'
     RETURNING *`,
    [actionId]
  );

  const action = res.rows[0];
  if (!action) {
    return {
      ok: false,
      actionId,
      status: "not_found_or_already_decided",
      message: `Action '${actionId}' not found or already approved/denied.`,
    };
  }

  await writeAuditLog(db, {
    toolName: action.tool_name,
    params: action.params,
    tier: "T2",
    decision: "denied",
    actionId: action.id,
    result: { status: "denied" },
  });

  return {
    ok: true,
    actionId: action.id,
    status: "denied",
    message: `Denied action '${action.id}' (${action.tool_name}). No filesystem change performed.`,
  };
}
