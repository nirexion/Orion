import {
  approveAction,
  denyAction,
  listPendingActions,
} from "./approval/approvalService.js";
import { loadConfig } from "./config.js";
import { createPool } from "./db/pool.js";

function printUsage(): void {
  console.log(`Orion Approval CLI

Usage:
  npm run cli -- list              List pending T2 actions awaiting approval
  npm run cli -- approve <uuid>    Atomically approve and execute a pending action
  npm run cli -- deny <uuid>       Deny a pending action (no filesystem change)
  npm run cli -- audit [limit]     Show recent audit_log entries (default 20)
`);
}

async function main(): Promise<void> {
  const [command, arg] = process.argv.slice(2);
  if (!command || command === "--help" || command === "-h") {
    printUsage();
    return;
  }

  const config = loadConfig();
  const pool = createPool(config.databaseUrl);

  try {
    switch (command) {
      case "list": {
        const pending = await listPendingActions(pool);
        if (pending.length === 0) {
          console.log("No pending actions.");
          return;
        }
        console.log(`Pending T2 actions (${pending.length}):\n`);
        for (const row of pending) {
          console.log(`ID:      ${row.id}`);
          console.log(`Tool:    ${row.tool_name} (${row.tier})`);
          console.log(`Created: ${row.created_at.toISOString()}`);
          console.log(`Params:  ${JSON.stringify(row.params)}`);
          console.log("---");
        }
        return;
      }

      case "approve": {
        if (!arg) {
          console.error("Error: missing <action_id>. Example: npm run cli -- approve <uuid>");
          process.exitCode = 1;
          return;
        }
        const outcome = await approveAction(pool, config.sandboxRoot, arg.trim());
        console.log(JSON.stringify(outcome, null, 2));
        if (!outcome.ok) {
          process.exitCode = 1;
        }
        return;
      }

      case "deny": {
        if (!arg) {
          console.error("Error: missing <action_id>. Example: npm run cli -- deny <uuid>");
          process.exitCode = 1;
          return;
        }
        const outcome = await denyAction(pool, arg.trim());
        console.log(JSON.stringify(outcome, null, 2));
        if (!outcome.ok) {
          process.exitCode = 1;
        }
        return;
      }

      case "audit": {
        const parsedLimit = arg ? Number.parseInt(arg, 10) : 20;
        const limit = Number.isFinite(parsedLimit)
          ? Math.min(Math.max(parsedLimit, 1), 200)
          : 20;
        const res = await pool.query(
          `SELECT id, timestamp, tool_name, tier, decision, action_id, params, result
           FROM audit_log
           ORDER BY id DESC
           LIMIT $1`,
          [limit]
        );
        if (res.rows.length === 0) {
          console.log("Audit log is empty.");
          return;
        }
        for (const row of res.rows) {
          console.log(
            `[#${row.id}] ${new Date(row.timestamp).toISOString()} | ${row.tier} | ${row.tool_name} | ${row.decision}` +
              (row.action_id ? ` | action=${row.action_id}` : "")
          );
          console.log(`   params: ${JSON.stringify(row.params)}`);
          console.log(`   result: ${JSON.stringify(row.result)}`);
        }
        return;
      }

      default:
        console.error(`Unknown command '${command}'.`);
        printUsage();
        process.exitCode = 1;
    }
  } finally {
    await pool.end();
  }
}

main().catch((err: unknown) => {
  console.error("CLI error:", err);
  process.exit(1);
});
