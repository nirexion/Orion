import { z } from "zod";
import { toRegistryDefinitions } from "../mcp/orionMcpTools.js";

export type RiskTier = "T0" | "T1" | "T2";
export type OAuthScope = "device:read" | "device:actions" | "device:ui" | "device:sensitive";

export interface ToolDefinition {
  name: string;
  tier: RiskTier;
  scope: OAuthScope;
  readOnly: boolean;
  destructive: boolean;
  idempotent: boolean;
  description: string;
  schema: z.ZodTypeAny;
}

const packageNameSchema = z
  .string()
  .min(3)
  .max(128)
  .regex(/^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z0-9_]+)+$/);

const httpsUrlSchema = z
  .string()
  .url()
  .max(2048)
  .refine((value) => {
    try {
      const parsed = new URL(value);
      return parsed.protocol === "https:";
    } catch {
      return false;
    }
  }, "Only https:// URLs are permitted");

const emptyArgs = z.object({}).strict();

/**
 * Authoritative server-side tool registry.
 * Every schema uses .strict() to reject unknown keys (including spoofed `tier` or `approved` fields).
 */
export const TOOL_REGISTRY: Readonly<Record<string, ToolDefinition>> = Object.freeze({
  "device.get_status": {
    name: "device.get_status",
    tier: "T0",
    scope: "device:read",
    readOnly: true,
    destructive: false,
    idempotent: true,
    description: "Battery %, charging, network type, screen state, and active foreground package.",
    schema: emptyArgs,
  },
  "device.list_apps": {
    name: "device.list_apps",
    tier: "T0",
    scope: "device:read",
    readOnly: true,
    destructive: false,
    idempotent: true,
    description: "Lists launchable apps declared in manifest <queries> (label and packageName).",
    schema: emptyArgs,
  },
  "device.get_clipboard_meta": {
    name: "device.get_clipboard_meta",
    tier: "T0",
    scope: "device:read",
    readOnly: true,
    destructive: false,
    idempotent: true,
    description: "Returns clipboard byte length and MIME type only (never raw content).",
    schema: emptyArgs,
  },
  "action.get_status": {
    name: "action.get_status",
    tier: "T0",
    scope: "device:read",
    readOnly: true,
    destructive: false,
    idempotent: true,
    description: "Checks status of a pending or completed T2 action_id.",
    schema: z.object({ action_id: z.string().min(8).max(128).regex(/^[a-zA-Z0-9_-]+$/) }).strict(),
  },
  "android.open_app": {
    name: "android.open_app",
    tier: "T1",
    scope: "device:actions",
    readOnly: false,
    destructive: false,
    idempotent: true,
    description: "Launches an installed app by Android package name.",
    schema: z.object({ package_name: packageNameSchema }).strict(),
  },
  "android.open_url": {
    name: "android.open_url",
    tier: "T1",
    scope: "device:actions",
    readOnly: false,
    destructive: false,
    idempotent: true,
    description: "Opens an https:// URL in the default browser.",
    schema: z.object({ url: httpsUrlSchema }).strict(),
  },
  "android.set_alarm": {
    name: "android.set_alarm",
    tier: "T1",
    scope: "device:actions",
    readOnly: false,
    destructive: false,
    idempotent: false,
    description: "Creates an alarm using AlarmClock.ACTION_SET_ALARM.",
    schema: z
      .object({
        hour: z.number().int().min(0).max(23),
        minute: z.number().int().min(0).max(59),
        label: z.string().min(1).max(80).optional(),
      })
      .strict(),
  },
  "android.set_timer": {
    name: "android.set_timer",
    tier: "T1",
    scope: "device:actions",
    readOnly: false,
    destructive: false,
    idempotent: false,
    description: "Starts a countdown timer using AlarmClock.ACTION_SET_TIMER.",
    schema: z
      .object({
        seconds: z.number().int().min(1).max(86400),
        label: z.string().min(1).max(80).optional(),
      })
      .strict(),
  },
  "android.create_draft_message": {
    name: "android.create_draft_message",
    tier: "T1",
    scope: "device:actions",
    readOnly: false,
    destructive: false,
    idempotent: false,
    description: "Opens SMS or email composer pre-filled (never auto-sends).",
    schema: z
      .object({
        channel: z.enum(["sms", "email"]),
        recipient: z.string().min(1).max(254),
        subject: z.string().max(160).optional(),
        body: z.string().max(2000),
      })
      .strict(),
  },
  "android.media_control": {
    name: "android.media_control",
    tier: "T1",
    scope: "device:actions",
    readOnly: false,
    destructive: false,
    idempotent: false,
    description: "Dispatches play/pause/next/previous media control or volume adjustment.",
    schema: z
      .object({
        action: z.enum(["play_pause", "next", "previous", "volume_up", "volume_down", "mute"]),
      })
      .strict(),
  },
  "android.share_text": {
    name: "android.share_text",
    tier: "T1",
    scope: "device:actions",
    readOnly: false,
    destructive: false,
    idempotent: false,
    description: "Opens the system share sheet for plain text.",
    schema: z.object({ text: z.string().min(1).max(4000) }).strict(),
  },
  "ui.get_screen_tree": {
    name: "ui.get_screen_tree",
    tier: "T0",
    scope: "device:ui",
    readOnly: true,
    destructive: false,
    idempotent: true,
    description: "Returns compact pruned Accessibility UI tree JSON (<=120 nodes, <=24 KB, passwords masked).",
    schema: emptyArgs,
  },
  "ui.tap_node": {
    name: "ui.tap_node",
    tier: "T1",
    scope: "device:ui",
    readOnly: false,
    destructive: false,
    idempotent: false,
    description: "Taps a visible node by nodeId. Auto-escalates to T2 on sensitive action labels.",
    schema: z
      .object({
        node_id: z.string().min(1).max(128).regex(/^[a-zA-Z0-9_.:-]+$/),
        label_hint: z.string().max(120).optional(),
      })
      .strict(),
  },
  "ui.type_text": {
    name: "ui.type_text",
    tier: "T1",
    scope: "device:ui",
    readOnly: false,
    destructive: false,
    idempotent: false,
    description: "Types text into a focused editable node (blocked on password inputs).",
    schema: z.object({ text: z.string().max(1000) }).strict(),
  },
  "ui.scroll": {
    name: "ui.scroll",
    tier: "T1",
    scope: "device:ui",
    readOnly: false,
    destructive: false,
    idempotent: false,
    description: "Scrolls visible container in the requested direction.",
    schema: z.object({ direction: z.enum(["up", "down", "left", "right"]) }).strict(),
  },
  "ui.global_action": {
    name: "ui.global_action",
    tier: "T1",
    scope: "device:ui",
    readOnly: false,
    destructive: false,
    idempotent: false,
    description: "Performs system back, home, recents, or notifications global action.",
    schema: z.object({ action: z.enum(["back", "home", "recents", "notifications"]) }).strict(),
  },
  "comms.send_confirmation": {
    name: "comms.send_confirmation",
    tier: "T2",
    scope: "device:sensitive",
    readOnly: false,
    destructive: true,
    idempotent: false,
    description: "Pauses for explicit one-tap user confirmation on Android before sending or deleting.",
    schema: z
      .object({
        target_app: z.string().min(1).max(80),
        summary: z.string().min(4).max(240),
      })
      .strict(),
  },
  ...toRegistryDefinitions(),
});

