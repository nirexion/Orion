package com.example.orion.mcp

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.data.local.OrionDatabase
import com.example.data.local.OrionPreferencesStore
import com.example.orion.core.OrionSecureCredentialVault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Persistent Android Foreground Service hosting the embedded ORION MCP HTTP/SSE Server.
 * Keeps ChatGPT, Claude, and Gemini connectors reliably connected while the user works
 * across any Android app, with a 1-tap Emergency Stop button in the notification shade.
 */
class OrionMcpServerService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var httpServer: OrionMcpHttpServer? = null
    private var publicRelayBridge: OrionPublicRelayBridge? = null
    private var lastConnectedPublicGatewayBase: String = ""

    @Volatile
    private var requireApprovalFlag: Boolean = true

    @Volatile
    private var preserveWeightsFlag: Boolean = true

    @Volatile
    private var autonomyLevelValue: Int = 2

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_MCP -> {
                stopServerAndSelf()
                return START_NOT_STICKY
            }
            ACTION_EMERGENCY_STOP -> {
                OrionMcpStateBus.triggerEmergencyStop()
                stopServerAndSelf()
                return START_NOT_STICKY
            }
        }

        ensureNotificationChannel()
        val initialNotif = buildNotification("Starting ORION MCP Server…")
        val startedForeground = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, initialNotif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIFICATION_ID, initialNotif)
            }
        }.onFailure { err ->
            OrionMcpStateBus.update {
                it.copy(
                    isRunning = false,
                    lastStatusMessage = "Android blocked foreground MCP service: ${err.localizedMessage ?: err.javaClass.simpleName}"
                )
            }
            stopSelf()
        }.isSuccess
        if (!startedForeground) return START_NOT_STICKY

        startOrRefreshServer()
        return START_STICKY
    }

    private fun startOrRefreshServer() {
        serviceScope.launch {
            val prefsStore = OrionPreferencesStore(applicationContext)
            val prefs = prefsStore.preferencesFlow.first()
            requireApprovalFlag = prefs.mcpRequireApprovalForSensitive
            preserveWeightsFlag = prefs.preserveOriginalWeightsLock
            autonomyLevelValue = prefs.autonomyLevel

            // Keep live preferences synced while service runs (including Public Cloud Website/MCP Bridge)
            launch {
                prefsStore.preferencesFlow.collect { latest ->
                    requireApprovalFlag = latest.mcpRequireApprovalForSensitive
                    preserveWeightsFlag = latest.preserveOriginalWeightsLock
                    autonomyLevelValue = latest.autonomyLevel
                    OrionMcpStateBus.update {
                        it.copy(
                            addressName = latest.mcpAddressName,
                            publicTunnelUrl = latest.mcpPublicTunnelUrl,
                            publicBridgeEnabled = latest.mcpPublicBridgeEnabled,
                            scopeMode = latest.mcpScopeMode,
                            targetAppPackage = latest.mcpTargetAppPackage,
                            targetAppLabel = latest.mcpTargetAppLabel,
                            autonomyLevel = latest.autonomyLevel
                        )
                    }
                    syncPublicRelayBridge(
                        enabled = latest.mcpPublicBridgeEnabled || latest.mcpPublicTunnelUrl.isNotBlank(),
                        rawGatewayUrl = latest.mcpPublicTunnelUrl
                    )
                }
            }

            if (httpServer?.isRunning() == true) {
                val lanIp = OrionMcpHttpServer.resolveLocalWifiIpv4()
                val port = httpServer?.boundPort ?: prefs.mcpServerPort
                OrionMcpStateBus.update {
                    it.copy(
                        isRunning = true,
                        emergencyStopped = false,
                        isPaused = false,
                        port = port,
                        localLanIp = lanIp,
                        autonomyLevel = autonomyLevelValue
                    )
                }
                val statusNote = when {
                    OrionMcpStateBus.state.value.publicBridgeStatus == PublicBridgeStatus.LIVE_PUBLIC ->
                        "Public MCP Live • ${OrionMcpStateBus.state.value.displayHostLabel}"
                    OrionMcpStateBus.state.value.hasPublicGateway ->
                        "Linking Public MCP • ${OrionMcpStateBus.state.value.displayHostLabel}"
                    else -> "Public MCP ready • Set your HTTPS gateway URL"
                }
                syncPublicRelayBridge(
                    enabled = prefs.mcpPublicBridgeEnabled || prefs.mcpPublicTunnelUrl.isNotBlank(),
                    rawGatewayUrl = prefs.mcpPublicTunnelUrl
                )
                updateNotification(statusNote)
                return@launch
            }

            val vault = OrionSecureCredentialVault(applicationContext)
            runCatching { ensurePairingToken(vault) }
            val dao = OrionDatabase.getInstanceOrNull(applicationContext)?.orionDao()
            val executor = AndroidMcpToolExecutor(
                context = applicationContext,
                dao = dao,
                auditScope = serviceScope,
                requireApprovalForSensitive = { requireApprovalFlag },
                preserveOriginalWeightsLock = { preserveWeightsFlag },
                autonomyLevelProvider = { com.example.orion.core.AutonomyLevel.fromLevel(autonomyLevelValue) }
            )
            val protocol = OrionMcpProtocolEngine(executor)
            val server = OrionMcpHttpServer(
                protocolEngine = protocol,
                bearerTokenProvider = { ensurePairingToken(vault) }
            )

            val result = server.start(prefs.mcpServerPort)
            val lanIp = OrionMcpHttpServer.resolveLocalWifiIpv4()

            result.onSuccess { boundPort ->
                httpServer = server
                val bridge = OrionPublicRelayBridge(
                    httpServer = server,
                    bridgeSecretProvider = { getPublicBridgeSecret(vault) },
                    deviceSlugProvider = { OrionMcpStateBus.state.value.sanitizedAddressName },
                    onStatusChanged = { status, publicBase, detail, forwarded ->
                        OrionMcpStateBus.update {
                            it.copy(
                                publicBridgeStatus = status,
                                publicBridgeMessage = detail,
                                publicForwardedCount = forwarded,
                                lastStatusMessage = if (status == PublicBridgeStatus.LIVE_PUBLIC) detail else it.lastStatusMessage
                            )
                        }
                        if (status == PublicBridgeStatus.LIVE_PUBLIC && publicBase.isNotBlank()) {
                            updateNotification("Public MCP Live • ${McpServerRuntimeState.extractDisplayHost(publicBase)}")
                        } else if (status == PublicBridgeStatus.CONNECTING) {
                            updateNotification("Connecting Public MCP…")
                        } else if (httpServer?.isRunning() == true) {
                            updateNotification("Public MCP Bridge • ${if (OrionMcpStateBus.state.value.hasPublicGateway) "Reconnecting" else "Set HTTPS URL"}")
                        }
                    }
                )
                publicRelayBridge = bridge
                OrionMcpStateBus.onDisconnectPublicBridgeRequested = {
                    lastConnectedPublicGatewayBase = ""
                    publicRelayBridge?.disconnect("Public bridge disconnected by Emergency Stop.")
                }

                OrionMcpStateBus.update {
                    it.copy(
                        isRunning = true,
                        isPaused = false,
                        emergencyStopped = false,
                        port = boundPort,
                        localLanIp = lanIp,
                        publicTunnelUrl = prefs.mcpPublicTunnelUrl,
                        publicBridgeEnabled = prefs.mcpPublicBridgeEnabled,
                        scopeMode = prefs.mcpScopeMode,
                        targetAppPackage = prefs.mcpTargetAppPackage,
                        targetAppLabel = prefs.mcpTargetAppLabel,
                        lastStatusMessage = if (prefs.mcpPublicTunnelUrl.isNotBlank()) {
                            "Connecting outbound to public HTTPS MCP server…"
                        } else {
                            "Set your public HTTPS MCP server URL to connect ChatGPT, Claude & Gemini."
                        }
                    )
                }
                syncPublicRelayBridge(
                    enabled = prefs.mcpPublicBridgeEnabled || prefs.mcpPublicTunnelUrl.isNotBlank(),
                    rawGatewayUrl = prefs.mcpPublicTunnelUrl
                )
                updateNotification(
                    if (prefs.mcpPublicTunnelUrl.isNotBlank()) {
                        "Connecting Public MCP…"
                    } else {
                        "Public MCP ready • Set HTTPS URL"
                    }
                )
            }.onFailure { err ->
                OrionMcpStateBus.update {
                    it.copy(
                        isRunning = false,
                        lastStatusMessage = "Could not bind MCP port ${prefs.mcpServerPort}: ${err.localizedMessage}"
                    )
                }
                stopSelf()
            }
        }
    }

    private fun syncPublicRelayBridge(enabled: Boolean, rawGatewayUrl: String) {
        val bridge = publicRelayBridge ?: return
        val runtime = OrionMcpStateBus.state.value
        if (!enabled || runtime.emergencyStopped || rawGatewayUrl.isBlank()) {
            if (lastConnectedPublicGatewayBase.isNotEmpty() || bridge.isConnected()) {
                lastConnectedPublicGatewayBase = ""
                bridge.disconnect("Public HTTPS MCP bridge disconnected.")
            }
            return
        }
        val normalized = OrionPublicRelayBridge.normalizePublicGatewayBaseUrl(rawGatewayUrl)
        if (normalized == null) {
            lastConnectedPublicGatewayBase = ""
            OrionMcpStateBus.update {
                it.copy(
                    publicBridgeStatus = PublicBridgeStatus.ERROR,
                    publicBridgeMessage = "Public URL must be a valid https:// gateway URL (for example https://orion-mcp.yourname.workers.dev)."
                )
            }
            return
        }
        if (normalized == lastConnectedPublicGatewayBase && bridge.isConnected()) {
            return
        }
        lastConnectedPublicGatewayBase = normalized
        bridge.connect(normalized).onFailure { err ->
            OrionMcpStateBus.update {
                it.copy(
                    publicBridgeStatus = PublicBridgeStatus.ERROR,
                    publicBridgeMessage = err.localizedMessage ?: "Failed to connect public bridge."
                )
            }
        }
    }

    private fun stopServerAndSelf() {
        lastConnectedPublicGatewayBase = ""
        publicRelayBridge?.shutdown()
        publicRelayBridge = null
        OrionMcpStateBus.onDisconnectPublicBridgeRequested = null
        httpServer?.stop()
        httpServer = null
        OrionMcpStateBus.update {
            it.copy(
                isRunning = false,
                activeSessionsCount = 0,
                connectedClients = emptyList(),
                lastConnectedClient = "Awaiting ChatGPT, Claude, or Gemini connector",
                activeToolName = null,
                publicBridgeStatus = PublicBridgeStatus.OFFLINE,
                publicBridgeMessage = "ORION MCP Bridge stopped.",
                lastStatusMessage = "ORION MCP Bridge stopped."
            )
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        lastConnectedPublicGatewayBase = ""
        publicRelayBridge?.shutdown()
        publicRelayBridge = null
        OrionMcpStateBus.onDisconnectPublicBridgeRequested = null
        httpServer?.stop()
        httpServer = null
        OrionMcpStateBus.update {
            it.copy(
                isRunning = false,
                activeToolName = null,
                publicBridgeStatus = PublicBridgeStatus.OFFLINE
            )
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "ORION MCP Connector Server",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps ORION's on-device MCP Server running for ChatGPT, Claude, and Gemini connectors."
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun updateNotification(contentText: String) {
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            nm.notify(NOTIFICATION_ID, buildNotification(contentText))
        }
    }

    private fun buildNotification(contentText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, OrionMcpServerService::class.java).apply { action = ACTION_EMERGENCY_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(com.example.R.drawable.ic_stat_orion_bridge)
            .setContentTitle("Orion MCP Bridge Active")
            .setContentText(contentText)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_delete, "EMERGENCY STOP", stopIntent)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "orion_mcp_server_channel"
        const val NOTIFICATION_ID = 4108
        const val ACTION_START_MCP = "com.nirexion.orion.action.START_MCP"
        const val ACTION_STOP_MCP = "com.nirexion.orion.action.STOP_MCP"
        const val ACTION_EMERGENCY_STOP = "com.nirexion.orion.action.EMERGENCY_STOP_MCP"
        const val VAULT_PAIRING_TOKEN_KEY = "ORION_MCP_BEARER_TOKEN"
        const val VAULT_PUBLIC_BRIDGE_SECRET_KEY = "ORION_PUBLIC_BRIDGE_SECRET"

        fun ensurePairingToken(vault: OrionSecureCredentialVault): String {
            val existing = vault.getApiKey(VAULT_PAIRING_TOKEN_KEY)
            if (!existing.isNullOrBlank()) return existing
            val generated = OrionMcpHttpServer.generateSecureBearerToken()
            vault.saveApiKey(VAULT_PAIRING_TOKEN_KEY, generated)
            return generated
        }

        fun rotatePairingToken(vault: OrionSecureCredentialVault): String {
            val fresh = OrionMcpHttpServer.generateSecureBearerToken()
            vault.saveApiKey(VAULT_PAIRING_TOKEN_KEY, fresh)
            return fresh
        }

        fun getPublicBridgeSecret(vault: OrionSecureCredentialVault): String {
            return vault.getApiKey(VAULT_PUBLIC_BRIDGE_SECRET_KEY).orEmpty().trim()
        }

        fun savePublicBridgeSecret(vault: OrionSecureCredentialVault, secret: String) {
            val clean = secret.trim()
            if (clean.isEmpty()) {
                vault.clearApiKey(VAULT_PUBLIC_BRIDGE_SECRET_KEY)
            } else {
                vault.saveApiKey(VAULT_PUBLIC_BRIDGE_SECRET_KEY, clean)
            }
        }

        fun startServer(context: Context) {
            val intent = Intent(context, OrionMcpServerService::class.java).apply {
                action = ACTION_START_MCP
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }.onFailure { err ->
                OrionMcpStateBus.update {
                    it.copy(
                        isRunning = false,
                        lastStatusMessage = "Could not start MCP service: ${err.localizedMessage ?: err.javaClass.simpleName}"
                    )
                }
            }
        }

        fun stopServer(context: Context) {
            val intent = Intent(context, OrionMcpServerService::class.java).apply {
                action = ACTION_STOP_MCP
            }
            runCatching { context.startService(intent) }
        }
    }
}
