import type { WebSocket } from "ws";
import { ReplayProtector, SlidingWindowRateLimiter, generateOpaqueId } from "../security/guards.js";
import type { DeviceSessionService } from "../sessions/deviceSessionService.js";
import type { CommandResultPayload, DeviceWsHub } from "./wsHub.js";

export interface RelayEventHooks {
  onConnected?: (event: { userId: string; deviceId: string; sessionId: string; reconnectCount: number }) => void;
  onDisconnected?: (event: { userId: string; deviceId: string; reason: string }) => void;
  onReplayBlocked?: (event: { userId: string; deviceId: string; frameType: string; code: string }) => void;
  onCapabilitiesReported?: (event: {
    userId: string;
    deviceId: string;
    capabilities: Record<string, unknown>;
  }) => void;
}

interface BoundSocketMeta {
  userId: string;
  deviceId: string;
  connectionId: string;
  socket: WebSocket;
}

/**
 * Core Service #4: DeviceRelay.
 *
 * Orchestrates encrypted outbound Android WebSocket connections on top of
 * [DeviceWsHub], integrating [DeviceSessionService] reconnection tracking,
 * frame-level replay protection (timestamp freshness + nonce cache),
 * per-socket rate limiting, heartbeat health sweeps, command delivery,
 * timeouts, and immediate revocation disconnects.
 */
export class DeviceRelay {
  private readonly wsHub: DeviceWsHub;
  private readonly sessionService: DeviceSessionService;
  private readonly replayProtector: ReplayProtector;
  private readonly replayWindowMs: number;
  private readonly frameLimiter = new SlidingWindowRateLimiter({ windowMs: 60_000 });
  private readonly sockets = new Map<string, BoundSocketMeta>();
  private readonly hooks: RelayEventHooks;
  private heartbeatTimer: ReturnType<typeof setInterval> | null = null;

  constructor(deps: {
    wsHub: DeviceWsHub;
    sessionService: DeviceSessionService;
    replayWindowMs?: number;
    heartbeatSweepMs?: number;
    hooks?: RelayEventHooks;
  }) {
    this.wsHub = deps.wsHub;
    this.sessionService = deps.sessionService;
    this.replayWindowMs = deps.replayWindowMs ?? 60_000;
    this.replayProtector = new ReplayProtector({ windowMs: this.replayWindowMs });
    this.hooks = deps.hooks ?? {};

    if ((deps.heartbeatSweepMs ?? 0) > 0) {
      this.heartbeatTimer = setInterval(() => this.sweepStaleConnections(), deps.heartbeatSweepMs!);
      this.heartbeatTimer.unref?.();
    }
  }

  private key(userId: string, deviceId: string): string {
    return `${userId}:${deviceId}`;
  }

