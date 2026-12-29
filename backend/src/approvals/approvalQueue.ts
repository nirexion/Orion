import crypto from "node:crypto";

export type PendingActionStatus = "pending" | "approved" | "denied" | "expired" | "executed";

export interface PendingActionRecord {
  actionId: string;
  userId: string;
  commandId: string;
  deviceId: string;
  clientName: string;
  tool: string;
  tier: "T2";
  summary: string;
  argsHash: string;
  args: Record<string, unknown>;
  status: PendingActionStatus;
  createdAt: number;
  expiresAt: number;
  decidedAt?: number;
}

export type DecisionResult =
  | { outcome: "approved_claimed"; action: PendingActionRecord }
  | { outcome: "denied"; action: PendingActionRecord }
  | { outcome: "expired" }
  | { outcome: "not_found_or_already_decided" };

/**
 * Atomic single-use T2 approval state machine.
 * In multi-instance Cloud Run deployments, back these methods with a Firestore transaction
 * on users/{uid}/pendingActions/{actionId} using the identical status transition guard.
 */
export class ApprovalQueue {
  private readonly records = new Map<string, PendingActionRecord>();
  private readonly ttlMs: number;

  constructor(ttlMs = 120_000) {
    this.ttlMs = ttlMs;
  }

  enqueue(input: {
    userId: string;
    commandId: string;
    deviceId: string;
    clientName: string;
    tool: string;
    summary: string;
    args: Record<string, unknown>;
  }): PendingActionRecord {
    const now = Date.now();
    const actionId = `act_${crypto.randomBytes(12).toString("hex")}`;
    const argsHash = crypto.createHash("sha256").update(JSON.stringify(input.args)).digest("hex");

    const record: PendingActionRecord = {
      actionId,
      userId: input.userId,
      commandId: input.commandId,
      deviceId: input.deviceId,
      clientName: input.clientName,
      tool: input.tool,
      tier: "T2",
      summary: input.summary.slice(0, 240),
      argsHash,
      args: input.args,
      status: "pending",
      createdAt: now,
      expiresAt: now + this.ttlMs,
    };
    this.records.set(actionId, record);
    return this.snapshot(record);
  }

  getForUser(userId: string, actionId: string): PendingActionRecord | null {
    const rec = this.records.get(actionId);
    if (!rec || rec.userId !== userId) return null;
    if (rec.status === "pending" && Date.now() >= rec.expiresAt) {
      rec.status = "expired";
    }
    return this.snapshot(rec);
  }

  /**
   * Synchronous atomic check-and-transition guarantees concurrent duplicate approvals
   * claim execution AT MOST ONCE.
   */
  decide(
    userId: string,
    actionId: string,
    decision: "approve" | "deny",
    deviceId?: string
  ): DecisionResult {
    const rec = this.records.get(actionId);
    if (!rec || rec.userId !== userId) {
      return { outcome: "not_found_or_already_decided" };
    }
    if (deviceId !== undefined && rec.deviceId !== deviceId) {
      return { outcome: "not_found_or_already_decided" };
    }
    if (rec.status !== "pending") {
      return { outcome: "not_found_or_already_decided" };
    }
    const now = Date.now();
    if (now >= rec.expiresAt) {
      rec.status = "expired";
      return { outcome: "expired" };
    }
    rec.decidedAt = now;
    if (decision === "deny") {
      rec.status = "denied";
      return { outcome: "denied", action: this.snapshot(rec) };
    }
    rec.status = "approved";
    return { outcome: "approved_claimed", action: this.snapshot(rec) };
  }

  markExecuted(userId: string, actionId: string): void {
    const rec = this.records.get(actionId);
    if (rec && rec.userId === userId && rec.status === "approved") {
      rec.status = "executed";
    }
  }

  revokeForDevice(userId: string, deviceId: string): number {
    let count = 0;
    const now = Date.now();
    for (const rec of this.records.values()) {
      if (rec.userId === userId && rec.deviceId === deviceId && rec.status === "pending") {
        rec.status = "denied";
        rec.decidedAt = now;
        count += 1;
      }
    }
    return count;
  }

  revokeAllForUser(userId: string): number {
    let count = 0;
    const now = Date.now();
    for (const rec of this.records.values()) {
      if (rec.userId === userId && rec.status === "pending") {
        rec.status = "denied";
        rec.decidedAt = now;
        count += 1;
      }
    }
    return count;
  }

  private snapshot(rec: PendingActionRecord): PendingActionRecord {
    return { ...rec, args: { ...rec.args } };
  }
}
