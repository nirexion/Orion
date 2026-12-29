import { z } from "zod";
import type {
  AndroidPermissionSnapshot,
  DeviceCapabilityStore,
  ToolPermissionEvaluation,
} from "../integrations/deviceCapabilities.js";
import { normalizeIntegrationError, type IntegrationErrorCode } from "../integrations/errors.js";
import type { OAuthScope, RiskTier, ToolDefinition } from "../registry/toolRegistry.js";

export type PermissionClass = "read_only" | "normal" | "confirm_required" | "blocked";

export interface OrionMcpToolSpec {
  /** MCP tool name exposed to external AI clients */
  name: string;
  /** Human-friendly title for MCP tool annotations */
  title: string;
  /** Corresponding Android DeviceCommandManager tool name */
  androidEngineTool: string;
  /** Permission classification per Orion policy */
  permissionClass: Exclude<PermissionClass, "blocked">;
  /** Backend/engine risk tier */
  tier: RiskTier;
  /** Required OAuth 2.1 scope */
  scope: OAuthScope;
  readOnly: boolean;
  destructive: boolean;
  idempotent: boolean;
  description: string;
  /** Android API or security restriction note */
  restrictionNote?: string;
  /** Strict Zod input schema (rejects unknown fields) */
  inputSchema: z.ZodObject<z.ZodRawShape>;
}

const SAFE_SETTINGS_PAGES = [
  "accessibility",
  "overlay",
  "notifications",
  "notification_listener",
  "wifi",
  "bluetooth",
  "display",
  "sound",
  "battery",
  "storage",
  "app_info",
  "settings",
] as const;

const SAFE_NAV_ACTIONS = [
  "back",
  "home",
  "recents",
  "notifications",
  "quick_settings",
  "power_dialog",
  "screenshot",
] as const;

const BLOCKED_PACKAGE_SUBSTRINGS = [
  "com.nirexion.orion",
  "bank",
  "wallet",
  "authenticator",
  "keychain",
  "password",
  ".upi",
  "permissioncontroller",
  "packageinstaller",
  "com.android.systemui",
  "com.android.settings.biometrics",
] as const;

export function isBlockedPackage(pkg: string): boolean {
  const lower = pkg.trim().toLowerCase();
  return BLOCKED_PACKAGE_SUBSTRINGS.some((needle) => lower.includes(needle));
}

const safeRelativePathSchema = z
  .string()
  .max(512)
  .refine(
    (val) => {
      const trimmed = val.trim();
      if (trimmed.length === 0) return true;
      if (trimmed.startsWith("content://")) return true;
      if (trimmed.includes("..") || trimmed.startsWith("/") || trimmed.startsWith("\\") || trimmed.includes("\0")) {
        return false;
      }
      return true;
    },
    "Path must be relative to Orion workspace (no '..' or leading '/') or an authorized content:// SAF URI"
  );

const safeFileNameSchema = z
  .string()
  .min(1)
  .max(128)
  .refine(
    (val) => !val.includes("/") && !val.includes("\\") && !val.includes("..") && !val.includes("\0"),
    "File name must not contain path separators or traversal segments"
  );

const packageNameSchema = z
  .string()
  .min(3)
  .max(128)
  .regex(/^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z0-9_]+)+$/, "Invalid Android package name")
  .refine((pkg) => !isBlockedPackage(pkg), "Package is blocked by Orion security policy");

/**
 * Authoritative catalogue of the 14 implemented Orion MCP tools.
 * Every entry maps 1-to-1 to a real Android DeviceCommandManager operation.
 * No unimplemented tools and no fake results.
 */
