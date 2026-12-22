import { z } from "zod";

/**
 * Orion Static Tool Registry (Phase 1)
 *
 * Every tool's risk tier is declared statically here and looked up by the server
 * at call time. Any tier/risk field supplied by the model is rejected by `.strict()`.
 *
 * Risk Tiers:
 *   T0 = Read-only (auto-run when validated)
 *   T1 = Reversible write (auto-run when validated inside sandbox)
 *   T2 = Destructive (queued in pending_actions for human approval)
 */
export type RiskTier = "T0" | "T1" | "T2";

export const fsListDirSchema = z
  .object({
    path: z
      .string()
      .min(1, "path must not be empty")
      .describe("Directory path relative to or inside the Orion sandbox root."),
  })
  .strict();

export const fsReadFileSchema = z
  .object({
    path: z
      .string()
      .min(1, "path must not be empty")
      .describe("File path relative to or inside the Orion sandbox root."),
  })
  .strict();

export const fsWriteFileSchema = z
  .object({
    path: z
      .string()
      .min(1, "path must not be empty")
      .describe("Target file path relative to or inside the Orion sandbox root."),
    content: z
      .string()
      .max(2 * 1024 * 1024, "content exceeds 2 MiB safety limit")
      .describe("UTF-8 text content to write to the file."),
  })
  .strict();

export const fsDeleteFileSchema = z
  .object({
    path: z
      .string()
      .min(1, "path must not be empty")
      .describe("File path to delete inside the Orion sandbox root."),
  })
  .strict();

export type FsListDirInput = z.infer<typeof fsListDirSchema>;
export type FsReadFileInput = z.infer<typeof fsReadFileSchema>;
export type FsWriteFileInput = z.infer<typeof fsWriteFileSchema>;
export type FsDeleteFileInput = z.infer<typeof fsDeleteFileSchema>;

export interface ToolDefinition<TSchema extends z.ZodTypeAny = z.ZodTypeAny> {
  name: string;
  riskTier: RiskTier;
  description: string;
  inputSchema: TSchema;
}

export const TOOL_REGISTRY = {
  fs_list_dir: {
    name: "fs_list_dir",
    riskTier: "T0",
    description: "List files and subdirectories inside the Orion sandbox root.",
    inputSchema: fsListDirSchema,
  },
  fs_read_file: {
    name: "fs_read_file",
    riskTier: "T0",
    description: "Read a UTF-8 text file inside the Orion sandbox root.",
    inputSchema: fsReadFileSchema,
  },
  fs_write_file: {
    name: "fs_write_file",
    riskTier: "T1",
    description:
      "Create or overwrite a UTF-8 text file inside the Orion sandbox root (creates parent directories inside the sandbox as needed).",
    inputSchema: fsWriteFileSchema,
  },
  fs_delete_file: {
    name: "fs_delete_file",
    riskTier: "T2",
    description:
      "Delete a single file inside the Orion sandbox root. Destructive (T2): queued in pending_actions for explicit human approval before execution.",
    inputSchema: fsDeleteFileSchema,
  },
} as const satisfies Record<string, ToolDefinition>;

export type RegisteredToolName = keyof typeof TOOL_REGISTRY;

export function lookupTool(toolName: string): ToolDefinition | null {
  if (Object.prototype.hasOwnProperty.call(TOOL_REGISTRY, toolName)) {
    return TOOL_REGISTRY[toolName as RegisteredToolName];
  }
  return null;
}
