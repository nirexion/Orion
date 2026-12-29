import crypto from "node:crypto";
import type { WebSocket } from "ws";

export interface DeviceSession {
  userId: string;
  deviceId: string;
  socket: WebSocket;
  connectedAt: number;
  lastHeartbeatAt: number;
}

export interface CommandResultPayload {
  ok: boolean;
  data?: unknown;
  errorCode?: string;
  errorMessage?: string;
  durationMs?: number;
}

interface PendingDispatch {
  resolve: (value: CommandResultPayload) => void;
  reject: (err: Error) => void;
  timer: ReturnType<typeof setTimeout>;
  userId: string;
  deviceId: string;
}

export class DeviceWsHub {
  private readonly sessions = new Map<string, DeviceSession>();
  private readonly pending = new Map<string, PendingDispatch>();

  private key(userId: string, deviceId: string): string {
    return `${userId}:${deviceId}`;
  }

  registerConnection(userId: string, deviceId: string, socket: WebSocket): void {
    const k = this.key(userId, deviceId);
    const existing = this.sessions.get(k);
    if (existing && existing.socket !== socket) {
      existing.socket.close(4001, "Superseded by newer connection");
    }
    const session: DeviceSession = {
      userId,
      deviceId,
      socket,
      connectedAt: Date.now(),
      lastHeartbeatAt: Date.now(),
    };
    this.sessions.set(k, session);

    socket.on("message", (raw) => this.handleMessage(session, raw.toString("utf8")));
    socket.on("close", () => {
      if (this.sessions.get(k)?.socket === socket) {
        this.sessions.delete(k);
      }
      for (const [cmdId, entry] of this.pending.entries()) {
        if (entry.userId === userId && entry.deviceId === deviceId) {
          clearTimeout(entry.timer);
          this.pending.delete(cmdId);
          entry.reject(new Error("DEVICE_OFFLINE"));
        }
      }
    });
  }

  isOnline(userId: string, deviceId: string): boolean {
    const session = this.sessions.get(this.key(userId, deviceId));
    return Boolean(session && session.socket.readyState === 1);
  }

  activeSocketCount(): number {
    return this.sessions.size;
  }

  listOnlineDevices(userId: string): Array<{ deviceId: string; connectedAt: string; lastHeartbeatAt: string }> {
    const out: Array<{ deviceId: string; connectedAt: string; lastHeartbeatAt: string }> = [];
    for (const s of this.sessions.values()) {
      if (s.userId === userId && s.socket.readyState === 1) {
        out.push({
          deviceId: s.deviceId,
          connectedAt: new Date(s.connectedAt).toISOString(),
          lastHeartbeatAt: new Date(s.lastHeartbeatAt).toISOString(),
        });
      }
    }
    return out;
  }

  sendFrame(userId: string, deviceId: string, frame: Record<string, unknown>): boolean {
    const session = this.sessions.get(this.key(userId, deviceId));
    if (!session || session.socket.readyState !== 1) return false;
    session.socket.send(JSON.stringify(frame));
    return true;
  }

  disconnectUser(userId: string, deviceId?: string, reason = "BRIDGE_KILLED"): number {
    let closed = 0;
    for (const [k, s] of this.sessions.entries()) {
      if (s.userId === userId && (!deviceId || s.deviceId === deviceId)) {
        try {
          s.socket.send(JSON.stringify({ v: 1, type: "policy.revoke", ts: Date.now(), payload: { reason } }));
          s.socket.close(4003, reason);
        } catch {
          // ignore close race
        }
        this.sessions.delete(k);
        closed += 1;
      }
    }
    return closed;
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
    const session = this.sessions.get(this.key(input.userId, input.deviceId));
    if (!session || session.socket.readyState !== 1) {
      throw new Error("DEVICE_OFFLINE");
    }

    const commandId = input.commandId || `cmd_${crypto.randomBytes(12).toString("hex")}`;
    const now = Date.now();
    const frame = {
      v: 1,
      type: "command.dispatch",
      id: commandId,
      ts: now,
      expiresAt: now + input.timeoutMs,
      payload: {
        tool: input.tool,
        tier: input.tier,
        args: input.args,
        clientName: input.clientName,
        idempotencyKey: commandId,
      },
    };

    return new Promise<CommandResultPayload>((resolve, reject) => {
      const timer = setTimeout(() => {
        this.pending.delete(commandId);
        reject(new Error("COMMAND_TIMEOUT"));
      }, input.timeoutMs);

      this.pending.set(commandId, {
        resolve,
        reject,
        timer,
        userId: input.userId,
        deviceId: input.deviceId,
      });

      session.socket.send(JSON.stringify(frame), (err) => {
        if (err) {
          clearTimeout(timer);
          this.pending.delete(commandId);
          reject(new Error("DEVICE_OFFLINE"));
        }
      });
    });
  }

  private handleMessage(session: DeviceSession, rawText: string): void {
    let msg: Record<string, unknown>;
    try {
      msg = JSON.parse(rawText) as Record<string, unknown>;
    } catch {
      return;
    }
    if (msg.v !== 1 || typeof msg.type !== "string") return;

    session.lastHeartbeatAt = Date.now();

    if (msg.type === "ping") {
      session.socket.send(JSON.stringify({ v: 1, type: "pong", id: msg.id ?? "p", ts: Date.now() }));
      return;
    }

    if (msg.type === "pong") {
      return;
    }

    if (msg.type === "command.result" && typeof msg.id === "string") {
      const waiter = this.pending.get(msg.id);
      if (!waiter || waiter.userId !== session.userId || waiter.deviceId !== session.deviceId) return;
      clearTimeout(waiter.timer);
      this.pending.delete(msg.id);
      const payload = (msg.payload || {}) as CommandResultPayload;
      waiter.resolve({
        ok: Boolean(payload.ok),
        data: payload.data,
        errorCode: typeof payload.errorCode === "string" ? payload.errorCode : undefined,
        errorMessage: typeof payload.errorMessage === "string" ? payload.errorMessage : undefined,
        durationMs: typeof payload.durationMs === "number" ? payload.durationMs : undefined,
      });
    }
  }
}
