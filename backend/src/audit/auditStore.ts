import crypto from "node:crypto";
import type { RiskTier } from "../registry/toolRegistry.js";

export type AuditDecision =
  | "auto_run"
  | "awaiting_approval"
  | "approved_executed"
  | "denied"
  | "blocked_policy"
  | "failed";

export interface AuditEvent {
  id: string;
  userId: string;
  deviceId: string;
  clientName: string;
  tool: string;
  tier: RiskTier;
  decision: AuditDecision;
  ok: boolean;
  errorCode?: string;
  durationMs: number;
  createdAt: string;
}

/**
 * Append-only metadata-only audit log.
 * Intentionally excludes raw arguments, screenshots, screen text, or conversation history.
 */
export class AuditStore {
  private readonly events: AuditEvent[] = [];
  private readonly maxInMemory: number;

  constructor(maxInMemory = 5000) {
    this.maxInMemory = maxInMemory;
  }

  record(entry: Omit<AuditEvent, "id" | "createdAt">): AuditEvent {
    const event: AuditEvent = {
      ...entry,
      id: `evt_${crypto.randomBytes(12).toString("hex")}`,
      durationMs: Math.max(0, Math.round(entry.durationMs)),
      createdAt: new Date().toISOString(),
    };
    this.events.push(event);
    if (this.events.length > this.maxInMemory) {
      this.events.splice(0, this.events.length - this.maxInMemory);
    }
    return Object.freeze({ ...event });
  }

  listForUser(userId: string, deviceId?: string, limit = 50): AuditEvent[] {
    const capped = Math.min(Math.max(limit, 1), 200);
    return this.events
      .filter((e) => e.userId === userId && (!deviceId || e.deviceId === deviceId))
      .slice(-capped)
      .reverse()
      .map((e) => ({ ...e }));
  }

  deleteForUser(userId: string): number {
    let removed = 0;
    for (let i = this.events.length - 1; i >= 0; i -= 1) {
      if (this.events[i]!.userId === userId) {
        this.events.splice(i, 1);
        removed += 1;
      }
    }
    return removed;
  }
}
