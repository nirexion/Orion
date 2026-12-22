# Orion MCP Core (MVP)

A minimal, production-quality **Model Context Protocol (MCP)** server that gives Claude safe, tiered access to a single sandboxed local folder, backed by **PostgreSQL** for T2 approval queuing and append-only audit logging.

## Why Node.js / TypeScript

- **First-class official MCP SDK:** `@modelcontextprotocol/sdk` natively supports stdio transport for Claude Desktop and Claude Code with minimal boilerplate and fast startup.
- **Single source of truth for validation:** `zod` schemas with `.strict()` reject malformed or extra arguments (such as model-supplied `tier` hints) while providing compile-time TypeScript safety.
- **Consistency with this repo:** Matches the existing Node.js gateway tooling in `orion-cloud-gateway/`.

## Project Structure

```text
orion-mcp-core/
  migrations/
    001_init.sql              # pending_actions + append-only audit_log (with DB triggers)
  src/
    config.ts                 # Env loader + canonical ORION_SANDBOX_ROOT resolution
    db/
      pool.ts                 # pg Pool factory
      migrate.ts              # Transactional migration runner (schema_migrations table)
    registry/
      toolRegistry.ts         # Static tool registry (T0/T1/T2 + strict Zod schemas)
    validation/
      pathGuard.ts            # Realpath + symlink escape guard (deny by default)
      middleware.ts           # Ordered middleware: schema -> path -> tier lookup -> decision
    tools/
      fsTools.ts              # fs_list_dir, fs_read_file, fs_write_file, fs_delete_file
    audit/
      auditLogger.ts          # Append-only audit_log writer
    approval/
      approvalService.ts      # Atomic SQL approve/deny + TOCTOU path re-validation
    server.ts                 # Official MCP SDK stdio server
    cli.ts                    # Minimal CLI: list, approve, deny, audit
  test/
    pipeline.test.ts          # Automated tests for validation, path guard, approval & audit
  docker-compose.yml          # Optional local Postgres 16 container
  .env.example
```

## Tool Registry & Risk Tiers

| Tool | Tier | Behavior |
|---|---|---|
| `fs_list_dir(path)` | **T0** (Read-only) | Auto-run after schema + path scope validation |
| `fs_read_file(path)` | **T0** (Read-only) | Auto-run after schema + path scope validation |
| `fs_write_file(path, content)` | **T1** (Reversible write) | Auto-run inside sandbox root after validation |
| `fs_delete_file(path)` | **T2** (Destructive) | Pauses, inserts into `pending_actions`, returns `{ status: "awaiting_approval", action_id }` |

The server always looks up each tool's tier from `src/registry/toolRegistry.ts` and rejects any unknown parameter (including any spoofed `tier` / `risk_tier` sent by the model).

---

## Setup Steps

### 1. Install dependencies & build
```bash
cd orion-mcp-core
npm install
npm run build
```

### 2. Configure environment variables
Copy `.env.example` to `.env` and fill in both values:
```bash
cp .env.example .env
```
Example `.env`:
```env
DATABASE_URL=postgresql://orion:YOUR_PASSWORD@127.0.0.1:5432/orion_mcp
ORION_SANDBOX_ROOT=/workspace/orion-sandbox
```

### 3. Start Postgres & run migrations
If you don't already have Postgres running locally:
```bash
POSTGRES_PASSWORD=YOUR_PASSWORD docker compose up -d
```
Then apply migrations (tracked in `schema_migrations`):
```bash
npm run migrate
```

### 4. Start the server manually (sanity check)
```bash
npm start
```
You should see on `stderr`:
```text
[orion-mcp] Connected to Postgres. Sandbox root: /workspace/orion-sandbox
[orion-mcp] Ready on stdio transport.
```
(`stdout` is reserved strictly for MCP JSON-RPC frames.) Press `Ctrl+C` to exit.

---

## Connect to Claude Desktop / Claude Code

### Claude Desktop
Add this entry to your Claude Desktop MCP config (`~/Library/Application Support/Claude/claude_desktop_config.json` on macOS or `%APPDATA%\Claude\claude_desktop_config.json` on Windows):