  attachDeviceSocket(
    userId: string,
    deviceId: string,
    socket: WebSocket,
    clientVersion?: string
  ): void {
    const k = this.key(userId, deviceId);
    const connectionId = generateOpaqueId("conn", 8);
    const previous = this.sockets.get(k);
    if (previous && previous.socket !== socket) {
      try {
        previous.socket.close(4001, "Superseded by newer connection");
      } catch {
        // ignore close race
      }
    }

    const session = this.sessionService.registerConnected({
      userId,
      deviceId,
      connectionId,
      clientVersion,
    });
    this.sockets.set(k, { userId, deviceId, connectionId, socket });

    // Delegate command dispatch/response tracking to DeviceWsHub
    this.wsHub.registerConnection(userId, deviceId, socket);
    this.hooks.onConnected?.({
      userId,
      deviceId,
      sessionId: session.sessionId,
      reconnectCount: session.reconnectCount,
    });

    // Send authenticated session welcome frame (no secrets included)
    if (socket.readyState === 1) {
      socket.send(
        JSON.stringify({
          v: 1,
          type: "session.ready",
          id: session.sessionId,
          ts: Date.now(),
          payload: {
            deviceId,
            sessionId: session.sessionId,
            reconnectCount: session.reconnectCount,
            heartbeatIntervalSec: 30,
          },
        })
      );
    }

    // Security inspection listener for inbound frames (replay protection + rate limiting + heartbeats)
    socket.on("message", (raw) => {
      if (!this.frameLimiter.allow(`${userId}:${deviceId}:ws`, 240)) {
        try {
          socket.close(4008, "RATE_LIMITED");
        } catch {
          // ignore close race
        }
        return;
      }
      let msg: Record<string, unknown>;
      try {
        msg = JSON.parse(raw.toString("utf8")) as Record<string, unknown>;
      } catch {
        return;
      }
      if (msg.v !== 1 || typeof msg.type !== "string") return;

      const ts = typeof msg.ts === "number" ? msg.ts : undefined;
      if (typeof msg.nonce === "string") {
        const check = this.replayProtector.validateAndConsume(`${userId}:${deviceId}:ws`, msg.nonce, ts);
        if (!check.ok) {
          this.hooks.onReplayBlocked?.({ userId, deviceId, frameType: msg.type, code: check.code });
          socket.send(
            JSON.stringify({
              v: 1,
              type: "error",
              id: typeof msg.id === "string" ? msg.id : undefined,
              ts: Date.now(),
              payload: { code: check.code },
            })
          );
          return;
        }
      } else if (ts !== undefined && (!Number.isFinite(ts) || Math.abs(Date.now() - ts) > this.replayWindowMs)) {
        this.hooks.onReplayBlocked?.({ userId, deviceId, frameType: msg.type, code: "TIMESTAMP_OUT_OF_WINDOW" });
        socket.send(
          JSON.stringify({
            v: 1,
            type: "error",
            id: typeof msg.id === "string" ? msg.id : undefined,
            ts: Date.now(),
            payload: { code: "TIMESTAMP_OUT_OF_WINDOW" },
          })
        );
        return;
      }

      if (msg.type === "capabilities.report" && msg.payload && typeof msg.payload === "object") {
        this.hooks.onCapabilitiesReported?.({
          userId,
          deviceId,
          capabilities: msg.payload as Record<string, unknown>,
        });
      }

      const latencyMs = typeof ts === "number" ? Math.max(0, Date.now() - ts) : undefined;
      this.sessionService.recordHeartbeat(userId, deviceId, latencyMs);
    });

    socket.on("close", (_code, reasonBuf) => {
      const reason = reasonBuf?.toString("utf8") || "SOCKET_CLOSED";
      if (this.sockets.get(k)?.connectionId === connectionId) {
        this.sockets.delete(k);
      }
      const changed = this.sessionService.markDisconnected(userId, deviceId, connectionId, reason);
      if (changed) {
        this.hooks.onDisconnected?.({ userId, deviceId, reason });
      }
    });
  }

  isOnline(userId: string, deviceId: string): boolean {
    return this.wsHub.isOnline(userId, deviceId);
  }

  activeSocketCount(): number {
    return this.wsHub.activeSocketCount();
  }

  sendFrame(userId: string, deviceId: string, frame: Record<string, unknown>): boolean {
    return this.wsHub.sendFrame(userId, deviceId, frame);
  }

  async dispatchCommand(input: {
    userId: string;
    deviceId: string;
    commandId?: string;
    tool: string;
    tier: string;
    args: Record<string, unknown>;
    clientName: string;
    timeoutMs: number;
  }): Promise<CommandResultPayload> {
    return this.wsHub.dispatchCommand(input);
  }

  disconnectDevice(userId: string, deviceId: string, reason = "DEVICE_REVOKED"): number {
    if (reason === "DEVICE_REVOKED") {
      this.sessionService.markRevoked(userId, deviceId);
    }
    this.sockets.delete(this.key(userId, deviceId));
    return this.wsHub.disconnectUser(userId, deviceId, reason);
  }

  disconnectUser(userId: string, reason = "USER_REVOKED"): number {
    for (const [k, meta] of this.sockets.entries()) {
      if (meta.userId === userId) {
        this.sessionService.markRevoked(userId, meta.deviceId);
        this.sockets.delete(k);
      }
    }
    return this.wsHub.disconnectUser(userId, undefined, reason);
  }

  sweepStaleConnections(): number {
    const stale = this.sessionService.pruneStaleSessions();
    for (const s of stale) {
      const k = this.key(s.userId, s.deviceId);
      const bound = this.sockets.get(k);
      if (bound) {
        try {
          bound.socket.close(4000, "HEARTBEAT_TIMEOUT");
        } catch {
          // ignore close race
        }
        this.sockets.delete(k);
      }
    }
    return stale.length;
  }

  dispose(): void {
    if (this.heartbeatTimer) {
      clearInterval(this.heartbeatTimer);
      this.heartbeatTimer = null;
    }
    for (const meta of this.sockets.values()) {
      try {
        meta.socket.close(1001, "SERVER_SHUTDOWN");
      } catch {
        // ignore close race
      }
    }
    this.sockets.clear();
  }
}
