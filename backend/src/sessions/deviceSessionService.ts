import { generateOpaqueId } from "../security/guards.js";

export type DeviceConnectionState = "online" | "offline" | "revoked";

export interface DeviceSessionRecord {
  sessionId: string;
  connectionId: string;
  userId: string;
  deviceId: string;
  status: DeviceConnectionState;
  connectedAt: string;
  firstConnectedAt: string;
  lastHeartbeatAt: string;
  disconnectedAt?: string;
  disconnectReason?: string;
  reconnectCount: number;
  lastLatencyMs?: number;
  clientVersion?: string;
}

/**
 * Core Service #2: DeviceSessionService.
 *
 * Tracks active and recently disconnected Android device sessions per user,
 * handles safe reconnection without race conditions, and evicts stale sessions.
 */
export class DeviceSessionService {
  private readonly sessions = new Map<string, DeviceSessionRecord>();
  private readonly heartbeatTimeoutMs: number;

  constructor(options: { heartbeatTimeoutMs?: number } = {}) {
    this.heartbeatTimeoutMs = options.heartbeatTimeoutMs ?? 90_000;
  }

  private key(userId: string, deviceId: string): string {
    return `${userId}:${deviceId}`;
  }

  registerConnected(input: {
    userId: string;
    deviceId: string;
    connectionId?: string;
    clientVersion?: string;
    nowMs?: number;
  }): DeviceSessionRecord {
    const now = input.nowMs ?? Date.now();
    const nowIso = new Date(now).toISOString();
    const k = this.key(input.userId, input.deviceId);
    const existing = this.sessions.get(k);

    const record: DeviceSessionRecord = existing
      ? {
          ...existing,
          sessionId: generateOpaqueId("sess", 10),
          connectionId: input.connectionId || generateOpaqueId("conn", 8),
          status: "online",
          connectedAt: nowIso,
          lastHeartbeatAt: nowIso,
          disconnectedAt: undefined,
          disconnectReason: undefined,
          reconnectCount: existing.reconnectCount + 1,
          clientVersion: input.clientVersion?.slice(0, 40) || existing.clientVersion,
        }
      : {
          sessionId: generateOpaqueId("sess", 10),
          connectionId: input.connectionId || generateOpaqueId("conn", 8),
          userId: input.userId,
          deviceId: input.deviceId,
          status: "online",
          connectedAt: nowIso,
          firstConnectedAt: nowIso,
          lastHeartbeatAt: nowIso,
          reconnectCount: 0,
          clientVersion: input.clientVersion?.slice(0, 40),
        };

    this.sessions.set(k, record);
    return { ...record };
  }

  recordHeartbeat(userId: string, deviceId: string, latencyMs?: number, nowMs = Date.now()): DeviceSessionRecord | null {
    const rec = this.sessions.get(this.key(userId, deviceId));
    if (!rec || rec.status !== "online") return null;
    rec.lastHeartbeatAt = new Date(nowMs).toISOString();
    if (typeof latencyMs === "number" && Number.isFinite(latencyMs) && latencyMs >= 0) {
      rec.lastLatencyMs = Math.round(latencyMs);
    }
    return { ...rec };
  }

  markDisconnected(
    userId: string,
    deviceId: string,
    connectionId: string,
    reason = "SOCKET_CLOSED",
    nowMs = Date.now()
  ): boolean {
    const rec = this.sessions.get(this.key(userId, deviceId));
    // Ignore stale close events from a superseded connection during fast reconnect.
    if (!rec || rec.connectionId !== connectionId) return false;
    rec.status = reason === "DEVICE_REVOKED" ? "revoked" : "offline";
    rec.disconnectedAt = new Date(nowMs).toISOString();
    rec.disconnectReason = reason.slice(0, 80);
    return true;
  }

  markRevoked(userId: string, deviceId: string, nowMs = Date.now()): void {
    const rec = this.sessions.get(this.key(userId, deviceId));
    if (!rec) return;
    rec.status = "revoked";
    rec.disconnectedAt = new Date(nowMs).toISOString();
    rec.disconnectReason = "DEVICE_REVOKED";
  }

  getSession(userId: string, deviceId: string): DeviceSessionRecord | null {
    const rec = this.sessions.get(this.key(userId, deviceId));
    return rec ? { ...rec } : null;
  }

  listSessionsForUser(userId: string): DeviceSessionRecord[] {
    const out: DeviceSessionRecord[] = [];
    for (const rec of this.sessions.values()) {
      if (rec.userId === userId) out.push({ ...rec });
    }
    return out;
  }

  listOnlineDevices(userId: string): DeviceSessionRecord[] {
    return this.listSessionsForUser(userId).filter((s) => s.status === "online");
  }

  activeSessionCount(): number {
    let count = 0;
    for (const rec of this.sessions.values()) {
      if (rec.status === "online") count += 1;
    }
    return count;
  }

  pruneStaleSessions(nowMs = Date.now()): DeviceSessionRecord[] {
    const stale: DeviceSessionRecord[] = [];
    for (const rec of this.sessions.values()) {
      if (rec.status === "online" && nowMs - Date.parse(rec.lastHeartbeatAt) > this.heartbeatTimeoutMs) {
        rec.status = "offline";
        rec.disconnectedAt = new Date(nowMs).toISOString();
        rec.disconnectReason = "HEARTBEAT_TIMEOUT";
        stale.push({ ...rec });
      }
    }
    return stale;
  }
}