```json
{
  "mcpServers": {
    "orion": {
      "command": "node",
      "args": ["/ABSOLUTE/PATH/TO/orion-mcp-core/dist/server.js"],
      "env": {
        "DATABASE_URL": "postgresql://orion:YOUR_PASSWORD@127.0.0.1:5432/orion_mcp",
        "ORION_SANDBOX_ROOT": "/workspace/orion-sandbox"
      }
    }
  }
}
```
Restart Claude Desktop after saving.

### Claude Code
```bash
claude mcp add orion \
  -e DATABASE_URL="postgresql://orion:YOUR_PASSWORD@127.0.0.1:5432/orion_mcp" \
  -e ORION_SANDBOX_ROOT="/workspace/orion-sandbox" \
  -- node /ABSOLUTE/PATH/TO/orion-mcp-core/dist/server.js
```

---

## Approval CLI Commands

```bash
npm run cli -- list              # Show pending T2 actions
npm run cli -- approve <uuid>    # Atomically claim & execute once
npm run cli -- deny <uuid>       # Mark denied (no file deleted)
npm run cli -- audit 25          # Inspect latest 25 audit_log entries
```

Approving twice (even concurrently) is prevented by a single atomic SQL update:
```sql
UPDATE pending_actions
SET status = 'approved', decided_at = NOW()
WHERE id = $1 AND status = 'pending'
RETURNING *;
```

---

## Manual End-to-End Test

1. Seed the sandbox folder:
   ```bash
   mkdir -p /workspace/orion-sandbox
   printf "Quarterly notes: launch MVP on Monday.\n" > /workspace/orion-sandbox/notes.txt
   printf "Temporary scratch file.\n" > /workspace/orion-sandbox/temp.txt
   ```

2. Ask Claude:
   > "List the files in `.`, read `notes.txt`, write a one-line summary to `summary.txt`, and then delete `temp.txt`."

3. Expected behavior:
   - `fs_list_dir(".")` **(T0)** — auto-runs and returns `notes.txt`, `temp.txt`.
   - `fs_read_file("notes.txt")` **(T0)** — auto-runs and returns the file contents.
   - `fs_write_file("summary.txt", ...)` **(T1)** — auto-runs and creates `/workspace/orion-sandbox/summary.txt`.
   - `fs_delete_file("temp.txt")` **(T2)** — **does NOT delete `temp.txt`**. Returns `{ "status": "awaiting_approval", "action_id": "<uuid>" }`.

4. Verify `temp.txt` still exists, then approve via CLI:
   ```bash
   ls /workspace/orion-sandbox
   npm run cli -- list
   npm run cli -- approve <uuid>
   ```
   `temp.txt` is now deleted. Running `npm run cli -- approve <uuid>` a second time returns `not_found_or_already_decided` and performs no second execution.

5. Inspect the append-only audit trail:
   ```bash
   npm run cli -- audit 10
   ```
   You will see every call (`auto_run`, `awaiting_approval`, and `approved_executed`) recorded in order. Attempting `DELETE FROM audit_log;` in Postgres is blocked by a database trigger.

---

## Automated Tests

```bash
npm run build
npm test
```
Tests run against a temporary sandbox directory and verify:
- Schema validation rejects missing fields and spoofed `tier` / `risk_tier` parameters.
- Path scope check blocks `../` traversal, absolute out-of-root paths, null bytes, root deletion, and symlink escapes.
- T0/T1 auto-run cleanly inside the sandbox.
- T2 pauses into `pending_actions` without deleting the file.
- Concurrent double-approval executes **exactly once**.
- Deny marks the row `denied` and leaves the file untouched.
- Path/symlink swap between queueing and approval is blocked at execution time.
- Every call produces an audit log entry.

---

## Multi-Provider Adapters (OpenAI & Gemini)

