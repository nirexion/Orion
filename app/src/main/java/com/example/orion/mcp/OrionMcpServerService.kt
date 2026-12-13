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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, initialNotif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, initialNotif)
        }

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

            // Keep live preferences synced while service runs
            launch {
                prefsStore.preferencesFlow.collect { latest ->
                    requireApprovalFlag = latest.mcpRequireApprovalForSensitive
                    preserveWeightsFlag = latest.preserveOriginalWeightsLock
                    autonomyLevelValue = latest.autonomyLevel
                    OrionMcpStateBus.update {
                        it.copy(
                            addressName = latest.mcpAddressName,
                            publicTunnelUrl = latest.mcpPublicTunnelUrl,
                            scopeMode = latest.mcpScopeMode,
                            targetAppPackage = latest.mcpTargetAppPackage,
                            targetAppLabel = latest.mcpTargetAppLabel,
                            autonomyLevel = latest.autonomyLevel
                        )
                    }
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
                updateNotification("MCP Live on :$port • L$autonomyLevelValue • ${OrionMcpStateBus.state.value.scopeDisplayLabel}")
                return@launch
            }

            val vault = OrionSecureCredentialVault(applicationContext)
            ensurePairingToken(vault)
            val dao = OrionDatabase.getInstance(applicationContext).orionDao()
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
                OrionMcpStateBus.update {
                    it.copy(
                        isRunning = true,
                        isPaused = false,
                        emergencyStopped = false,
                        port = boundPort,
                        localLanIp = lanIp,
                        publicTunnelUrl = prefs.mcpPublicTunnelUrl,
                        scopeMode = prefs.mcpScopeMode,
                        targetAppPackage = prefs.mcpTargetAppPackage,
                        targetAppLabel = prefs.mcpTargetAppLabel,
                        lastStatusMessage = "MCP Server live on http://$lanIp:$boundPort/mcp — ready for ChatGPT, Claude & Gemini."
                    )
                }
                updateNotification("MCP Live on :$boundPort • ${OrionMcpStateBus.state.value.scopeDisplayLabel}")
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

    private fun stopServerAndSelf() {
        httpServer?.stop()
        httpServer = null
        OrionMcpStateBus.update {
            it.copy(
                isRunning = false,
                activeSessionsCount = 0,
                activeToolName = null,
                lastStatusMessage = "ORION MCP Server stopped."
            )
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        httpServer?.stop()
        httpServer = null
        OrionMcpStateBus.update { it.copy(isRunning = false, activeToolName = null) }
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
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(contentText))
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
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("ORION MCP Server Active")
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

        fun startServer(context: Context) {
            val intent = Intent(context, OrionMcpServerService::class.java).apply {
                action = ACTION_START_MCP
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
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