const SENSITIVE_LABEL_PATTERN = /\b(send|pay|buy|purchase|transfer|confirm|delete|remove|uninstall|wipe|factory reset|authorize|approve|submit order)\b/i;

export function resolveEffectiveTier(tool: ToolDefinition, parsedArgs: Record<string, unknown>): RiskTier {
  if (tool.tier === "T2") return "T2";
  if (tool.name === "ui.tap_node" && typeof parsedArgs.label_hint === "string") {
    if (SENSITIVE_LABEL_PATTERN.test(parsedArgs.label_hint)) {
      return "T2";
    }
  }
  return tool.tier;
}

export function validateToolInvocation(toolName: string, rawArgs: unknown): {
  tool: ToolDefinition;
  args: Record<string, unknown>;
  effectiveTier: RiskTier;
} {
  if (typeof toolName !== "string" || !Object.hasOwn(TOOL_REGISTRY, toolName)) {
    throw new Error(`UNKNOWN_TOOL:${String(toolName).slice(0, 64)}`);
  }
  const tool = TOOL_REGISTRY[toolName]!;
  const parsed = tool.schema.safeParse(rawArgs ?? {});
  if (!parsed.success) {
    throw new Error(`INVALID_ARGUMENTS:${parsed.error.issues.map((i) => i.message).join("; ")}`);
  }
  const args = parsed.data as Record<string, unknown>;
  return { tool, args, effectiveTier: resolveEffectiveTier(tool, args) };
}