ChatGPT (OpenAI Chat Completions / Responses API) and Gemini can call the **exact same** Orion tools (`fs_list_dir`, `fs_read_file`, `fs_write_file`, `fs_delete_file`) through the **unmodified** validation middleware, `pending_actions` queue, and `audit_log`.

```text
Claude (MCP stdio)          OpenAI API                 Gemini API
  src/server.ts     POST /v1/openai/tool-calls  POST /v1/gemini/function-calls
        |                       |                          |
        |              src/adapters/openaiAdapter.ts  src/adapters/geminiAdapter.ts
        |                       \                          /
        |                 src/adapters/canonical.ts
        |          (CanonicalToolRequest + withRequestIdentity)
        \                          |
         +-------> src/validation/middleware.ts (UNCHANGED)
                     1. Strict schema validation (zod)
                     2. Symlink-safe path scope check
                     3. Tier lookup from TOOL_REGISTRY (T0-T2)
                     4. T0/T1 auto-run | T2 -> pending_actions
                     5. Append-only audit_log (+ trigger identity)
```

### New Files Added (Existing Core Files Untouched)
- `migrations/002_provider_identity.sql` — adds `provider`, `model`, and `session_id` to `pending_actions` and `audit_log` plus `BEFORE INSERT` triggers that read transaction-local `orion.*` settings, inherit origin identity on CLI approve/deny rows, and default untouched Claude stdio calls to `claude` / `claude-mcp` / `mcp-stdio`.
- `src/adapters/canonical.ts` — canonical `CanonicalToolRequest` / `CanonicalToolResponse` types and `executeCanonicalToolCall()` wrapping `executeWithValidation()`.
- `src/adapters/schemaExport.ts` — generates OpenAI Chat Completions, OpenAI Responses API, and Gemini `functionDeclarations` schemas dynamically from `src/registry/toolRegistry.ts`.
- `src/adapters/openaiAdapter.ts` — translates OpenAI `tool_calls` (Chat) and `output[].function_call` (Responses) payloads and formats `role: "tool"` / `function_call_output` responses.
- `src/adapters/geminiAdapter.ts` — translates Gemini `functionCall` parts and formats `functionResponse` parts.
- `src/adapters/httpServer.ts` — local bearer-authenticated HTTP server bound to `127.0.0.1:8787` by default.
- `scripts/test-openai-e2e.mjs` — end-to-end OpenAI Responses API -> Orion adapter -> `pending_actions` verification script.

### Start the Adapter Server
Set `ORION_ADAPTER_TOKEN` (16+ random characters) in `.env`, apply migration `002`, and start:

```bash
npm run migrate
npm run build
npm run adapters
```

### HTTP Endpoints (all `/v1/*` routes require `Authorization: Bearer <ORION_ADAPTER_TOKEN>`)
- `GET /health` — unauthenticated health check
- `GET /v1/tools/openai?format=chat|responses` — OpenAI tool schemas from `TOOL_REGISTRY`
- `GET /v1/tools/gemini` — Gemini `functionDeclarations` from `TOOL_REGISTRY`
- `POST /v1/openai/tool-calls` — execute OpenAI Chat Completions or Responses API calls
- `POST /v1/gemini/function-calls` — execute Gemini function calls

Pass model and session attribution via `X-Orion-Model` / `X-Orion-Session-Id` headers (or `model` / `session_id` in the request envelope). The `provider` field is always fixed by the route (`openai` or `gemini`), never trusted from tool arguments.

### Run the End-to-End OpenAI Test
```bash
printf "delete test\n" > "$ORION_SANDBOX_ROOT/openai-delete-test.txt"
OPENAI_API_KEY="sk-..." \
ORION_ADAPTER_TOKEN="YOUR_ADAPTER_TOKEN" \
node scripts/test-openai-e2e.mjs
```
Then approve using the exact same CLI as Claude:
```bash
npm run cli -- list
npm run cli -- approve <action_id>
```
Inspect provider/session attribution in Postgres:
```sql
SELECT id, timestamp, provider, model, session_id, tier, tool_name, decision, action_id
FROM audit_log
ORDER BY id DESC
LIMIT 20;
```

