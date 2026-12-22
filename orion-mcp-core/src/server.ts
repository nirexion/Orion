import { Server } from "@modelcontextprotocol/sdk/server/index.js";
import { StdioServerTransport } from "@modelcontextprotocol/sdk/server/stdio.js";
import {
  CallToolRequestSchema,
  ListToolsRequestSchema,
} from "@modelcontextprotocol/sdk/types.js";
import { loadConfig } from "./config.js";
import { createPool } from "./db/pool.js";
import { TOOL_REGISTRY } from "./registry/toolRegistry.js";
import { executeWithValidation } from "./validation/middleware.js";

/**
 * Explicit JSON Schemas exposed to MCP clients (with additionalProperties: false).
 * Risk tier is intentionally NOT an input parameter — it is resolved solely from TOOL_REGISTRY.
 */
const EXPOSED_TOOLS = [
  {
    name: TOOL_REGISTRY.fs_list_dir.name,
    description: `[${TOOL_REGISTRY.fs_list_dir.riskTier}] ${TOOL_REGISTRY.fs_list_dir.description}`,
    inputSchema: {
      type: "object",
      properties: {
        path: {
          type: "string",
          description: "Directory path relative to or inside the Orion sandbox root.",
        },
      },
      required: ["path"],
      additionalProperties: false,
    },
  },
  {
    name: TOOL_REGISTRY.fs_read_file.name,
    description: `[${TOOL_REGISTRY.fs_read_file.riskTier}] ${TOOL_REGISTRY.fs_read_file.description}`,
    inputSchema: {
      type: "object",
      properties: {
        path: {
          type: "string",
          description: "File path relative to or inside the Orion sandbox root.",
        },
      },
      required: ["path"],
      additionalProperties: false,
    },
  },
  {
    name: TOOL_REGISTRY.fs_write_file.name,
    description: `[${TOOL_REGISTRY.fs_write_file.riskTier}] ${TOOL_REGISTRY.fs_write_file.description}`,
    inputSchema: {
      type: "object",
      properties: {
        path: {
          type: "string",
          description: "Target file path relative to or inside the Orion sandbox root.",
        },
        content: {
          type: "string",
          description: "UTF-8 text content to write to the file.",
        },
      },
      required: ["path", "content"],
      additionalProperties: false,
    },
  },
  {
    name: TOOL_REGISTRY.fs_delete_file.name,
    description: `[${TOOL_REGISTRY.fs_delete_file.riskTier}] ${TOOL_REGISTRY.fs_delete_file.description}`,
    inputSchema: {
      type: "object",
      properties: {
        path: {
          type: "string",
          description: "File path to delete inside the Orion sandbox root.",
        },
      },
      required: ["path"],
      additionalProperties: false,
    },
  },
];

async function main(): Promise<void> {
  const config = loadConfig();
  const pool = createPool(config.databaseUrl);

  // Verify database connectivity early (stderr only — stdout is reserved for MCP JSON-RPC)
  await pool.query("SELECT 1");
  console.error(`[orion-mcp] Connected to Postgres. Sandbox root: ${config.sandboxRoot}`);

  const server = new Server(
    {
      name: "orion-mcp-core",
      version: "0.1.0",
    },
    {
      capabilities: {
        tools: {},
      },
    }
  );

  server.setRequestHandler(ListToolsRequestSchema, async () => {
    return { tools: EXPOSED_TOOLS };
  });

  // Every tool call passes raw arguments straight into the single validation middleware
  server.setRequestHandler(CallToolRequestSchema, async (request) => {
    const toolName = request.params.name;
    const rawArgs = request.params.arguments ?? {};

    const outcome = await executeWithValidation(
      { db: pool, sandboxRoot: config.sandboxRoot },
      toolName,
      rawArgs
    );

    if (outcome.status === "ok") {
      return {
        content: [
          {
            type: "text",
            text: JSON.stringify(outcome.data, null, 2),
          },
        ],
      };
    }

    if (outcome.status === "awaiting_approval") {
      return {
        content: [
          {
            type: "text",
            text: JSON.stringify(
              {
                status: "awaiting_approval",
                action_id: outcome.action_id,
                message: outcome.message,
              },
              null,
              2
            ),
          },
        ],
      };
    }

    return {
      isError: true,
      content: [
        {
          type: "text",
          text: JSON.stringify(
            {
              status: "rejected",
              stage: outcome.stage,
              reason: outcome.reason,
            },
            null,
            2
          ),
        },
      ],
    };
  });

  const transport = new StdioServerTransport();
  await server.connect(transport);
  console.error("[orion-mcp] Ready on stdio transport.");

  const shutdown = async () => {
    console.error("[orion-mcp] Shutting down...");
    await pool.end();
    process.exit(0);
  };
  process.on("SIGINT", shutdown);
  process.on("SIGTERM", shutdown);
}

main().catch((err: unknown) => {
  console.error("[orion-mcp] Fatal startup error:", err);
  process.exit(1);
});