export const ORION_MCP_TOOLS: readonly OrionMcpToolSpec[] = Object.freeze([
  // --- Read-only operations (T0) ---
  {
    name: "device_get_info",
    title: "Get Device Info",
    androidEngineTool: "device.get_status",
    permissionClass: "read_only",
    tier: "T0",
    scope: "device:read",
    readOnly: true,
    destructive: false,
    idempotent: true,
    description: "Returns Android version, SDK level, manufacturer, model, ABIs, RAM, and storage snapshot.",
    inputSchema: z.object({}).strict(),
  },
  {
    name: "device_get_battery",
    title: "Get Battery Status",
    androidEngineTool: "device.get_battery_status",
    permissionClass: "read_only",
    tier: "T0",
    scope: "device:read",
    readOnly: true,
    destructive: false,
    idempotent: true,
    description: "Returns real battery percentage, charging state, plug type, health, and temperature.",
    inputSchema: z.object({}).strict(),
  },
  {
    name: "device_get_network_status",
    title: "Get Network Status",
    androidEngineTool: "device.get_network_status",
    permissionClass: "read_only",
    tier: "T0",
    scope: "device:read",
    readOnly: true,
    destructive: false,
    idempotent: true,
    description: "Returns active network connectivity, transport (wifi/cellular/ethernet/vpn), validated, and metered flags.",
    inputSchema: z.object({}).strict(),
  },
  {
    name: "device_list_apps",
    title: "List Launchable Apps",
    androidEngineTool: "app.list_launchable",
    permissionClass: "read_only",
    tier: "T0",
    scope: "device:read",
    readOnly: true,
    destructive: false,
    idempotent: true,
    description: "Lists launchable Android applications visible via manifest <queries> filtering (no QUERY_ALL_PACKAGES).",
    restrictionNote: "Android 11+ (API 30+) restricts package visibility to declared <queries> intents.",
    inputSchema: z
      .object({
        query: z.string().max(80).optional().describe("Optional case-insensitive label or package filter."),
      })
      .strict(),
  },
  {
    name: "device_get_screen",
    title: "Get Current Screen Info",
    androidEngineTool: "screen.capture_info",
    permissionClass: "read_only",
    tier: "T0",
    scope: "device:ui",
    readOnly: true,
    destructive: false,
    idempotent: true,
    description:
      "Returns visible screen metadata, redacted Accessibility UI nodes, and (only if user consented to MediaProjection) latest OCR summary.",
    restrictionNote: "Never secretly records the screen. Password, MFA, and denylisted windows are suppressed.",
    inputSchema: z
      .object({
        max_nodes: z.number().int().min(1).max(100).optional().describe("Maximum visible UI nodes to return (1-100)."),
      })
      .strict(),
  },
  {
    name: "device_list_files",
    title: "List Authorized Files",
    androidEngineTool: "file.list",
    permissionClass: "read_only",
    tier: "T0",
    scope: "device:read",
    readOnly: true,
    destructive: false,
    idempotent: true,
    description: "Lists files inside Orion's private workspace or a user-granted SAF folder URI (pass 'roots' to list authorized roots).",
    restrictionNote: "No broad storage permissions. Path traversal ('..') is blocked.",
    inputSchema: z
      .object({
        path: safeRelativePathSchema.optional().describe("Relative workspace path, 'roots', or authorized content:// SAF URI."),
      })
      .strict(),
  },
  {
    name: "device_read_file",
    title: "Read Authorized File",
    androidEngineTool: "file.read",
    permissionClass: "read_only",
    tier: "T0",
    scope: "device:read",
    readOnly: true,
    destructive: false,
    idempotent: true,
    description: "Reads UTF-8 text from a file inside Orion's private workspace or an authorized SAF URI (max 256 KB).",
    restrictionNote: "Path traversal ('..') and ungranted document URIs are blocked.",
    inputSchema: z
      .object({
        path: safeRelativePathSchema.refine((v) => v.trim().length > 0, "File path or URI is required"),
        max_bytes: z.number().int().min(1).max(262_144).optional().describe("Maximum bytes to read (up to 262144)."),
      })
      .strict(),
  },

  // --- Normal operations (T1) ---
  {
    name: "device_launch_app",
    title: "Launch Android App",
    androidEngineTool: "app.launch",
    permissionClass: "normal",
    tier: "T1",
    scope: "device:actions",
    readOnly: false,
    destructive: false,
    idempotent: true,
    description: "Launches an allowed Android application by package name and reports launch status.",
    restrictionNote: "Blocked on Orion itself, system credential dialogs, authenticators, password managers, and banking/wallet apps.",
    inputSchema: z
      .object({
        package_name: packageNameSchema,
      })
      .strict(),
  },
  {
    name: "device_scroll",
    title: "Scroll Active Screen",
    androidEngineTool: "screen.scroll",
    permissionClass: "normal",
    tier: "T1",
    scope: "device:ui",
    readOnly: false,
    destructive: false,
    idempotent: false,
    description: "Scrolls the currently active screen via AccessibilityService in the specified direction.",
    restrictionNote: "Requires AccessibilityService enabled by the user; blocked on denylisted/Orion screens.",
    inputSchema: z
      .object({
        direction: z.enum(["up", "down", "left", "right"]).default("down"),
      })
      .strict(),
  },
  {
    name: "device_press_navigation",
    title: "Press System Navigation",
    androidEngineTool: "screen.press_navigation",
    permissionClass: "normal",
    tier: "T1",
    scope: "device:ui",
    readOnly: false,
    destructive: false,
    idempotent: false,
    description: "Triggers a supported Android Accessibility global navigation action.",
    restrictionNote: "'screenshot' requires Android 9 (API 28+).",
    inputSchema: z
      .object({
        action: z.enum(SAFE_NAV_ACTIONS),
      })
      .strict(),
  },
  {
    name: "device_create_file",
    title: "Create Authorized File",
    androidEngineTool: "file.create",
    permissionClass: "normal",
    tier: "T1",
    scope: "device:actions",
    readOnly: false,
    destructive: false,
    idempotent: false,
    description: "Creates a UTF-8 file inside Orion's private workspace or a writable user-granted SAF folder (max 512 KB).",
    restrictionNote: "Broad external storage access is blocked.",
    inputSchema: z
      .object({
        directory: safeRelativePathSchema.optional(),
        file_name: safeFileNameSchema,
        content: z.string().max(524_288).default(""),
        mime_type: z.string().min(3).max(80).optional(),
      })
      .strict(),
  },
  {
    name: "device_open_settings",
    title: "Open Android Settings Page",
    androidEngineTool: "system.open_settings",
    permissionClass: "normal",
    tier: "T1",
    scope: "device:actions",
    readOnly: false,
    destructive: false,
    idempotent: true,
    description: "Opens an allowlisted Android Settings page transparently for the user.",
    inputSchema: z
      .object({
        page: z.enum(SAFE_SETTINGS_PAGES),
      })
      .strict(),
  },

  // --- Sensitive operations requiring explicit user confirmation (T2) ---
  {
    name: "device_tap",
    title: "Tap Screen Element (Confirm Required)",
    androidEngineTool: "screen.tap",
    permissionClass: "confirm_required",
    tier: "T2",
    scope: "device:sensitive",
    readOnly: false,
    destructive: true,
    idempotent: false,
    description:
      "Requests explicit user confirmation on Android before tapping a visible UI element by text, resource_id, or (x, y) coordinates.",
    restrictionNote: "Always requires T2 user confirmation. Blocked on Orion UI and denylisted apps.",
    inputSchema: z
      .object({
        text: z.string().min(1).max(160).optional(),
        resource_id: z.string().min(1).max(160).optional(),
        x: z.number().finite().min(0).max(10_000).optional(),
        y: z.number().finite().min(0).max(10_000).optional(),
        summary: z.string().min(4).max(240).optional(),
      })
      .strict()
      .refine(
        (v) => Boolean(v.text || v.resource_id || (v.x !== undefined && v.y !== undefined)),
        "Provide text, resource_id, or both x and y coordinates"
      ),
  },
  {
    name: "device_type_text",
    title: "Type Text (Confirm Required)",
    androidEngineTool: "screen.enter_text",
    permissionClass: "confirm_required",
    tier: "T2",
    scope: "device:sensitive",
    readOnly: false,
    destructive: true,
    idempotent: false,
    description:
      "Requests explicit user confirmation on Android before entering text into a non-password editable UI field.",
    restrictionNote: "Always requires T2 user confirmation. Password, PIN, and MFA inputs are hard-blocked.",
    inputSchema: z
      .object({
        target: z.string().max(160).optional().describe("Optional hint/label for the target editable field."),
        text: z.string().min(1).max(2000),
        summary: z.string().min(4).max(240).optional(),
      })
      .strict(),
  },
]);

