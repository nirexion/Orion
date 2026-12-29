import crypto from "node:crypto";
import type { McpServer } from "@modelcontextprotocol/sdk/server/mcp.js";
import type { StreamableHTTPServerTransport } from "@modelcontextprotocol/sdk/server/streamableHttp.js";
import type { AccessTokenClaims } from "../auth/oauth21.js";
import { matchProviderByClientName, type ProviderId } from "../integrations/providerRegistry.js";

export interface ManagedMcpSession {
  sessionId: string;
  userId: string;
  deviceId: string;
  grantId: string;
  clientId: string;
  clientName: string;
  providerId: ProviderId;
  scopes: string[];
  transport: StreamableHTTPServerTransport;
  server: McpServer;
  createdAt: number;
  lastAccessedAt: number;
}

export interface PublicMcpSessionSummary {
  sessionId: string;
  deviceId: string;
  grantId: string;
  clientId: string;
  clientName: string;
  providerId: ProviderId;
  scopes: string[];
  createdAt: string;
  lastAccessedAt: string;
}

/**
 * Manages authenticated Streamable HTTP MCP sessions with strict ownership binding,
 * idle TTL eviction, and bounded concurrency. Prevents cross-user session hijacking.
 */
export class McpSessionManager {
  private readonly sessions = new Map<string, ManagedMcpSession>();
  private readonly idleTtlMs: number;
  private readonly maxSessions: number;

  constructor(options: { idleTtlMs?: number; maxSessions?: number } = {}) {
    this.idleTtlMs = options.idleTtlMs ?? 30 * 60_000;
    this.maxSessions = options.maxSessions ?? 500;
  }

  generateSessionId(): string {
    return crypto.randomUUID();
  }

  register(
    sessionId: string,
    claims: AccessTokenClaims,
    transport: StreamableHTTPServerTransport,
    server: McpServer
  ): void {
    this.evictExpired();
    if (this.sessions.size >= this.maxSessions) {
      const oldestKey = this.sessions.keys().next().value;
      if (oldestKey) void this.terminate(oldestKey);
    }
    const now = Date.now();
    this.sessions.set(sessionId, {
      sessionId,
      userId: claims.sub,
      deviceId: claims.did,
      grantId: claims.gid,
      clientId: claims.cid,
      clientName: claims.cname,
      providerId: matchProviderByClientName(claims.cname),
      scopes: [...claims.scopes],
      transport,
      server,
      createdAt: now,
      lastAccessedAt: now,
    });
  }

  /**
   * Returns the active session ONLY if it belongs to the exact same user, device, and grant.
   */
  getAuthorized(sessionId: string, claims: AccessTokenClaims): { session: ManagedMcpSession } | { error: "not_found" | "forbidden" } {
    const rec = this.sessions.get(sessionId);
    if (!rec) return { error: "not_found" };
    if (Date.now() - rec.lastAccessedAt > this.idleTtlMs) {
      void this.terminate(sessionId);
      return { error: "not_found" };
    }
    if (rec.userId !== claims.sub || rec.deviceId !== claims.did || rec.grantId !== claims.gid) {
      return { error: "forbidden" };
    }
    rec.lastAccessedAt = Date.now();
    return { session: rec };
  }

  listSessionsForUser(userId: string, deviceId?: string): PublicMcpSessionSummary[] {
    this.evictExpired();
    return [...this.sessions.values()]
      .filter((rec) => rec.userId === userId && (!deviceId || rec.deviceId === deviceId))
      .sort((a, b) => b.lastAccessedAt - a.lastAccessedAt)
      .map((rec) => ({
        sessionId: rec.sessionId,
        deviceId: rec.deviceId,
        grantId: rec.grantId,
        clientId: rec.clientId,
        clientName: rec.clientName,
        providerId: rec.providerId,
        scopes: [...rec.scopes],
        createdAt: new Date(rec.createdAt).toISOString(),
        lastAccessedAt: new Date(rec.lastAccessedAt).toISOString(),
      }));
  }

  async terminateSessionForUser(userId: string, sessionId: string): Promise<"terminated" | "not_found" | "forbidden"> {
    const rec = this.sessions.get(sessionId);
    if (!rec) return "not_found";
    if (rec.userId !== userId) return "forbidden";
    await this.terminate(sessionId);
    return "terminated";
  }

  async terminateForGrant(userId: string, grantId: string): Promise<number> {
    let closed = 0;
    for (const [id, rec] of [...this.sessions.entries()]) {
      if (rec.userId === userId && rec.grantId === grantId) {
        await this.terminate(id);
        closed += 1;
      }
    }
    return closed;
  }

  async terminate(sessionId: string): Promise<boolean> {
    const rec = this.sessions.get(sessionId);
    if (!rec) return false;
    this.sessions.delete(sessionId);
    await rec.transport.close().catch(() => {});
    await rec.server.close().catch(() => {});
    return true;
  }

  async terminateForDevice(userId: string, deviceId: string): Promise<number> {
    let closed = 0;
    for (const [id, rec] of [...this.sessions.entries()]) {
      if (rec.userId === userId && rec.deviceId === deviceId) {
        await this.terminate(id);
        closed += 1;
      }
    }
    return closed;
  }

  async terminateForUser(userId: string): Promise<number> {
    let closed = 0;
    for (const [id, rec] of [...this.sessions.entries()]) {
      if (rec.userId === userId) {
        await this.terminate(id);
        closed += 1;
      }
    }
    return closed;
  }

  async terminateAll(): Promise<void> {
    for (const id of [...this.sessions.keys()]) {
      await this.terminate(id);
    }
  }

  activeCount(): number {
    this.evictExpired();
    return this.sessions.size;
  }

  private evictExpired(): void {
    const now = Date.now();
    for (const [id, rec] of [...this.sessions.entries()]) {
      if (now - rec.lastAccessedAt > this.idleTtlMs) {
        void this.terminate(id);
      }
    }
  }
}
