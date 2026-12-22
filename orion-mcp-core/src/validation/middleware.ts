import { writeAuditLog } from "../audit/auditLogger.js";
import type { SqlClient } from "../db/pool.js";
import {
  lookupTool,
  type RegisteredToolName,
  type RiskTier,
} from "../registry/toolRegistry.js";
import { runValidatedFsTool } from "../tools/fsTools.js";
import { resolveAndValidatePath } from "./pathGuard.js";

export type MiddlewareOutcome =
  | {
      status: "ok";
      tier: RiskTier;
      decision: "auto_run";
      data: unknown;
    }
  | {
      status: "awaiting_approval";
      tier: "T2";
      decision: "awaiting_approval";
      action_id: string;
      message: string;
    }
  | {
      status: "rejected";
      tier: RiskTier | "UNKNOWN";
      decision: "rejected";
      stage: "registry" | "schema" | "path_scope" | "execution";
      reason: string;
    };

export interface PipelineDeps {
  db: SqlClient;
  sandboxRoot: string;
}

/**
 * Single validation middleware every MCP tool call must pass through, in strict order:
 *   1. Schema validation (zod `.strict()` rejects malformed or extra fields, including fake tier hints)
 *   2. Path scope check (realpath + symlink escape defense; deny by default)
 *   3. Tier lookup (from static server registry — never from model input)
 *   4. Decision:
 *      - T0 / T1 -> auto-run
 *      - T2      -> insert into `pending_actions` (status='pending') and return awaiting_approval
 *
 * Every call, regardless of tier or outcome, appends one row to `audit_log`.
 */
export async function executeWithValidation(
  deps: PipelineDeps,
  toolName: string,
  rawParams: unknown
): Promise<MiddlewareOutcome> {
  const toolDef = lookupTool(toolName);
  if (!toolDef) {
    const outcome: MiddlewareOutcome = {
      status: "rejected",
      tier: "UNKNOWN",
      decision: "rejected",
      stage: "registry",
      reason: `Unknown tool '${toolName}'. Denied by default.`,
    };
    await writeAuditLog(deps.db, {
      toolName,
      params: rawParams,
      tier: "UNKNOWN",
      decision: "rejected",
      result: { stage: outcome.stage, reason: outcome.reason },
    });
    return outcome;
  }

  // Stage 1: Strict schema validation
  const parsed = toolDef.inputSchema.safeParse(rawParams ?? {});
  if (!parsed.success) {
    const issues = parsed.error.issues
      .map((i) => `${i.path.length > 0 ? i.path.join(".") : "(root)"}: ${i.message}`)
      .join("; ");
    const outcome: MiddlewareOutcome = {
      status: "rejected",
      tier: toolDef.riskTier,
      decision: "rejected",
      stage: "schema",
      reason: `Schema validation failed: ${issues}`,
    };
    await writeAuditLog(deps.db, {
      toolName: toolDef.name,
      params: rawParams,
      tier: toolDef.riskTier,
      decision: "rejected",
      result: { stage: outcome.stage, reason: outcome.reason },
    });
    return outcome;
  }

  const validatedParams = parsed.data as Record<string, unknown>;
  const requestedPath = String(validatedParams.path);

  // Stage 2: Path scope check (realpath + symlink safety)
  const allowRoot = toolDef.name === "fs_list_dir";
  const followLeafSymlink = toolDef.name !== "fs_delete_file";
  const pathCheck = await resolveAndValidatePath(requestedPath, deps.sandboxRoot, {
    allowRoot,
    followLeafSymlink,
  });

  if (!pathCheck.ok) {
    const outcome: MiddlewareOutcome = {
      status: "rejected",
      tier: toolDef.riskTier,
      decision: "rejected",
      stage: "path_scope",
      reason: pathCheck.reason,
    };
    await writeAuditLog(deps.db, {
      toolName: toolDef.name,
      params: validatedParams,
      tier: toolDef.riskTier,
      decision: "rejected",
      result: { stage: outcome.stage, reason: outcome.reason },
    });
    return outcome;
  }

  // Stage 3: Tier lookup (authoritative from static registry)
  const tier = toolDef.riskTier;

  // Stage 4: Decision
  if (tier === "T2") {
    // Store the canonical resolved path alongside validated params for transparency and re-verification
    const queuedParams = {
      ...validatedParams,
      resolved_path: pathCheck.resolvedPath,
    };
    const insertRes = await deps.db.query<{ id: string }>(
      `INSERT INTO pending_actions (tool_name, params, tier, status)
       VALUES ($1, $2::jsonb, 'T2', 'pending')
       RETURNING id`,
      [toolDef.name, JSON.stringify(queuedParams)]
    );
    const actionId = insertRes.rows[0]?.id;
    if (!actionId) {
      throw new Error("Failed to persist pending_actions row for T2 action.");
    }

    const outcome: MiddlewareOutcome = {
      status: "awaiting_approval",
      tier: "T2",
      decision: "awaiting_approval",
      action_id: actionId,
      message: `Destructive T2 action '${toolDef.name}' paused for human approval. Run: npm run cli -- approve ${actionId}`,
    };
    await writeAuditLog(deps.db, {
      toolName: toolDef.name,
      params: queuedParams,
      tier: "T2",
      decision: "awaiting_approval",
      actionId,
      result: { status: "awaiting_approval", action_id: actionId },
    });
    return outcome;
  }

  // T0 / T1: Auto-run after validation passed
  try {
    const data = await runValidatedFsTool(
      toolDef.name as RegisteredToolName,
      validatedParams,
      pathCheck.resolvedPath,
      deps.sandboxRoot
    );
    const outcome: MiddlewareOutcome = {
      status: "ok",
      tier,
      decision: "auto_run",
      data,
    };
    await writeAuditLog(deps.db, {
      toolName: toolDef.name,
      params: { ...validatedParams, resolved_path: pathCheck.resolvedPath },
      tier,
      decision: "auto_run",
      result: { status: "ok" },
    });
    return outcome;
  } catch (err) {
    const reason = err instanceof Error ? err.message : String(err);
    const outcome: MiddlewareOutcome = {
      status: "rejected",
      tier,
      decision: "rejected",
      stage: "execution",
      reason,
    };
    await writeAuditLog(deps.db, {
      toolName: toolDef.name,
      params: { ...validatedParams, resolved_path: pathCheck.resolvedPath },
      tier,
      decision: "rejected",
      result: { stage: "execution", reason },
    });
    return outcome;
  }
}
