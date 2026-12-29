package com.example.orion.frontend.state

/**
 * Authoritative on-device Provider Compatibility Registry for Orion's external AI client
 * integration layer. Mirrors the backend registry (`backend/src/integrations/providerRegistry.ts`).
 *
 * Orion is an MCP device capability provider — never an independent AI chatbot.
 * Consumer mobile apps without documented custom MCP server support are never assumed compatible.
 */
enum class ProviderCompatibilityLevel(val badgeLabel: String) {
    VERIFIED_SDK("Verified SDK"),
    PROTOCOL_TESTED("Protocol Tested"),
    REQUIRES_PUBLIC_HTTPS("HTTPS Required"),
    MOBILE_LIMITED("Mobile Limited")
}

data class ProviderSurfaceSupport(
    val label: String,
    val supported: Boolean,
    val note: String
)

data class OrionProviderCompatibilitySpec(
    val id: String,
    val providerName: String,
    val vendor: String,
    val clientHost: String,
    val supportedTransports: List<String>,
    val authRequirements: String,
    val requiresPublicHttps: Boolean,
    val compatibilityLevel: ProviderCompatibilityLevel,
    val compatibilitySummary: String,
    val consumerMobileNote: String,
    val connectionInstructions: List<String>,
    val surfaces: List<ProviderSurfaceSupport>
)

object OrionProviderRegistry {

    val supportedProtocolVersions: List<String> = listOf(
        "2025-11-25",
        "2025-06-18",
        "2025-03-26",
        "2024-11-05"
    )

