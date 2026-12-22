-- Orion MCP Core — Provider Identity & Session Attribution
-- Adds provider, model, and session_id columns to pending_actions and audit_log
-- without requiring changes to existing validation, approval, or audit writers.
--
-- How attribution works automatically:
--   1. Adapter wrappers run executeWithValidation() inside a Postgres transaction
--      that sets transaction-local GUCs:
--        SELECT set_config('orion.provider', $1, true),
--               set_config('orion.model', $2, true),
--               set_config('orion.session_id', $3, true);
--   2. When the CLI later approves/denies a pending T2 action (no GUC set), the
--      audit_log BEFORE INSERT trigger inherits provider/model/session_id from
--      the originating pending_actions row via action_id.
--   3. Existing Claude MCP stdio calls that do not set GUCs safely default to
--      provider='claude', model='claude-mcp', session_id='mcp-stdio'.

ALTER TABLE pending_actions
    ADD COLUMN IF NOT EXISTS provider   TEXT NOT NULL DEFAULT 'claude'
        CHECK (provider IN ('claude', 'openai', 'gemini')),
    ADD COLUMN IF NOT EXISTS model      TEXT NOT NULL DEFAULT 'claude-mcp',
    ADD COLUMN IF NOT EXISTS session_id TEXT NOT NULL DEFAULT 'mcp-stdio';

ALTER TABLE audit_log
    ADD COLUMN IF NOT EXISTS provider   TEXT NOT NULL DEFAULT 'claude'
        CHECK (provider IN ('claude', 'openai', 'gemini')),
    ADD COLUMN IF NOT EXISTS model      TEXT NOT NULL DEFAULT 'claude-mcp',
    ADD COLUMN IF NOT EXISTS session_id TEXT NOT NULL DEFAULT 'mcp-stdio';

CREATE INDEX IF NOT EXISTS idx_pending_actions_provider_session
    ON pending_actions (provider, session_id, created_at ASC);

CREATE INDEX IF NOT EXISTS idx_audit_log_provider_session
    ON audit_log (provider, session_id, timestamp DESC);

-- Populate pending_actions identity from transaction-local settings (if present)
CREATE OR REPLACE FUNCTION apply_pending_action_identity()
RETURNS TRIGGER AS $$
DECLARE
    v_provider   TEXT := NULLIF(current_setting('orion.provider', true), '');
    v_model      TEXT := NULLIF(current_setting('orion.model', true), '');
    v_session_id TEXT := NULLIF(current_setting('orion.session_id', true), '');
BEGIN
    IF v_provider IS NOT NULL THEN
        NEW.provider := v_provider;
    END IF;
    IF v_model IS NOT NULL THEN
        NEW.model := v_model;
    END IF;
    IF v_session_id IS NOT NULL THEN
        NEW.session_id := v_session_id;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_pending_actions_identity ON pending_actions;
CREATE TRIGGER trg_pending_actions_identity
    BEFORE INSERT ON pending_actions
    FOR EACH ROW EXECUTE FUNCTION apply_pending_action_identity();

-- Populate audit_log identity from transaction-local settings, or inherit from
-- pending_actions on CLI approve/deny rows so the full T2 lifecycle preserves
-- the originating provider, model, and session.
CREATE OR REPLACE FUNCTION apply_audit_log_identity()
RETURNS TRIGGER AS $$
DECLARE
    v_provider   TEXT := NULLIF(current_setting('orion.provider', true), '');
    v_model      TEXT := NULLIF(current_setting('orion.model', true), '');
    v_session_id TEXT := NULLIF(current_setting('orion.session_id', true), '');
    v_origin     RECORD;
BEGIN
    IF v_provider IS NOT NULL THEN
        NEW.provider := v_provider;
        IF v_model IS NOT NULL THEN
            NEW.model := v_model;
        END IF;
        IF v_session_id IS NOT NULL THEN
            NEW.session_id := v_session_id;
        END IF;
    ELSIF NEW.action_id IS NOT NULL THEN
        SELECT provider, model, session_id
          INTO v_origin
          FROM pending_actions
         WHERE id = NEW.action_id;

        IF FOUND THEN
            NEW.provider   := v_origin.provider;
            NEW.model      := v_origin.model;
            NEW.session_id := v_origin.session_id;
        END IF;
    END IF;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_audit_log_identity ON audit_log;
CREATE TRIGGER trg_audit_log_identity
    BEFORE INSERT ON audit_log
    FOR EACH ROW EXECUTE FUNCTION apply_audit_log_identity();
