export type ProviderId = "chatgpt" | "gemini" | "claude" | "other_mcp";

export type CompatibilityStatus =
  | "verified_sdk"
  | "protocol_tested_harness"
  | "requires_public_https"
  | "unsupported_consumer_mobile";

export type ClientSurface =
  | "web"
  | "desktop"
  | "cli"
  | "enterprise"
  | "mobile_consumer"
  | "sdk";

export type SupportedMcpTransport = "streamable-http" | "sse_legacy" | "stdio_not_remote";

export const SUPPORTED_MCP_PROTOCOL_VERSIONS = [
  "2025-11-25",
  "2025-06-18",
  "2025-03-26",
  "2024-11-05",
] as const;

export interface HostSurfaceCompatibility {
  surface: ClientSurface;
  label: string;
  supported: boolean;
  compatibilityStatus: CompatibilityStatus;
  notes: string;
}

export interface ProviderCompatibilityEntry {
  providerId: ProviderId;
  providerName: string;
  vendor: string;
  clientHost: string;
  supportedTransports: SupportedMcpTransport[];
  preferredTransport: SupportedMcpTransport;
  authRequirements: {
    modes: Array<"oauth2.1_pkce" | "bearer_token">;
    requiresPublicHttps: boolean;
    supportsDynamicClientRegistration: boolean;
    requiredScopes: string[];
    notes: string;
  };
  compatibilityStatus: CompatibilityStatus;
  compatibilitySummary: string;
  liveVendorTestPerformed: boolean;
  consumerMobileNote: string;
  connectionInstructions: string[];
  surfaces: HostSurfaceCompatibility[];
  officialDocsUrl: string;
  matchKeywords: string[];
  allowedRedirectHint: string[];
}

