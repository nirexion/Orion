import { McpServer } from "@modelcontextprotocol/sdk/server/mcp.js";
import type { AccessTokenClaims } from "../auth/oauth21.js";
import type { DeviceCapabilityStore } from "../integrations/deviceCapabilities.js";
import { PROVIDER_COMPATIBILITY_REGISTRY } from "../integrations/providerRegistry.js";
import type { CommandRouter } from "../router/commandRouter.js";
import {
  BLOCKED_OPERATIONS,
  ORION_MCP_TOOLS,
  buildToolCatalogueWithPermissions,
  formatStructuredResult,
} from "./orionMcpTools.js";

export interface ScopedMcpServerOptions {
  capabilityStore?: DeviceCapabilityStore;
  isDeviceOnline?: (userId: string, deviceId: string) => boolean;
}

/**
 * Builds an official @modelcontextprotocol/sdk McpServer bound strictly to the
 * verified OAuth 2.1 caller claims.
 *
 * Exposes ONLY the 14 implemented Orion device tools backed by the Android
 * Device Execution Engine. Zero placeholder tools, zero fake results.
 */
export function createScopedMcpServer(
  router: CommandRouter,
  claims: AccessTokenClaims,
  options: ScopedMcpServerOptions = {}
): McpServer {
  const server = new McpServer({
    name: "orion-android-mcp",
    version: "1.1.0",
  });

  const registerTool = server.registerTool.bind(server) as unknown as (
    name: string,
    config: {
      title: string;
      description: string;
      inputSchema: unknown;
      annotations: {
        title: string;
        readOnlyHint: boolean;
        destructiveHint: boolean;
        idempotentHint: boolean;
        openWorldHint: boolean;
      };
    },
    cb: (args: Record<string, unknown>) => Promise<{
      isError: boolean;
      structuredContent: Record<string, unknown>;
      content: Array<{ type: "text"; text: string }>;
    }>
  ) => void;

  for (const spec of ORION_MCP_TOOLS) {
    registerTool(
      spec.name,
      {
        title: spec.title,
        description: spec.restrictionNote
          ? `${spec.description} [${spec.permissionClass}] ${spec.restrictionNote}`
          : `${spec.description} [${spec.permissionClass}]`,
        inputSchema: spec.inputSchema,
        annotations: {
          title: spec.title,
          readOnlyHint: spec.readOnly,
          destructiveHint: spec.destructive,
          idempotentHint: spec.idempotent,
          openWorldHint: true,
        },
      },
      async (args: Record<string, unknown>) => {
        // Reflect real reported Android permission state before forwarding
        if (options.capabilityStore) {
          const online = options.isDeviceOnline ? options.isDeviceOnline(claims.sub, claims.did) : true;
          const snapshot = options.capabilityStore.getSnapshot(claims.sub, claims.did);
          if (online && snapshot) {
            const evalResult = options.capabilityStore.evaluateTool(
              spec.name,
              online,
              snapshot,
              claims.scopes,
              spec.scope
            );
            if (!evalResult.available && evalResult.status === "paused_or_stopped") {
              return formatStructuredResult(spec, {
                ok: false,
                errorCode: "PERMISSION_DENIED",
                data: { error: evalResult.reason || "Device automation paused or stopped." },
              }) as unknown as {
                isError: boolean;
                structuredContent: Record<string, unknown>;
                content: Array<{ type: "text"; text: string }>;
              };
            }
            if (
              !evalResult.available &&
              evalResult.status === "missing_permission" &&
              evalResult.missingPermissions.includes("android:accessibility_service")
            ) {
              return formatStructuredResult(spec, {
                ok: false,
                errorCode: "ACCESSIBILITY_REQUIRED",
                data: { error: evalResult.reason || "Android AccessibilityService is not enabled." },
              }) as unknown as {
                isError: boolean;
                structuredContent: Record<string, unknown>;
                content: Array<{ type: "text"; text: string }>;
              };
            }
          }
        }

        const result = await router.execute(claims, spec.name, args ?? {});
        return formatStructuredResult(spec, result) as unknown as {
          isError: boolean;
          structuredContent: Record<string, unknown>;
          content: Array<{ type: "text"; text: string }>;
        };
      }
    );
  }

  // Read-only MCP resources describing live device status, capabilities, tool catalogue & provider compatibility
  server.resource("device-status", "orion://device/status", async (uri) => {
    const result = await router.execute(claims, "device_get_info", {});
    return {
      contents: [
        {
          uri: uri.href,
          mimeType: "application/json",
          text: JSON.stringify(result.data),
        },
      ],
    };
  });

  server.resource("device-capabilities", "orion://device/capabilities", async (uri) => {
    const online = options.isDeviceOnline ? options.isDeviceOnline(claims.sub, claims.did) : false;
    const snapshot = options.capabilityStore?.getSnapshot(claims.sub, claims.did) ?? null;
    return {
      contents: [
        {
          uri: uri.href,
          mimeType: "application/json",
          text: JSON.stringify({
            deviceId: claims.did,
            online,
            capabilities: snapshot,
            grantedScopes: claims.scopes,
          }),
        },
      ],
    };
  });

  server.resource("tool-catalogue", "orion://tools/catalogue", async (uri) => {
    const online = options.isDeviceOnline ? options.isDeviceOnline(claims.sub, claims.did) : true;
    const snapshot = options.capabilityStore?.getSnapshot(claims.sub, claims.did) ?? null;
    const tools = options.capabilityStore
      ? buildToolCatalogueWithPermissions({
          capabilityStore: options.capabilityStore,
          online,
          snapshot,
          grantedScopes: claims.scopes,
        })
      : buildToolCatalogueWithPermissions();
    return {
      contents: [
        {
          uri: uri.href,
          mimeType: "application/json",
          text: JSON.stringify({
            server: "orion-android-mcp",
            version: "1.1.0",
            deviceOnline: online,
            tools,
            blockedOperations: BLOCKED_OPERATIONS,
          }),
        },
      ],
    };
  });

  server.resource("provider-compatibility", "orion://providers/compatibility", async (uri) => ({
    contents: [
      {
        uri: uri.href,
        mimeType: "application/json",
        text: JSON.stringify({
          providers: PROVIDER_COMPATIBILITY_REGISTRY,
        }),
      },
    ],
  }));

  return server;
}