export const ORION_MCP_TOOL_MAP: Readonly<Record<string, OrionMcpToolSpec>> = Object.freeze(
  Object.fromEntries(ORION_MCP_TOOLS.map((t) => [t.name, t]))
);

/**
 * Operations that are permanently blocked by policy and never exposed to MCP clients.
 */
export const BLOCKED_OPERATIONS: ReadonlyArray<{ operation: string; reason: string }> = Object.freeze([
  { operation: "Arbitrary remote shell / ADB execution", reason: "No shell tool exists; strict tool allowlist enforced." },
  { operation: "Silent or background screen recording", reason: "MediaProjection requires explicit per-session OS consent." },
  { operation: "Reading or typing into password / PIN / biometric fields", reason: "Hard-blocked in Android AccessibilityController." },
  { operation: "Direct SMS sending or automatic phone call placement", reason: "Only user-confirmed drafts/dialer intents are permitted." },
  { operation: "Broad storage scanning (READ_EXTERNAL_STORAGE / MANAGE_EXTERNAL_STORAGE)", reason: "Disallowed by Google Play policy and Orion sandbox design." },
  { operation: "Silent app installation, uninstallation, or hidden settings mutation", reason: "Restricted to system/MDM apps on standard Android." },
  { operation: "Automation inside Orion approval UI, banking, wallet, or authenticator apps", reason: "Blocked by OrionDeviceSecurityPolicy denylist and self-protection." },
]);