    val providers: List<OrionProviderCompatibilitySpec> = listOf(
        OrionProviderCompatibilitySpec(
            id = "chatgpt",
            providerName = "ChatGPT",
            vendor = "OpenAI",
            clientHost = "ChatGPT Web & Desktop (Custom Remote MCP Connector)",
            supportedTransports = listOf("Streamable HTTP", "SSE (legacy)"),
            authRequirements = "OAuth 2.1 + PKCE S256 (DCR / PRM) or Bearer token",
            requiresPublicHttps = true,
            compatibilityLevel = ProviderCompatibilityLevel.PROTOCOL_TESTED,
            compatibilitySummary = "Streamable HTTP + OAuth 2.1 PKCE verified via harness; live OpenAI cloud test not run here.",
            consumerMobileNote = "Configure custom MCP servers in ChatGPT Web or Desktop. Mobile app availability depends on synced account connectors — direct local Android MCP setup is not assumed.",
            connectionInstructions = listOf(
                "Expose your Orion MCP endpoint over public HTTPS (localhost is unreachable from OpenAI cloud).",
                "In ChatGPT Web/Desktop, open Settings / Plugins → Add custom MCP server.",
                "Paste the Orion /mcp URL and authenticate with OAuth 2.1 PKCE or Bearer token.",
                "Sensitive T2 actions always wait for explicit one-tap approval on Android."
            ),
            surfaces = listOf(
                ProviderSurfaceSupport("ChatGPT Web", true, "Primary custom remote MCP setup surface."),
                ProviderSurfaceSupport("ChatGPT Desktop", true, "Uses synced Streamable HTTP connector config."),
                ProviderSurfaceSupport("ChatGPT Mobile App", false, "Cannot register arbitrary local/LAN MCP servers directly.")
            )
        ),
        OrionProviderCompatibilitySpec(
            id = "gemini",
            providerName = "Gemini",
            vendor = "Google",
            clientHost = "Gemini CLI & Gemini Enterprise (Custom MCP Data Store)",
            supportedTransports = listOf("Streamable HTTP"),
            authRequirements = "Bearer token header (CLI) or OAuth 2.1 + publicly trusted TLS (Enterprise)",
            requiresPublicHttps = true,
            compatibilityLevel = ProviderCompatibilityLevel.PROTOCOL_TESTED,
            compatibilitySummary = "Streamable HTTP verified via harness for Gemini CLI & Enterprise; live Google host test not run here.",
            consumerMobileNote = "The standard consumer Gemini mobile app does NOT support adding arbitrary custom MCP server endpoints directly. Use Gemini CLI or Gemini Enterprise.",
            connectionInstructions = listOf(
                "For Gemini CLI, add the Orion httpUrl and Authorization header to ~/.gemini/settings.json.",
                "For Gemini Enterprise, register the public HTTPS /mcp endpoint as a Streamable HTTP data store.",
                "Legacy SSE is not supported on Gemini Enterprise — keep Streamable HTTP enabled.",
                "Verify discovered tools reflect actual Android permissions before invoking actions."
            ),
            surfaces = listOf(
                ProviderSurfaceSupport("Gemini CLI", true, "Supports remote Streamable HTTP via httpUrl."),
                ProviderSurfaceSupport("Gemini Enterprise / Web", true, "Requires publicly trusted TLS; SSE unsupported."),
                ProviderSurfaceSupport("Consumer Gemini Mobile", false, "No documented custom third-party MCP endpoint support.")
            )
        ),
        OrionProviderCompatibilitySpec(
            id = "claude",
            providerName = "Claude",
            vendor = "Anthropic",
            clientHost = "claude.ai, Claude Desktop & Claude Code",
            supportedTransports = listOf("Streamable HTTP", "SSE (legacy)"),
            authRequirements = "OAuth 2.1 + PKCE S256 (DCR) or Bearer token",
            requiresPublicHttps = true,
            compatibilityLevel = ProviderCompatibilityLevel.PROTOCOL_TESTED,
            compatibilitySummary = "Streamable HTTP + OAuth 2.1 PKCE verified via harness; live Anthropic cloud test not run here.",
            consumerMobileNote = "Register custom remote MCP connectors on claude.ai or Claude Desktop with a public HTTPS URL. Configured remote connectors sync to Claude mobile; local LAN IPs are unreachable from Anthropic cloud.",
            connectionInstructions = listOf(
                "Expose your Orion /mcp endpoint over public HTTPS (port 443).",
                "In claude.ai or Claude Desktop, open Settings → Connectors → Add custom connector.",
                "For Claude Code, run: claude mcp add --transport http orion <MCP_URL>.",
                "Review and approve sensitive T2 device actions directly on Android."
            ),
            surfaces = listOf(
                ProviderSurfaceSupport("claude.ai Web", true, "Primary setup surface for remote HTTPS connectors."),
                ProviderSurfaceSupport("Claude Desktop", true, "Uses cloud remote connector for HTTPS endpoints."),
                ProviderSurfaceSupport("Claude Code CLI", true, "Supports --transport http with Bearer/OAuth auth."),
                ProviderSurfaceSupport("Claude Mobile App", false, "Cannot connect directly to local/LAN Android servers.")
            )
        ),
        OrionProviderCompatibilitySpec(
            id = "other",
            providerName = "Other MCP Clients",
            vendor = "Open MCP Ecosystem",
            clientHost = "Official MCP SDK, MCP Inspector, VS Code, Cursor & custom agents",
            supportedTransports = listOf("Streamable HTTP"),
            authRequirements = "OAuth 2.1 + PKCE S256 or Bearer token",
            requiresPublicHttps = false,
            compatibilityLevel = ProviderCompatibilityLevel.VERIFIED_SDK,
            compatibilitySummary = "Verified end-to-end against @modelcontextprotocol/sdk StreamableHTTPClientTransport.",
            consumerMobileNote = "Desktop, CLI, and server-side MCP hosts connect directly over Streamable HTTP (HTTPS in production, loopback allowed locally).",
            connectionInstructions = listOf(
                "Point any Streamable HTTP MCP client (Mcp-Session-Id support) to /mcp.",
                "Authenticate via OAuth 2.1 PKCE discovery or Authorization: Bearer <token>.",
                "Negotiate protocolVersion 2025-06-18, 2025-03-26, or 2024-11-05.",
                "Handle structured errors: UNSUPPORTED_MCP_CLIENT, AUTHENTICATION_FAILURE, DEVICE_OFFLINE, PERMISSION_DENIED, TOOL_UNAVAILABLE, EXECUTION_TIMEOUT."
            ),
            surfaces = listOf(
                ProviderSurfaceSupport("Official MCP SDK", true, "End-to-end verified in automated protocol tests."),
                ProviderSurfaceSupport("MCP Inspector / IDE Agents", true, "Requires Streamable HTTP + valid auth token.")
            )
        )
    )

    fun byId(id: String): OrionProviderCompatibilitySpec? =
        providers.firstOrNull { it.id == id }
}
