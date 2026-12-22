-- Orion MCP Core — Initial Schema (Phase 0 / Phase 3)
-- Creates:
--   1. pending_actions: approval queue for T2 (destructive) tool calls
--   2. audit_log: append-only log for every tool call regardless of tier or outcome

CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE IF NOT EXISTS pending_actions (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tool_name        TEXT NOT NULL,
    params           JSONB NOT NULL,
    tier             TEXT NOT NULL CHECK (tier IN ('T2')),
    status           TEXT NOT NULL DEFAULT 'pending'
                     CHECK (status IN ('pending', 'approved', 'denied')),
    created_at       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    decided_at       TIMESTAMPTZ,
    executed_at      TIMESTAMPTZ,
    execution_result JSONB
);

CREATE INDEX IF NOT EXISTS idx_pending_actions_status_created
    ON pending_actions (status, created_at ASC);

CREATE TABLE IF NOT EXISTS audit_log (
    id          BIGSERIAL PRIMARY KEY,
    timestamp   TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    tool_name   TEXT NOT NULL,
    params      JSONB NOT NULL,
    tier        TEXT NOT NULL CHECK (tier IN ('T0', 'T1', 'T2', 'UNKNOWN')),
    decision    TEXT NOT NULL CHECK (decision IN (
                    'auto_run',
                    'awaiting_approval',
                    'rejected',
                    'approved_executed',
                    'approved_failed',
                    'denied'
                )),
    result      JSONB NOT NULL,
    action_id   UUID REFERENCES pending_actions (id)
);

CREATE INDEX IF NOT EXISTS idx_audit_log_timestamp
    ON audit_log (timestamp DESC);

CREATE INDEX IF NOT EXISTS idx_audit_log_tool_tier
    ON audit_log (tool_name, tier);

-- Enforce append-only semantics on audit_log at the database layer
CREATE OR REPLACE FUNCTION prevent_audit_log_mutation()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'audit_log is append-only; % operations are forbidden', TG_OP;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_audit_log_no_update ON audit_log;
CREATE TRIGGER trg_audit_log_no_update
    BEFORE UPDATE ON audit_log
    FOR EACH ROW EXECUTE FUNCTION prevent_audit_log_mutation();

DROP TRIGGER IF EXISTS trg_audit_log_no_delete ON audit_log;
CREATE TRIGGER trg_audit_log_no_delete
    BEFORE DELETE ON audit_log
    FOR EACH ROW EXECUTE FUNCTION prevent_audit_log_mutation();
