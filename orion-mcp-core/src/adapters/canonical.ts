import type pg from "pg";
import type { SqlClient } from "../db/pool.js";
import {
  executeWithValidation,
  type MiddlewareOutcome,
  type PipelineDeps,
} from "../validation/middleware.js";

/**
 * Supported AI model providers sharing the Orion validation pipeline.
 */
export type ProviderId = "claude" | "openai" | "gemini";

/**
 * Caller identity attached at the transport/adapter boundary (never read from
 * model-supplied tool arguments).
 */
export interface RequestIdentity {
  provider: ProviderId;
  model: string;
  sessionId: string;
}

/**
 * Single canonical internal tool-call request shape shared by:
 *   - Claude (MCP stdio)
 *   - OpenAI adapter (Chat Completions / Responses API)
 *   - Gemini adapter (function calling)
 *
 * Lives directly in front of `src/validation/middleware.ts` without modifying it.
 */
export interface CanonicalToolRequest {
  /** Provider-issued call ID used to correlate the tool response (optional for stdio/Gemini). */
  callId: string | null;
  /** Tool name declared in TOOL_REGISTRY (e.g. "fs_read_file"). */
  toolName: string;
  /** Raw, unstripped arguments object passed straight to middleware schema validation. */
  arguments: unknown;
  /** Trusted provider, model, and session attribution metadata. */
  identity: RequestIdentity;
}

/**
 * Single canonical internal tool-call response shape wrapping `MiddlewareOutcome`.
 */
export interface CanonicalToolResponse {
  callId: string | null;
  toolName: string;
  identity: RequestIdentity;
  outcome: MiddlewareOutcome;
}

/**
 * Optional hook for Postgres pools so `withRequestIdentity` can wrap the call
 * inside a transaction with transaction-local `set_config(..., true)`.
 */
export type ConnectableDb = SqlClient & {
  connect?: () => Promise<pg.PoolClient>;
};

const MAX_IDENTITY_FIELD_LEN = 128;

export function sanitizeIdentityValue(value: string | undefined, fallback: string): string {
  const trimmed = (value ?? "").trim();
  if (!trimmed) {
    return fallback;
  }
  // Keep control characters out of logs/DB metadata and cap length
  const cleaned = trimmed.replace(/[\x00-\x1f\x7f]/g, "");
  return (cleaned || fallback).slice(0, MAX_IDENTITY_FIELD_LEN);
}

/**
 * Executes `fn` with transaction-local Postgres identity variables set:
 *   - `orion.provider`
 *   - `orion.model`
 *   - `orion.session_id`
 *
 * Migration `002_provider_identity.sql` installs BEFORE INSERT triggers on
 * `pending_actions` and `audit_log` that read these settings automatically, so
 * the existing `middleware.ts`, `auditLogger.ts`, and `approvalService.ts`
 * remain completely unmodified.
 */
export async function withRequestIdentity<T>(
  db: ConnectableDb,
  identity: RequestIdentity,
  fn: (scopedDb: SqlClient) => Promise<T>
): Promise<T> {
  if (typeof db.connect !== "function") {
    // Fallback for single-client / in-memory test doubles without pool.connect()
    await db.query(
      `SELECT set_config('orion.provider', $1, true),
              set_config('orion.model', $2, true),
              set_config('orion.session_id', $3, true)`,
      [identity.provider, identity.model, identity.sessionId]
    );
    return fn(db);
  }

  const client = await db.connect();
  try {
    await client.query("BEGIN");
    await client.query(
      `SELECT set_config('orion.provider', $1, true),
              set_config('orion.model', $2, true),
              set_config('orion.session_id', $3, true)`,
      [identity.provider, identity.model, identity.sessionId]
    );
    const result = await fn(client);
    await client.query("COMMIT");
    return result;
  } catch (err) {
    await client.query("ROLLBACK").catch(() => {
      // Preserve the original error if rollback also fails
    });
    throw err;
  } finally {
    client.release();
  }
}

export interface AdapterPipelineDeps {
  db: ConnectableDb;
  sandboxRoot: string;
}

/**
 * Shared entrypoint for every provider adapter.
 *
 * Normalizes execution through `withRequestIdentity()` and delegates directly to
 * the unchanged `executeWithValidation()` middleware so schema validation, path
 * confinement, registry tier lookup, T2 queueing, and audit logging behave
 * identically across Claude, OpenAI, and Gemini.
 */
export async function executeCanonicalToolCall(
  deps: AdapterPipelineDeps,
  request: CanonicalToolRequest
): Promise<CanonicalToolResponse> {
  const outcome = await withRequestIdentity(
    deps.db,
    request.identity,
    async (scopedDb) => {
      const pipelineDeps: PipelineDeps = {
        db: scopedDb,
        sandboxRoot: deps.sandboxRoot,
      };
      return executeWithValidation(
        pipelineDeps,
        request.toolName,
        request.arguments
      );
    }
  );

  return {
    callId: request.callId,
    toolName: request.toolName,
    identity: request.identity,
    outcome,
  };
}
