import type { ApprovalQueue } from "../approvals/approvalQueue.js";
import type { AuditService } from "../audit/auditService.js";
import type { AuditStore } from "../audit/auditStore.js";
import type { AuthenticationService } from "../auth/authenticationService.js";
import type { AccessTokenClaims } from "../auth/oauth21.js";
import type { DeviceRelay } from "../bridge/deviceRelay.js";
import type { DeviceWsHub } from "../bridge/wsHub.js";
import { validateToolInvocation, type RiskTier } from "../registry/toolRegistry.js";
import { ReplayProtector, SlidingWindowRateLimiter, generateOpaqueId } from "../security/guards.js";
import type { SecurityControlStore } from "../security/securityControlStore.js";

export interface RouteResult {
  ok: boolean;
  commandId?: string;
  data: Record<string, unknown>;
  errorCode?: string;
}

export interface RouteOptions {
  commandId?: string;
  nonce?: string;
  timestampMs?: number;
  ipHint?: string;
}

export type TrackedCommandStatus =
  | "pending"
  | "awaiting_approval"
  | "completed"
  | "failed"
  | "blocked";

export interface CommandExecutionRecord {
  commandId: string;
  userId: string;
  deviceId: string;
  clientName: string;
  tool: string;
  tier: RiskTier;
  status: TrackedCommandStatus;
  ok?: boolean;
  errorCode?: string;
  createdAt: string;
  completedAt?: string;
  durationMs?: number;
}

/**
 * Core Service #3: CommandRouter.
 *
 * Receives authorized MCP / REST tool requests, enforces rate limits, replay
 * protection (nonce + timestamp window), strict allowlist schema validation
 * (no arbitrary remote shell execution), per-device ownership authorization,
 * command ID tracking, T2 human approval escalation, and relay dispatch.
 */
export class CommandRouter {
  private readonly wsHub: DeviceWsHub;
  private readonly relay?: DeviceRelay;
  private readonly approvals: ApprovalQueue;
  private readonly audit: AuditStore;
  private readonly auditService?: AuditService;
  private readonly authService?: AuthenticationService;
  private readonly securityControls?: SecurityControlStore;
  private readonly rateLimiter = new SlidingWindowRateLimiter({ windowMs: 60_000 });
  private readonly replayProtector: ReplayProtector;
  private readonly commandHistory = new Map<string, CommandExecutionRecord>();
  private readonly maxTrackedCommands: number;
  private readonly defaultTimeoutMs: number;
  private readonly rateLimitPerMin: number;

  constructor(deps: {
    wsHub: DeviceWsHub;
    relay?: DeviceRelay;
    approvals: ApprovalQueue;
    audit: AuditStore;
    auditService?: AuditService;
    authService?: AuthenticationService;
    securityControls?: SecurityControlStore;
    defaultTimeoutMs: number;
    rateLimitPerMin: number;
    replayWindowMs?: number;
    maxTrackedCommands?: number;
  }) {
    this.wsHub = deps.wsHub;
    this.relay = deps.relay;
    this.approvals = deps.approvals;
    this.audit = deps.audit;
    this.auditService = deps.auditService;
    this.authService = deps.authService;
    this.securityControls = deps.securityControls;
    this.defaultTimeoutMs = deps.defaultTimeoutMs;
    this.rateLimitPerMin = deps.rateLimitPerMin;
    this.replayProtector = new ReplayProtector({ windowMs: deps.replayWindowMs ?? 60_000 });
    this.maxTrackedCommands = deps.maxTrackedCommands ?? 2000;
  }

  deleteHistoryForUser(userId: string): number {
    let removed = 0;
    for (const [cmdId, rec] of this.commandHistory.entries()) {
      if (rec.userId === userId) {
        this.commandHistory.delete(cmdId);
        removed += 1;
      }
    }
    return removed;
  }