export const PROVIDER_COMPATIBILITY_REGISTRY: readonly ProviderCompatibilityEntry[] = Object.freeze([
  {
    providerId: "chatgpt",
    providerName: "ChatGPT",
    vendor: "OpenAI",
    clientHost: "ChatGPT Web & Desktop (Custom Remote MCP Connector)",
    supportedTransports: ["streamable-http", "sse_legacy"],
    preferredTransport: "streamable-http",
    authRequirements: {
      modes: ["oauth2.1_pkce", "bearer_token"],
      requiresPublicHttps: true,
      supportsDynamicClientRegistration: true,
      requiredScopes: ["device:read", "device:actions", "device:ui", "device:sensitive"],
      notes:
        "Supports OAuth 2.1 with PKCE S256 (RFC 9728 Protected Resource Metadata + RFC 8414 Authorization Server Metadata + DCR / CIMD) or Bearer token.",
    },
    compatibilityStatus: "protocol_tested_harness",
    compatibilitySummary:
      "Protocol-compatible via Streamable HTTP + OAuth 2.1 PKCE (verified with automated harness; live OpenAI cloud test not run in this environment).",
    liveVendorTestPerformed: false,
    consumerMobileNote:
      "Configure custom MCP servers in ChatGPT Web or Desktop. Consumer mobile app access depends on synced account connectors and client version — Orion never assumes direct local Android access from the ChatGPT mobile app.",
    connectionInstructions: [
      "Pair your Android device with the Orion gateway over outbound WSS and confirm it is online.",
      "Deploy or expose the Orion gateway over a publicly trusted HTTPS URL (localhost is unreachable from OpenAI cloud).",
      "In ChatGPT Web/Desktop, open Plugins / Settings -> Add custom MCP server and paste the Orion Streamable HTTP endpoint (/mcp).",
      "Complete OAuth 2.1 PKCE sign-in (or supply a scoped Bearer token) and review granted scopes.",
      "Sensitive actions (device_tap, device_type_text) always pause for explicit one-tap confirmation on Android.",
    ],
    surfaces: [
      {
        surface: "web",
        label: "ChatGPT Web (chatgpt.com)",
        supported: true,
        compatibilityStatus: "protocol_tested_harness",
        notes: "Primary documented setup surface for custom remote MCP servers.",
      },
      {
        surface: "desktop",
        label: "ChatGPT Desktop",
        supported: true,
        compatibilityStatus: "protocol_tested_harness",
        notes: "Supports remote Streamable HTTP MCP connectors using the synced connector configuration.",
      },
      {
        surface: "mobile_consumer",
        label: "ChatGPT Mobile App (iOS / Android)",
        supported: false,
        compatibilityStatus: "unsupported_consumer_mobile",
        notes:
          "Cannot create arbitrary local/LAN MCP server connections directly. Only cloud-synced connectors granted on Web/Desktop may appear depending on account tier and app version.",
      },
    ],
    officialDocsUrl: "https://platform.openai.com/docs/guides/tools-connectors-mcp",
    matchKeywords: ["chatgpt", "openai", "gpt"],
    allowedRedirectHint: ["https://chatgpt.com/*", "https://chat.openai.com/*"],
  },
  {
    providerId: "gemini",
    providerName: "Gemini",
    vendor: "Google",
    clientHost: "Gemini CLI (@google/gemini-cli) & Gemini Enterprise MCP Data Store",
    supportedTransports: ["streamable-http"],
    preferredTransport: "streamable-http",
    authRequirements: {
      modes: ["oauth2.1_pkce", "bearer_token"],
      requiresPublicHttps: true,
      supportsDynamicClientRegistration: true,
      requiredScopes: ["device:read", "device:actions", "device:ui", "device:sensitive"],
      notes:
        "Gemini CLI supports Streamable HTTP (httpUrl) with Authorization: Bearer headers. Gemini Enterprise requires Streamable HTTP with publicly trusted TLS (legacy SSE is not supported).",
    },
    compatibilityStatus: "protocol_tested_harness",
    compatibilitySummary:
      "Protocol-compatible for Gemini CLI & Gemini Enterprise over Streamable HTTP (verified with automated harness; live Google hosted test not run in this environment).",
    liveVendorTestPerformed: false,
    consumerMobileNote:
      "The standard consumer Gemini mobile app does NOT support adding arbitrary custom MCP server endpoints directly. Use Gemini CLI or Gemini Enterprise with an approved HTTPS endpoint.",
    connectionInstructions: [
      "Pair your Android device with the Orion gateway over outbound WSS and confirm it is online.",
      "For Gemini CLI, add the Orion httpUrl entry and Bearer token header to ~/.gemini/settings.json (or use `gemini mcp add`).",
      "For Gemini Enterprise, register the public HTTPS /mcp endpoint as a custom Streamable HTTP MCP data store with publicly trusted TLS.",
      "Do NOT use legacy SSE transport with Gemini Enterprise — Streamable HTTP is required.",
      "Verify discovered tools reflect your Android device's live granted permissions before running actions.",
    ],
    surfaces: [
      {
        surface: "cli",
        label: "Gemini CLI (@google/gemini-cli)",
        supported: true,
        compatibilityStatus: "protocol_tested_harness",
        notes: "Supports remote Streamable HTTP MCP servers via httpUrl and headers in ~/.gemini/settings.json.",
      },
      {
        surface: "enterprise",
        label: "Gemini Enterprise / Web (Custom MCP Data Store)",
        supported: true,
        compatibilityStatus: "requires_public_https",
        notes: "Requires Streamable HTTP and publicly trusted TLS (or Google Cloud Agent Gateway). SSE is unsupported.",
      },
      {
        surface: "mobile_consumer",
        label: "Consumer Gemini Mobile App",
        supported: false,
        compatibilityStatus: "unsupported_consumer_mobile",
        notes: "Does not expose a documented interface for connecting arbitrary custom third-party MCP servers.",
      },
    ],
    officialDocsUrl: "https://github.com/google-gemini/gemini-cli",
    matchKeywords: ["gemini", "google", "bard"],
    allowedRedirectHint: ["https://gemini.google.com/*", "http://127.0.0.1/*"],
  },
  {
    providerId: "claude",
    providerName: "Claude",
    vendor: "Anthropic",
    clientHost: "claude.ai, Claude Desktop & Claude Code (Custom Remote MCP)",
    supportedTransports: ["streamable-http", "sse_legacy"],
    preferredTransport: "streamable-http",
    authRequirements: {
      modes: ["oauth2.1_pkce", "bearer_token"],
      requiresPublicHttps: true,
      supportsDynamicClientRegistration: true,
      requiredScopes: ["device:read", "device:actions", "device:ui", "device:sensitive"],
      notes:
        "Anthropic's cloud dispatches remote MCP requests to your public HTTPS endpoint with OAuth 2.1 PKCE (DCR + RFC 9728 discovery). Claude Code also supports `--transport http` with Bearer headers.",
    },
    compatibilityStatus: "protocol_tested_harness",
    compatibilitySummary:
      "Protocol-compatible via Streamable HTTP + OAuth 2.1 PKCE (verified with automated harness; live Anthropic cloud test not run in this environment).",
    liveVendorTestPerformed: false,
    consumerMobileNote:
      "Custom remote MCP connectors are configured via claude.ai or Claude Desktop using a public HTTPS endpoint (private LAN IPs are unreachable from Anthropic cloud). Configured remote connectors sync to Claude mobile apps.",
    connectionInstructions: [
      "Pair your Android device with the Orion gateway over outbound WSS and confirm it is online.",
      "Expose the Orion gateway over public HTTPS (port 443) so Anthropic's cloud can reach /mcp.",
      "In claude.ai or Claude Desktop, open Settings -> Connectors / Integrations -> Add custom connector and enter the /mcp URL.",
      "For Claude Code, run `claude mcp add --transport http orion <MCP_URL>` with your scoped Bearer token or OAuth flow.",
      "Approve sensitive T2 device actions directly on your Android screen when requested.",
    ],
    surfaces: [
      {
        surface: "web",
        label: "claude.ai Web",
        supported: true,
        compatibilityStatus: "protocol_tested_harness",
        notes: "Primary surface for registering custom remote MCP connectors over HTTPS.",
      },
      {
        surface: "desktop",
        label: "Claude Desktop",
        supported: true,
        compatibilityStatus: "protocol_tested_harness",
        notes: "Uses Anthropic cloud remote connectors for HTTPS Streamable HTTP endpoints.",
      },
      {
        surface: "cli",
        label: "Claude Code CLI",
        supported: true,
        compatibilityStatus: "protocol_tested_harness",
        notes: "Supports `claude mcp add --transport http` with OAuth or Authorization header.",
      },
      {
        surface: "mobile_consumer",
        label: "Claude Mobile App (iOS / Android)",
        supported: false,
        compatibilityStatus: "unsupported_consumer_mobile",
        notes:
          "Cannot connect directly to local/LAN Android MCP servers; remote connectors must first be registered with a public HTTPS URL via web/desktop.",
      },
    ],
    officialDocsUrl: "https://docs.anthropic.com/en/docs/agents-and-tools/remote-mcp-servers",
    matchKeywords: ["claude", "anthropic"],
    allowedRedirectHint: ["https://claude.ai/*", "https://*.anthropic.com/*"],
  },
  {
    providerId: "other_mcp",
    providerName: "Other MCP-Compatible Clients",
    vendor: "Open MCP Ecosystem",
    clientHost: "Official @modelcontextprotocol/sdk, MCP Inspector, VS Code, Cursor & custom agents",
    supportedTransports: ["streamable-http"],
    preferredTransport: "streamable-http",
    authRequirements: {
      modes: ["oauth2.1_pkce", "bearer_token"],
      requiresPublicHttps: false,
      supportsDynamicClientRegistration: true,
      requiredScopes: ["device:read", "device:actions", "device:ui", "device:sensitive"],
      notes:
        "Use OAuth 2.1 + PKCE S256 (recommended) or Authorization: Bearer <token>. Public deployments must use HTTPS; loopback (127.0.0.1/localhost) is permitted for local testing.",
    },
    compatibilityStatus: "verified_sdk",
    compatibilitySummary:
      "Verified end-to-end against the official @modelcontextprotocol/sdk Client + StreamableHTTPClientTransport.",
    liveVendorTestPerformed: true,
    consumerMobileNote:
      "Desktop, CLI, and server-side MCP hosts work directly over Streamable HTTP with valid authentication.",
    connectionInstructions: [
      "Ensure your MCP client implements Streamable HTTP (POST/GET/DELETE /mcp with Mcp-Session-Id header).",
      "Authenticate via OAuth 2.1 PKCE using /.well-known/oauth-protected-resource or pass Authorization: Bearer <token>.",
      "Send JSON-RPC `initialize` with a supported protocolVersion (2025-06-18, 2025-03-26, or 2024-11-05).",
      "Call `tools/list` to inspect tool descriptions, JSON schemas, and live Android permission availability.",
      "Handle structured errors (`UNSUPPORTED_MCP_CLIENT`, `AUTHENTICATION_FAILURE`, `DEVICE_OFFLINE`, `PERMISSION_DENIED`, `TOOL_UNAVAILABLE`, `EXECUTION_TIMEOUT`).",
    ],
    surfaces: [
      {
        surface: "sdk",
        label: "Official MCP SDK (StreamableHTTPClientTransport)",
        supported: true,
        compatibilityStatus: "verified_sdk",
        notes: "Tested end-to-end in backend/test/mcp.protocol.test.mjs.",
      },
      {
        surface: "desktop",
        label: "MCP Inspector / IDE Agents (VS Code, Cursor, etc.)",
        supported: true,
        compatibilityStatus: "protocol_tested_harness",
        notes: "Requires Streamable HTTP transport and Bearer or OAuth 2.1 authentication.",
      },
    ],
    officialDocsUrl: "https://modelcontextprotocol.io/specification",
    matchKeywords: [],
    allowedRedirectHint: ["https://*", "http://127.0.0.1/*"],
  },
]);

