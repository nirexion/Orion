import type { RiskTier } from "../registry/toolRegistry.js";
import { generateOpaqueId } from "../security/guards.js";
import { AuditStore, type AuditDecision, type AuditEvent } from "./auditStore.js";

export type AuditCategory = "command" | "auth" | "pairing" | "session" | "revocation" | "security";

export interface ExtendedAuditEvent extends AuditEvent {
  category: AuditCategory;
  commandId?: string;
  actor?: string;
  ipHint?: string;
  reason?: string;
}

export interface AuditFilter {
  userId: string;
  deviceId?: string;
  tool?: string;
  category?: AuditCategory;
  decision?: AuditDecision;
  ok?: boolean;
  sinceMs?: number;
  limit?: number;
}

export interface SecuritySummary {
  userId: string;
  totalEvents: number;
  commandSuccessCount: number;
  commandFailureCount: number;
  blockedPolicyCount: number;
  replayBlockedCount: number;
  rateLimitedCount: number;
  revocationCount: number;
  lastEventAt?: string;
}

/**
 * Core Service #5: AuditService.
 *
 * Append-only metadata-only security & operations audit trail supporting
 * revocation tracking and incident investigations. Never stores raw tool
 * arguments, passwords, tokens, screenshots, or AI conversation history.
 */
export class AuditService {
  private readonly store: AuditStore;
  private readonly records: ExtendedAuditEvent[] = [];
  private readonly maxEvents: number;

  constructor(store: AuditStore = new AuditStore(), maxEvents = 5000) {
    this.store = store;
    this.maxEvents = maxEvents;
  }

  get baseStore(): AuditStore {
    return this.store;
  }

  record(entry: Omit<AuditEvent, "id" | "createdAt"> & {
    category?: AuditCategory;
    commandId?: string;
    actor?: string;
    ipHint?: string;
    reason?: string;
  }): ExtendedAuditEvent {
    const base = this.store.record({
      userId: entry.userId,
      deviceId: entry.deviceId,
      clientName: entry.clientName.slice(0, 80),
      tool: entry.tool.slice(0, 80),
      tier: entry.tier,
      decision: entry.decision,
      ok: entry.ok,
      errorCode: entry.errorCode?.slice(0, 64),
      durationMs: entry.durationMs,
    });

    const extended: ExtendedAuditEvent = {
      ...base,
      category: entry.category ?? "command",
      commandId: entry.commandId?.slice(0, 128),
      actor: entry.actor?.slice(0, 80),
      ipHint: entry.ipHint ? maskIp(entry.ipHint) : undefined,
      reason: entry.reason?.slice(0, 160),
    };
    this.push(extended);
    return Object.freeze({ ...extended });
  }

  recordSecurityEvent(input: {
    userId: string;
    deviceId?: string;
    category: Exclude<AuditCategory, "command">;
    event: string;
    ok: boolean;
    decision?: AuditDecision;
    errorCode?: string;
    actor?: string;
    ipHint?: string;
    reason?: string;
    tier?: RiskTier;
  }): ExtendedAuditEvent {
    const extended: ExtendedAuditEvent = {
      id: generateOpaqueId("evt", 12),
      userId: input.userId,
      deviceId: input.deviceId || "none",
      clientName: input.actor || "orion-backend",
      tool: input.event.slice(0, 80),
      tier: input.tier ?? "T0",
      decision: input.decision ?? (input.ok ? "auto_run" : "blocked_policy"),
      ok: input.ok,
      errorCode: input.errorCode?.slice(0, 64),
      durationMs: 0,
      createdAt: new Date().toISOString(),
      category: input.category,
      actor: input.actor?.slice(0, 80),
      ipHint: input.ipHint ? maskIp(input.ipHint) : undefined,
      reason: input.reason?.slice(0, 160),
    };
    this.push(extended);
    return Object.freeze({ ...extended });
  }

  query(filter: AuditFilter): ExtendedAuditEvent[] {
    const capped = Math.min(Math.max(filter.limit ?? 50, 1), 200);
    return this.records
      .filter((e) => {
        if (e.userId !== filter.userId) return false;
        if (filter.deviceId && e.deviceId !== filter.deviceId) return false;
        if (filter.tool && e.tool !== filter.tool) return false;
        if (filter.category && e.category !== filter.category) return false;
        if (filter.decision && e.decision !== filter.decision) return false;
        if (typeof filter.ok === "boolean" && e.ok !== filter.ok) return false;
        if (typeof filter.sinceMs === "number" && Date.parse(e.createdAt) < filter.sinceMs) return false;
        return true;
      })
      .slice(-capped)
      .reverse()
      .map((e) => ({ ...e }));
  }

  listForUser(userId: string, deviceId?: string, limit = 50): AuditEvent[] {
    return this.query({ userId, deviceId, limit });
  }

  summarizeSecurity(userId: string): SecuritySummary {
    const events = this.records.filter((e) => e.userId === userId);
    let commandSuccessCount = 0;
    let commandFailureCount = 0;
    let blockedPolicyCount = 0;
    let replayBlockedCount = 0;
    let rateLimitedCount = 0;
    let revocationCount = 0;

    for (const e of events) {
      if (e.category === "command") {
        if (e.ok) commandSuccessCount += 1;
        else commandFailureCount += 1;
      }
      if (e.decision === "blocked_policy") blockedPolicyCount += 1;
      if (e.errorCode === "REPLAY_DETECTED" || e.errorCode === "TIMESTAMP_OUT_OF_WINDOW") replayBlockedCount += 1;
      if (e.errorCode === "RATE_LIMITED") rateLimitedCount += 1;
      if (e.category === "revocation") revocationCount += 1;
    }

    const last = events[events.length - 1];
    return {
      userId,
      totalEvents: events.length,
      commandSuccessCount,
      commandFailureCount,
      blockedPolicyCount,
      replayBlockedCount,
      rateLimitedCount,
      revocationCount,
      lastEventAt: last?.createdAt,
    };
  }

  deleteForUser(userId: string): number {
    let removed = 0;
    for (let i = this.records.length - 1; i >= 0; i -= 1) {
      if (this.records[i]!.userId === userId) {
        this.records.splice(i, 1);
        removed += 1;
      }
    }
    this.store.deleteForUser?.(userId);
    return removed;
  }

  private push(event: ExtendedAuditEvent): void {
    this.records.push(event);
    if (this.records.length > this.maxEvents) {
      this.records.splice(0, this.records.length - this.maxEvents);
    }
  }
}

function maskIp(ip: string): string {
  if (ip.includes(":")) {
    const parts = ip.split(":");
    return `${parts.slice(0, 3).join(":")}:*`;
  }
  const octets = ip.split(".");
  if (octets.length === 4) return `${octets[0]}.${octets[1]}.${octets[2]}.x`;
  return ip.slice(0, 16);
}