  getCommandStatus(userId: string, commandId: string): CommandExecutionRecord | null {
    const rec = this.commandHistory.get(commandId);
    if (!rec || rec.userId !== userId) return null;
    return { ...rec };
  }

  listRecentCommands(userId: string, deviceId?: string, limit = 50): CommandExecutionRecord[] {
    const capped = Math.min(Math.max(limit, 1), 200);
    return [...this.commandHistory.values()]
      .filter((r) => r.userId === userId && (!deviceId || r.deviceId === deviceId))
      .slice(-capped)
      .reverse()
      .map((r) => ({ ...r }));
  }

  async execute(
    claims: AccessTokenClaims,
    toolName: string,
    rawArgs: unknown,
    options: RouteOptions = {}
  ): Promise<RouteResult> {
    const started = Date.now();
    const commandId =
      options.commandId && /^[a-zA-Z0-9_-]{8,128}$/.test(options.commandId)
        ? options.commandId
        : generateOpaqueId("cmd", 12);

    // 1. Per-session rate limit
    if (!this.rateLimiter.allow(`${claims.sub}:${claims.gid}`, this.rateLimitPerMin)) {
      this.recordAudit(claims, commandId, toolName, "T0", "blocked_policy", false, "RATE_LIMITED", started, options.ipHint);
      this.track(commandId, claims, toolName, "T0", "blocked", false, "RATE_LIMITED", started);
      return { ok: false, commandId, errorCode: "RATE_LIMITED", data: { error: "RATE_LIMITED", command_id: commandId } };
    }

    // 2. Replay protection when nonce/timestamp are supplied
    if (options.nonce !== undefined) {
      const replayCheck = this.replayProtector.validateAndConsume(
        `${claims.sub}:${claims.did}:${claims.gid}`,
        options.nonce,
        options.timestampMs
      );
      if (!replayCheck.ok) {
        this.recordAudit(claims, commandId, toolName, "T0", "blocked_policy", false, replayCheck.code, started, options.ipHint);
        this.track(commandId, claims, toolName, "T0", "blocked", false, replayCheck.code, started);
        return {
          ok: false,
          commandId,
          errorCode: replayCheck.code,
          data: { error: replayCheck.code, command_id: commandId },
        };
      }
    }

    // 3. Per-device ownership / revocation check (when AuthenticationService is wired)
    if (this.authService && claims.did) {
      try {
        this.authService.assertDeviceOwnership(claims.sub, claims.did);
      } catch (err) {
        const code = err instanceof Error ? err.message : "DEVICE_REVOKED";
        this.recordAudit(claims, commandId, toolName, "T0", "blocked_policy", false, code, started, options.ipHint);
        this.track(commandId, claims, toolName, "T0", "blocked", false, code, started);
        return { ok: false, commandId, errorCode: code, data: { error: code, command_id: commandId } };
      }
    }

    // 4. Strict allowlist validation (blocks unknown tools / remote shell / spoofed fields)
    let validated;
    try {
      validated = validateToolInvocation(toolName, rawArgs);
    } catch (err) {
      const msg = err instanceof Error ? err.message : "INVALID_ARGUMENTS";
      const code = msg.startsWith("UNKNOWN_TOOL:") ? "UNKNOWN_TOOL" : "INVALID_ARGUMENTS";
      this.recordAudit(claims, commandId, toolName, "T0", "blocked_policy", false, code, started, options.ipHint);
      this.track(commandId, claims, toolName, "T0", "blocked", false, code, started);
      return { ok: false, commandId, errorCode: code, data: { error: msg, command_id: commandId } };
    }

    const { tool, args, effectiveTier } = validated;

    // 4.5. Master automation switch & individual tool permission revocation
    if (this.securityControls) {
      if (!this.securityControls.isMasterAutomationEnabled(claims.sub)) {
        this.recordAudit(claims, commandId, tool.name, effectiveTier, "blocked_policy", false, "AUTOMATION_DISABLED", started, options.ipHint);
        this.track(commandId, claims, tool.name, effectiveTier, "blocked", false, "AUTOMATION_DISABLED", started);
        return {
          ok: false,
          commandId,
          errorCode: "AUTOMATION_DISABLED",
          data: { error: "Master automation switch is turned off.", command_id: commandId },
        };
      }
      if (this.securityControls.isToolRevoked(claims.sub, tool.name)) {
        this.recordAudit(claims, commandId, tool.name, effectiveTier, "blocked_policy", false, "TOOL_REVOKED", started, options.ipHint);
        this.track(commandId, claims, tool.name, effectiveTier, "blocked", false, "TOOL_REVOKED", started);
        return {
          ok: false,
          commandId,
          errorCode: "TOOL_REVOKED",
          data: { error: `Permission for tool '${tool.name}' has been revoked by the user.`, command_id: commandId },
        };
      }
    }

    // 5. Server-side OAuth scope check
    if (!claims.scopes.includes(tool.scope)) {
      this.recordAudit(claims, commandId, tool.name, effectiveTier, "blocked_policy", false, "PERMISSION_MISSING", started, options.ipHint);
      this.track(commandId, claims, tool.name, effectiveTier, "blocked", false, "PERMISSION_MISSING", started);
      return {
        ok: false,
        commandId,
        errorCode: "PERMISSION_MISSING",
        data: { error: `Missing scope: ${tool.scope}`, command_id: commandId },
      };
    }

    // 6. Read status of pending T2 action directly from ApprovalQueue
    if (tool.name === "action.get_status") {
      const actionId = String(args.action_id);
      const record = this.approvals.getForUser(claims.sub, actionId);
      if (!record) {
        return { ok: false, commandId, errorCode: "NOT_FOUND", data: { error: "Action not found", command_id: commandId } };
      }
      return {
        ok: true,
        commandId,
        data: {
          command_id: commandId,
          action_id: record.actionId,
          status: record.status,
          tool: record.tool,
          expires_at: new Date(record.expiresAt).toISOString(),
        },
      };
    }

    // 7. T2 actions never auto-execute: enqueue for explicit one-tap human confirmation on Android
    if (effectiveTier === "T2") {
      const summary =
        typeof args.summary === "string"
          ? args.summary
          : `${claims.cname} requested ${tool.name}`;
      const pending = this.approvals.enqueue({
        userId: claims.sub,
        commandId,
        deviceId: claims.did,
        clientName: claims.cname,
        tool: tool.name,
        summary,
        args,
      });

      const approvalFrame = {
        v: 1,
        type: "approval.request",
        id: pending.actionId,
        ts: Date.now(),
        expiresAt: pending.expiresAt,
        payload: {
          actionId: pending.actionId,
          commandId,
          clientName: claims.cname,
          tool: tool.name,
          tier: "T2",
          summary: pending.summary,
          argsHash: pending.argsHash,
        },
      };
      if (this.relay) {
        this.relay.sendFrame(claims.sub, claims.did, approvalFrame);
      } else {
        this.wsHub.sendFrame(claims.sub, claims.did, approvalFrame);
      }

      this.recordAudit(claims, commandId, tool.name, "T2", "awaiting_approval", true, undefined, started, options.ipHint);
      this.track(commandId, claims, tool.name, "T2", "awaiting_approval", true, undefined, started);

      return {
        ok: true,
        commandId,
        data: {
          command_id: commandId,
          status: "awaiting_approval",
          action_id: pending.actionId,
          expires_in_sec: Math.max(1, Math.round((pending.expiresAt - Date.now()) / 1000)),
          summary: pending.summary,
        },
      };
    }

    // 8. Dispatch T0/T1 command through DeviceRelay to the paired online Android device
    this.track(commandId, claims, tool.name, effectiveTier, "pending", undefined, undefined, started);
    try {
      const dispatchPayload = {
        userId: claims.sub,
        deviceId: claims.did,
        commandId,
        tool: tool.name,
        tier: effectiveTier,
        args,
        clientName: claims.cname,
        timeoutMs: this.defaultTimeoutMs,
      };
      const result = this.relay
        ? await this.relay.dispatchCommand(dispatchPayload)
        : await this.wsHub.dispatchCommand(dispatchPayload);

      const durationMs = result.durationMs ?? Date.now() - started;
      this.recordAudit(
        claims,
        commandId,
        tool.name,
        effectiveTier,
        result.ok ? "auto_run" : "failed",
        result.ok,
        result.errorCode,
        started,
        options.ipHint,
        durationMs
      );
      this.track(
        commandId,
        claims,
        tool.name,
        effectiveTier,
        result.ok ? "completed" : "failed",
        result.ok,
        result.errorCode,
        started,
        durationMs
      );

      if (!result.ok) {
        return {
          ok: false,
          commandId,
          errorCode: result.errorCode || "EXECUTION_FAILED",
          data: {
            command_id: commandId,
            error: result.errorMessage || result.errorCode || "EXECUTION_FAILED",
          },
        };
      }
      return {
        ok: true,
        commandId,
        data: {
          command_id: commandId,
          ...((result.data as Record<string, unknown>) || { ok: true }),
        },
      };
    } catch (err) {
      const code = err instanceof Error ? err.message : "DEVICE_OFFLINE";
      this.recordAudit(claims, commandId, tool.name, effectiveTier, "failed", false, code, started, options.ipHint);
      this.track(commandId, claims, tool.name, effectiveTier, "failed", false, code, started);
      return { ok: false, commandId, errorCode: code, data: { command_id: commandId, error: code } };
    }
  }

