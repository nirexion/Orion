package com.example

import com.example.orion.frontend.state.OrionProviderRegistry
import com.example.orion.mcp.ConnectedMcpClientSnapshot
import com.example.orion.mcp.OrionMcpStateBus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrionProviderRegistryTest {

    @Test
    fun registryContainsAllFourTargetProvidersWithHonestMobileSupport() {
        val ids = OrionProviderRegistry.providers.map { it.id }
        assertEquals(listOf("chatgpt", "gemini", "claude", "other"), ids)

        val chatGpt = OrionProviderRegistry.byId("chatgpt")
        val gemini = OrionProviderRegistry.byId("gemini")
        val claude = OrionProviderRegistry.byId("claude")
        val other = OrionProviderRegistry.byId("other")

        assertNotNull(chatGpt)
        assertNotNull(gemini)
        assertNotNull(claude)
        assertNotNull(other)

        // Never assume consumer mobile apps support custom local MCP connections
        assertFalse(chatGpt!!.surfaces.first { it.label.contains("Mobile") }.supported)
        assertFalse(gemini!!.surfaces.first { it.label.contains("Mobile") }.supported)
        assertFalse(claude!!.surfaces.first { it.label.contains("Mobile") }.supported)
        assertTrue(gemini.supportedTransports.contains("Streamable HTTP"))
        assertFalse(gemini.supportedTransports.any { it.contains("SSE", ignoreCase = true) })
    }

    @Test
    fun revokeSessionRemovesOnlyTargetedClientSession() {
        val sessionA = ConnectedMcpClientSnapshot(
            sessionId = "sess-a-1234",
            clientName = "ChatGPT",
            protocolVersion = "2025-06-18",
            authMode = "OAuth 2.1",
            lastSeenAtMs = System.currentTimeMillis(),
            requestCount = 3
        )
        val sessionB = ConnectedMcpClientSnapshot(
            sessionId = "sess-b-5678",
            clientName = "Gemini CLI",
            protocolVersion = "2025-06-18",
            authMode = "Bearer",
            lastSeenAtMs = System.currentTimeMillis(),
            requestCount = 1
        )
        var revokedId: String? = null
        OrionMcpStateBus.onRevokeSessionRequested = { revokedId = it }
        OrionMcpStateBus.update {
            it.copy(connectedClients = listOf(sessionA, sessionB), activeSessionsCount = 2)
        }

        OrionMcpStateBus.revokeSession("sess-a-1234")

        assertEquals("sess-a-1234", revokedId)
        val remaining = OrionMcpStateBus.state.value.connectedClients
        assertEquals(1, remaining.size)
        assertEquals("sess-b-5678", remaining.first().sessionId)
        assertEquals(1, OrionMcpStateBus.state.value.activeSessionsCount)

        // Cleanup shared state bus
        OrionMcpStateBus.onRevokeSessionRequested = null
        OrionMcpStateBus.update { it.copy(connectedClients = emptyList(), activeSessionsCount = 0) }
    }
}