export function getProviderEntry(providerId: string): ProviderCompatibilityEntry | null {
  return PROVIDER_COMPATIBILITY_REGISTRY.find((p) => p.providerId === providerId) ?? null;
}

export function matchProviderByClientName(clientName: string): ProviderId {
  const lower = clientName.trim().toLowerCase();
  for (const entry of PROVIDER_COMPATIBILITY_REGISTRY) {
    if (entry.providerId === "other_mcp") continue;
    if (entry.matchKeywords.some((kw) => lower.includes(kw))) {
      return entry.providerId;
    }
  }
  return "other_mcp";
}

export interface EndpointConfiguration {
  serverName: string;
  serverVersion: string;
  mcpEndpoint: string;
  transport: "streamable-http";
  supportedProtocolVersions: readonly string[];
  oauthProtectedResourceMetadata: string;
  oauthAuthorizationServerMetadata: string;
  oauthRegistrationEndpoint: string;
  oauthTokenEndpoint: string;
  oauthRevocationEndpoint: string;
  requiresTls: boolean;
  providerSnippet?: {
    providerId: ProviderId;
    format: "json" | "cli";
    label: string;
    snippet: string;
  };
}

export function buildEndpointConfiguration(
  publicBaseUrl: string,
  providerId?: ProviderId
): EndpointConfiguration {
  const clean = publicBaseUrl.replace(/\/+$/, "");
  const mcpEndpoint = `${clean}/mcp`;
  const isLoopback = clean.startsWith("http://127.0.0.1") || clean.startsWith("http://localhost");
  const config: EndpointConfiguration = {
    serverName: "orion-android-mcp",
    serverVersion: "1.1.0",
    mcpEndpoint,
    transport: "streamable-http",
    supportedProtocolVersions: SUPPORTED_MCP_PROTOCOL_VERSIONS,
    oauthProtectedResourceMetadata: `${clean}/.well-known/oauth-protected-resource`,
    oauthAuthorizationServerMetadata: `${clean}/.well-known/oauth-authorization-server`,
    oauthRegistrationEndpoint: `${clean}/oauth/register`,
    oauthTokenEndpoint: `${clean}/oauth/token`,
    oauthRevocationEndpoint: `${clean}/oauth/revoke`,
    requiresTls: !isLoopback,
  };

  if (providerId === "gemini") {
    config.providerSnippet = {
      providerId: "gemini",
      format: "json",
      label: "Gemini CLI (~/.gemini/settings.json)",
      snippet: JSON.stringify(
        {
          mcpServers: {
            orion: {
              httpUrl: mcpEndpoint,
              headers: { Authorization: "Bearer <ORION_OAUTH_ACCESS_TOKEN>" },
            },
          },
        },
        null,
        2
      ),
    };
  } else if (providerId === "claude") {
    config.providerSnippet = {
      providerId: "claude",
      format: "cli",
      label: "Claude Code CLI",
      snippet: `claude mcp add --transport http orion ${mcpEndpoint} --header "Authorization: Bearer <ORION_OAUTH_ACCESS_TOKEN>"`,
    };
  } else if (providerId === "chatgpt") {
    config.providerSnippet = {
      providerId: "chatgpt",
      format: "json",
      label: "ChatGPT Custom Remote MCP Connector",
      snippet: JSON.stringify(
        {
          name: "Orion Android",
          mcp_url: mcpEndpoint,
          transport: "streamable-http",
          auth: "oauth2.1_pkce",
          protected_resource_metadata: config.oauthProtectedResourceMetadata,
        },
        null,
        2
      ),
    };
  } else if (providerId === "other_mcp") {
    config.providerSnippet = {
      providerId: "other_mcp",
      format: "json",
      label: "Generic Streamable HTTP MCP Config",
      snippet: JSON.stringify(
        {
          mcpServers: {
            orion: {
              url: mcpEndpoint,
              transport: "streamable-http",
              auth: {
                type: "oauth2.1_pkce_or_bearer",
                authorization_server_metadata: config.oauthAuthorizationServerMetadata,
              },
            },
          },
        },
        null,
        2
      ),
    };
  }

  return config;
}