  private recordAudit(
    claims: AccessTokenClaims,
    commandId: string,
    tool: string,
    tier: RiskTier,
    decision: "auto_run" | "awaiting_approval" | "approved_executed" | "denied" | "blocked_policy" | "failed",
    ok: boolean,
    errorCode: string | undefined,
    startedMs: number,
    ipHint?: string,
    overrideDurationMs?: number
  ): void {
    const durationMs = overrideDurationMs ?? Date.now() - startedMs;
    if (this.auditService) {
      this.auditService.record({
        userId: claims.sub,
        deviceId: claims.did,
        clientName: claims.cname,
        tool,
        tier,
        decision,
        ok,
        errorCode,
        durationMs,
        category: "command",
        commandId,
        actor: claims.cname,
        ipHint,
      });
    } else {
      this.audit.record({
        userId: claims.sub,
        deviceId: claims.did,
        clientName: claims.cname,
        tool,
        tier,
        decision,
        ok,
        errorCode,
        durationMs,
      });
    }
  }

  private track(
    commandId: string,
    claims: AccessTokenClaims,
    tool: string,
    tier: RiskTier,
    status: TrackedCommandStatus,
    ok: boolean | undefined,
    errorCode: string | undefined,
    startedMs: number,
    overrideDurationMs?: number
  ): void {
    const existing = this.commandHistory.get(commandId);
    const createdAt = existing?.createdAt ?? new Date(startedMs).toISOString();
    const isTerminal = status !== "pending";
    this.commandHistory.set(commandId, {
      commandId,
      userId: claims.sub,
      deviceId: claims.did,
      clientName: claims.cname,
      tool,
      tier,
      status,
      ok,
      errorCode,
      createdAt,
      completedAt: isTerminal ? new Date().toISOString() : undefined,
      durationMs: isTerminal ? (overrideDurationMs ?? Math.max(0, Date.now() - startedMs)) : undefined,
    });
    if (this.commandHistory.size > this.maxTrackedCommands) {
      const oldestKey = this.commandHistory.keys().next().value;
      if (oldestKey) this.commandHistory.delete(oldestKey);
    }
  }
}
