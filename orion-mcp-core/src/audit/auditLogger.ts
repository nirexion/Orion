import type { SqlClient } from "../db/pool.js";
import type { RiskTier } from "../registry/toolRegistry.js";

export type AuditDecision =
  | "auto_run"
  | "awaiting_approval"
  | "rejected"
  | "approved_executed"
  | "approved_failed"
  | "denied";

export interface AuditEntry {
  toolName: string;
  params: unknown;
  tier: RiskTier | "UNKNOWN";
  decision: AuditDecision;
  result: unknown;
  actionId?: string | null;
}

/**
 * Writes a single immutable row to `audit_log`.
 * All values are parameterized; the database trigger forbids UPDATE/DELETE.
 */
export async function writeAuditLog(
  db: SqlClient,
  entry: AuditEntry
): Promise<void> {
  await db.query(
    `INSERT INTO audit_log (tool_name, params, tier, decision, result, action_id)
     VALUES ($1, $2::jsonb, $3, $4, $5::jsonb, $6)`,
    [
      entry.toolName,
      JSON.stringify(entry.params ?? {}),
      entry.tier,
      entry.decision,
      JSON.stringify(entry.result ?? {}),
      entry.actionId ?? null,
    ]
  );
}