export interface ClientCompatibilityCheckInput {
  providerId?: string;
  clientName?: string;
  surface?: string;
  transport?: string;
  protocolVersion?: string;
}

export interface ClientCompatibilityCheckResult {
  compatible: boolean;
  errorCode: "UNSUPPORTED_MCP_CLIENT" | null;
  providerId: ProviderId;
  providerName: string;
  compatibilityStatus: CompatibilityStatus;
  reason: string;
  recommendedAction: string;
}

export function evaluateClientCompatibility(
  input: ClientCompatibilityCheckInput
): ClientCompatibilityCheckResult {
  const providerId =
    input.providerId && getProviderEntry(input.providerId)
      ? (input.providerId as ProviderId)
      : matchProviderByClientName(input.clientName || "");
  const entry = getProviderEntry(providerId) ?? PROVIDER_COMPATIBILITY_REGISTRY[3]!;

  if (input.transport) {
    const t = input.transport.trim().toLowerCase();
    if (t === "stdio" || t === "stdio_not_remote") {
      return {
        compatible: false,
        errorCode: "UNSUPPORTED_MCP_CLIENT",
        providerId: entry.providerId,
        providerName: entry.providerName,
        compatibilityStatus: entry.compatibilityStatus,
        reason: "Orion's remote gateway supports Streamable HTTP over HTTPS, not local stdio transport.",
        recommendedAction: "Switch the client configuration to Streamable HTTP pointing to /mcp.",
      };
    }
    if (t === "sse" || t === "sse_legacy") {
      if (!entry.supportedTransports.includes("sse_legacy")) {
        return {
          compatible: false,
          errorCode: "UNSUPPORTED_MCP_CLIENT",
          providerId: entry.providerId,
          providerName: entry.providerName,
          compatibilityStatus: entry.compatibilityStatus,
          reason: `${entry.providerName} requires Streamable HTTP; legacy SSE is not supported for this endpoint.`,
          recommendedAction: "Use Streamable HTTP (/mcp) with OAuth 2.1 or Bearer authentication.",
        };
      }
    } else if (t !== "streamable-http" && t !== "http" && t !== "streamable_http") {
      return {
        compatible: false,
        errorCode: "UNSUPPORTED_MCP_CLIENT",
        providerId: entry.providerId,
        providerName: entry.providerName,
        compatibilityStatus: entry.compatibilityStatus,
        reason: `Unsupported transport '${input.transport}'. Only Streamable HTTP is supported.`,
        recommendedAction: "Configure the client to use Streamable HTTP (/mcp).",
      };
    }
  }

  if (input.protocolVersion) {
    const v = input.protocolVersion.trim();
    if (!(SUPPORTED_MCP_PROTOCOL_VERSIONS as readonly string[]).includes(v)) {
      return {
        compatible: false,
        errorCode: "UNSUPPORTED_MCP_CLIENT",
        providerId: entry.providerId,
        providerName: entry.providerName,
        compatibilityStatus: entry.compatibilityStatus,
        reason: `Unsupported MCP protocolVersion '${v}'. Supported versions: ${SUPPORTED_MCP_PROTOCOL_VERSIONS.join(", ")}.`,
        recommendedAction: `Update the client to negotiate one of: ${SUPPORTED_MCP_PROTOCOL_VERSIONS.join(", ")}.`,
      };
    }
  }

  if (input.surface) {
    const surf = input.surface.trim().toLowerCase();
    if (surf === "mobile_consumer" || surf === "mobile") {
      return {
        compatible: false,
        errorCode: "UNSUPPORTED_MCP_CLIENT",
        providerId: entry.providerId,
        providerName: entry.providerName,
        compatibilityStatus: "unsupported_consumer_mobile",
        reason: entry.consumerMobileNote,
        recommendedAction: `Configure Orion in ${entry.clientHost} instead of assuming direct consumer mobile MCP setup.`,
      };
    }
  }

  return {
    compatible: true,
    errorCode: null,
    providerId: entry.providerId,
    providerName: entry.providerName,
    compatibilityStatus: entry.compatibilityStatus,
    reason: entry.compatibilitySummary,
    recommendedAction: entry.connectionInstructions[0] || "Connect using Streamable HTTP at /mcp.",
  };
}
