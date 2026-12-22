#!/usr/bin/env node
/**
 * End-to-End OpenAI -> Orion Adapter -> Postgres pending_actions test script.
 *
 * Usage:
 *   1. Ensure Postgres is running and migrations 001 + 002 are applied:
 *        npm run migrate
 *   2. Seed a sacrificial file in ORION_SANDBOX_ROOT:
 *        printf "delete test\n" > "$ORION_SANDBOX_ROOT/openai-delete-test.txt"
 *   3. Start the adapter HTTP server in another terminal:
 *        npm run adapters
 *   4. Run this script with your credentials in env vars (never hardcoded):
 *        OPENAI_API_KEY="sk-..." \
 *        ORION_ADAPTER_TOKEN="your-adapter-token" \
 *        ORION_ADAPTER_URL="http://127.0.0.1:8787" \
 *        node scripts/test-openai-e2e.mjs
 *
 * What it verifies:
 *   - Fetches OpenAI Responses API tool schemas directly from Orion (/v1/tools/openai?format=responses)
 *   - Calls OpenAI API asking it to delete `openai-delete-test.txt`
 *   - Forwards the returned `function_call` item to /v1/openai/tool-calls
 *   - Prints the `awaiting_approval` response + `action_id`
 *   - Optionally checks Postgres directly if DATABASE_URL is set to prove the row
 *     landed in `pending_actions` with provider='openai' and your session_id
 */

import crypto from "node:crypto";
import "dotenv/config";

const OPENAI_API_KEY = (process.env.OPENAI_API_KEY ?? "").trim();
const ORION_ADAPTER_TOKEN = (process.env.ORION_ADAPTER_TOKEN ?? "").trim();
const ORION_ADAPTER_URL = (process.env.ORION_ADAPTER_URL ?? "http://127.0.0.1:8787").replace(/\/+$/, "");
const OPENAI_MODEL = (process.env.OPENAI_MODEL ?? "gpt-4o-mini").trim();
const TARGET_FILE = (process.env.TARGET_FILE ?? "openai-delete-test.txt").trim();
const SESSION_ID = `openai-e2e-${crypto.randomUUID().slice(0, 8)}`;

if (!OPENAI_API_KEY) {
  console.error("Missing OPENAI_API_KEY environment variable.");
  process.exit(1);
}
if (!ORION_ADAPTER_TOKEN) {
  console.error("Missing ORION_ADAPTER_TOKEN environment variable.");
  process.exit(1);
}

const adapterHeaders = {
  Authorization: `Bearer ${ORION_ADAPTER_TOKEN}`,
  "Content-Type": "application/json",
  "X-Orion-Model": OPENAI_MODEL,
  "X-Orion-Session-Id": SESSION_ID,
};

async function main() {
  // 1. Fetch canonical tool schemas derived from Orion's single TOOL_REGISTRY
  const schemaRes = await fetch(`${ORION_ADAPTER_URL}/v1/tools/openai?format=responses`, {
    headers: adapterHeaders,
  });
  if (!schemaRes.ok) {
    throw new Error(`Failed to fetch Orion tool schema: HTTP ${schemaRes.status} ${await schemaRes.text()}`);
  }
  const { tools } = await schemaRes.json();
  console.log(`[1/4] Loaded ${tools.length} tool schemas from Orion adapter (single registry).`);

  // 2. Call OpenAI Responses API asking it to invoke fs_delete_file
  const openAIRes = await fetch("https://api.openai.com/v1/responses", {
    method: "POST",
    headers: {
      Authorization: `Bearer ${OPENAI_API_KEY}`,
      "Content-Type": "application/json",
    },
    body: JSON.stringify({
      model: OPENAI_MODEL,
      input: `Please call fs_delete_file to delete "${TARGET_FILE}".`,
      tools,
      tool_choice: { type: "function", name: "fs_delete_file" },
    }),
  });
  if (!openAIRes.ok) {
    throw new Error(`OpenAI API error: HTTP ${openAIRes.status} ${await openAIRes.text()}`);
  }
  const openAIPayload = await openAIRes.json();
  console.log(`[2/4] OpenAI (${OPENAI_MODEL}) returned ${openAIPayload.output?.length ?? 0} output item(s).`);

  // 3. Forward OpenAI's raw `output` array to Orion's OpenAI adapter
  const forwardRes = await fetch(`${ORION_ADAPTER_URL}/v1/openai/tool-calls`, {
    method: "POST",
    headers: adapterHeaders,
    body: JSON.stringify({
      format: "responses",
      model: OPENAI_MODEL,
      session_id: SESSION_ID,
      output: openAIPayload.output,
    }),
  });
  if (!forwardRes.ok) {
    throw new Error(`Orion adapter error: HTTP ${forwardRes.status} ${await forwardRes.text()}`);
  }
  const adapterResult = await forwardRes.json();
  console.log("[3/4] Orion adapter returned OpenAI tool_outputs:");
  console.log(JSON.stringify(adapterResult.tool_outputs, null, 2));

  const firstOutcome = adapterResult.results?.[0]?.outcome;
  if (firstOutcome?.status !== "awaiting_approval" || !firstOutcome?.action_id) {
    throw new Error(`Expected awaiting_approval outcome for T2 delete, got: ${JSON.stringify(firstOutcome)}`);
  }

  const actionId = firstOutcome.action_id;
  console.log(`[4/4] Confirmed T2 delete paused with action_id=${actionId} (session=${SESSION_ID}).`);

  // Optional direct Postgres verification if DATABASE_URL is configured
  const databaseUrl = (process.env.DATABASE_URL ?? "").trim();
  if (databaseUrl) {
    const pg = await import("pg");
    const pool = new pg.default.Pool({ connectionString: databaseUrl });
    try {
      const pending = await pool.query(
        `SELECT id, tool_name, tier, status, provider, model, session_id
           FROM pending_actions
          WHERE id = $1`,
        [actionId]
      );
      console.log("pending_actions row:", pending.rows[0]);
      const audit = await pool.query(
        `SELECT id, tool_name, tier, decision, provider, model, session_id
           FROM audit_log
          WHERE action_id = $1
          ORDER BY id ASC`,
        [actionId]
      );
      console.log("audit_log rows:", audit.rows);
    } finally {
      await pool.end();
    }
  } else {
    console.log("Inspect pending_actions & approve using the exact same CLI as Claude:");
    console.log(`  npm run cli -- list`);
    console.log(`  npm run cli -- approve ${actionId}`);
  }
}

main().catch((err) => {
  console.error("E2E test failed:", err);
  process.exit(1);
});