export function toRegistryDefinitions(): Record<string, ToolDefinition> {
  const out: Record<string, ToolDefinition> = {};
  for (const spec of ORION_MCP_TOOLS) {
    out[spec.name] = {
      name: spec.name,
      tier: spec.tier,
      scope: spec.scope,
      readOnly: spec.readOnly,
      destructive: spec.destructive,
      idempotent: spec.idempotent,
      description: spec.description,
      schema: spec.inputSchema,
    };
  }
  return out;
}

export interface StructuredMcpToolOutput {
  ok: boolean;
  tool: string;
  command_id: string | null;
  permission_class: Exclude<PermissionClass, "blocked">;
  risk_tier: RiskTier;
  status: "completed" | "awaiting_approval" | "failed" | "blocked" | "timeout";
  data: Record<string, unknown>;
  error: {
    code: string;
    integration_code: IntegrationErrorCode;
    message: string;
    retryable: boolean;
  } | null;
}

export function buildToolInputJsonSchema(spec: OrionMcpToolSpec): Record<string, unknown> {
  try {
    const schema = z.toJSONSchema(spec.inputSchema, { io: "input" });
    return schema as Record<string, unknown>;
  } catch {
    return {
      type: "object",
      additionalProperties: false,
      properties: {},
    };
  }
}

export interface DiscoveredMcpToolInfo {
  name: string;
  title: string;
  androidEngineTool: string;
  permissionClass: Exclude<PermissionClass, "blocked">;
  riskTier: RiskTier;
  requiredScope: OAuthScope;
  readOnly: boolean;
  destructive: boolean;
  idempotent: boolean;
  description: string;
  restrictionNote: string | null;
  inputSchema: Record<string, unknown>;
  availability?: ToolPermissionEvaluation;
}

export function buildToolCatalogueWithPermissions(options?: {
  capabilityStore: DeviceCapabilityStore;
  online: boolean;
  snapshot: AndroidPermissionSnapshot | null;
  grantedScopes?: readonly string[];
}): DiscoveredMcpToolInfo[] {
  return ORION_MCP_TOOLS.map((t) => ({
    name: t.name,
    title: t.title,
    androidEngineTool: t.androidEngineTool,
    permissionClass: t.permissionClass,
    riskTier: t.tier,
    requiredScope: t.scope,
    readOnly: t.readOnly,
    destructive: t.destructive,
    idempotent: t.idempotent,
    description: t.description,
    restrictionNote: t.restrictionNote ?? null,
    inputSchema: buildToolInputJsonSchema(t),
    availability: options
      ? options.capabilityStore.evaluateTool(
          t.name,
          options.online,
          options.snapshot,
          options.grantedScopes,
          t.scope
        )
      : undefined,
  }));
}

export function formatStructuredResult(
  spec: OrionMcpToolSpec,
  result: { ok: boolean; commandId?: string; errorCode?: string; data: Record<string, unknown> }
): {
  isError: boolean;
  structuredContent: StructuredMcpToolOutput;
  content: Array<{ type: "text"; text: string }>;
} {
  const isAwaiting = result.ok && result.data.status === "awaiting_approval";
  const normalized = !result.ok
    ? normalizeIntegrationError(
        result.errorCode,
        typeof result.data.error === "string" ? result.data.error : undefined
      )
    : null;
  const isTimeout = normalized?.code === "EXECUTION_TIMEOUT";
  const isBlocked =
    !result.ok &&
    (normalized?.code === "PERMISSION_DENIED" ||
      normalized?.code === "TOOL_UNAVAILABLE" ||
      normalized?.code === "AUTHENTICATION_FAILURE" ||
      result.errorCode === "INVALID_ARGUMENTS" ||
      result.errorCode === "REPLAY_DETECTED" ||
      result.errorCode === "TIMESTAMP_OUT_OF_WINDOW");

  const status: StructuredMcpToolOutput["status"] = isAwaiting
    ? "awaiting_approval"
    : result.ok
      ? "completed"
      : isTimeout
        ? "timeout"
        : isBlocked
          ? "blocked"
          : "failed";

  const structuredContent: StructuredMcpToolOutput = {
    ok: result.ok,
    tool: spec.name,
    command_id: result.commandId ?? (typeof result.data.command_id === "string" ? result.data.command_id : null),
    permission_class: spec.permissionClass,
    risk_tier: spec.tier,
    status,
    data: result.ok ? result.data : {},
    error: normalized
      ? {
          code: result.errorCode || normalized.code,
          integration_code: normalized.code,
          message: normalized.message,
          retryable: normalized.retryable,
        }
      : null,
  };

  return {
    isError: !result.ok,
    structuredContent,
    content: [{ type: "text", text: JSON.stringify(structuredContent) }],
  };
}
