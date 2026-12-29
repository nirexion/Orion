import crypto from "node:crypto";
import fs from "node:fs";
import http from "node:http";
import https from "node:https";
import { StreamableHTTPServerTransport } from "@modelcontextprotocol/sdk/server/streamableHttp.js";
import { isInitializeRequest } from "@modelcontextprotocol/sdk/types.js";
import { WebSocketServer } from "ws";
import { z } from "zod";
import { ApprovalQueue } from "./approvals/approvalQueue.js";
import { AuditService, type AuditCategory } from "./audit/auditService.js";
import { AuditStore, type AuditDecision } from "./audit/auditStore.js";
import { AuthenticationService, type VerifiedOrionToken } from "./auth/authenticationService.js";
import { OAuth21Service, SUPPORTED_SCOPES, type AccessTokenClaims } from "./auth/oauth21.js";
import { DeviceRelay } from "./bridge/deviceRelay.js";
import { DeviceWsHub } from "./bridge/wsHub.js";
import { loadConfig, type OrionBackendConfig } from "./config/env.js";
import { DeviceCapabilityStore } from "./integrations/deviceCapabilities.js";
import { normalizeIntegrationError } from "./integrations/errors.js";
import {
  PROVIDER_COMPATIBILITY_REGISTRY,
  SUPPORTED_MCP_PROTOCOL_VERSIONS,
  buildEndpointConfiguration,
  evaluateClientCompatibility,
  getProviderEntry,
  type ProviderId,
} from "./integrations/providerRegistry.js";
import { createScopedMcpServer } from "./mcp/mcpServer.js";
import { McpSessionManager } from "./mcp/mcpSessionManager.js";
import {
  BLOCKED_OPERATIONS,
  buildToolCatalogueWithPermissions,
} from "./mcp/orionMcpTools.js";
import type { OAuthScope } from "./registry/toolRegistry.js";
import { CommandRouter } from "./router/commandRouter.js";
import { MetricsCollector } from "./observability/metrics.js";
import { SlidingWindowRateLimiter, extractClientKey } from "./security/guards.js";
import { SecurityControlStore } from "./security/securityControlStore.js";
import { DeviceSessionService } from "./sessions/deviceSessionService.js";
import { InMemoryStorageAdapter, type OrionStorageAdapter } from "./storage/storeAdapter.js";
import { renderPortalHtml } from "./web/portalHtml.js";

const MAX_BODY_BYTES = 128 * 1024;
const MAX_WS_PAYLOAD_BYTES = 64 * 1024;

// Strict request body validation schemas
const registerUserSchema = z
  .object({
    email: z.string().email().max(254),
    password: z.string().min(8).max(128),
    displayName: z.string().min(1).max(80).optional(),
  })
  .strict();

const loginSchema = z
  .object({
    email: z.string().email().max(254),
    password: z.string().min(1).max(128),
  })
  .strict();

const registerDeviceSchema = z
  .object({
    deviceName: z.string().min(2).max(80),
    model: z.string().max(80).optional(),
    androidVersion: z.string().max(32).optional(),
    capabilities: z.array(z.string().max(64)).max(40).optional(),
  })
  .strict();

const createPairingSchema = z
  .object({
    deviceId: z.string().min(4).max(128).optional(),
    deviceName: z.string().min(2).max(80).optional(),
    scopes: z.array(z.string().max(40)).max(8).optional(),
  })
  .strict();

const completePairingSchema = z
  .object({
    pairingId: z.string().min(4).max(128),
    pairingCode: z.string().min(4).max(32),
    challengeNonce: z.string().min(8).max(200),
    model: z.string().max(80).optional(),
    androidVersion: z.string().max(32).optional(),
    capabilities: z.array(z.string().max(64)).max(40).optional(),
  })
  .strict();

const restCommandSchema = z
  .object({
    deviceId: z.string().min(4).max(128),
    tool: z.string().min(2).max(80),
    args: z.record(z.string(), z.unknown()).optional(),
    commandId: z.string().regex(/^[a-zA-Z0-9_-]{8,128}$/).optional(),
    nonce: z.string().min(8).max(160).optional(),
    timestampMs: z.number().finite().optional(),
    scopes: z.array(z.string().max(40)).max(8).optional(),
  })
  .strict();

const refreshSchema = z.object({ refresh_token: z.string().min(8).max(256) }).strict();

const checkClientSchema = z
  .object({
    providerId: z.string().max(40).optional(),
    clientName: z.string().max(120).optional(),
    surface: z.string().max(40).optional(),
    transport: z.string().max(40).optional(),
    protocolVersion: z.string().max(40).optional(),
  })
  .strict();

const authorizeClientSchema = z
  .object({
    deviceId: z.string().min(4).max(128),
    clientName: z.string().min(2).max(80),
    redirectUri: z.string().url().max(512),
    scopes: z.array(z.string().max(40)).min(1).max(8),
  })
  .strict();

const masterSwitchSchema = z.object({ enabled: z.boolean() }).strict();

const toolPermissionSchema = z
  .object({
    tool: z.string().min(2).max(80),
    allowed: z.boolean(),
  })
  .strict();

function hasDangerousPrototypeKeys(value: unknown, depth = 0): boolean {
  if (depth > 8 || !value || typeof value !== "object") return false;
  if (Array.isArray(value)) {
    return value.some((item) => hasDangerousPrototypeKeys(item, depth + 1));
  }
  for (const key of Object.keys(value as Record<string, unknown>)) {
    if (key === "__proto__" || key === "constructor" || key === "prototype") {
      return true;
    }
    if (hasDangerousPrototypeKeys((value as Record<string, unknown>)[key], depth + 1)) {
      return true;
    }
  }
  return false;
}

function readJsonBody(req: http.IncomingMessage): Promise<Record<string, unknown>> {
  return new Promise((resolve, reject) => {
    const chunks: Buffer[] = [];
    let total = 0;
    req.on("data", (chunk: Buffer) => {
      total += chunk.length;
      if (total > MAX_BODY_BYTES) {
        reject(new Error("PAYLOAD_TOO_LARGE"));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });
    req.on("end", () => {
      if (chunks.length === 0) return resolve({});
      try {
        const parsed = JSON.parse(Buffer.concat(chunks).toString("utf8"));
        if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
          return reject(new Error("INVALID_JSON"));
        }
        if (hasDangerousPrototypeKeys(parsed)) {
          return reject(new Error("INVALID_JSON"));
        }
        resolve(parsed as Record<string, unknown>);
      } catch {
        reject(new Error("INVALID_JSON"));
      }
    });
    req.on("error", reject);
  });
}

function writeJson(
  res: http.ServerResponse,
  status: number,
  body: unknown,
  extraHeaders: Record<string, string> = {}
) {
  res.writeHead(status, {
    "Content-Type": "application/json; charset=utf-8",
    "Cache-Control": "no-store",
    "X-Content-Type-Options": "nosniff",
    "X-Frame-Options": "DENY",
    "Cross-Origin-Resource-Policy": "same-origin",
    "Strict-Transport-Security": "max-age=31536000; includeSubDomains",
    "Referrer-Policy": "no-referrer",
    ...extraHeaders,
  });
  res.end(JSON.stringify(body));
}

function extractBearer(req: http.IncomingMessage): string | null {
  const header = req.headers.authorization;
  if (!header || !header.startsWith("Bearer ")) return null;
  const token = header.slice(7).trim();
  return token.length > 0 ? token : null;
}

function parseStrict<T>(schema: z.ZodType<T>, raw: unknown): T {
  const parsed = schema.safeParse(raw);
  if (!parsed.success) {
    throw new Error(`VALIDATION_ERROR:${parsed.error.issues.map((i) => i.message).join("; ")}`);
  }
  return parsed.data;
}

function mapErrorStatus(msg: string): number {
  if (
    msg.includes("TOKEN") ||
    msg === "INVALID_CREDENTIALS" ||
    msg === "DEVICE_REVOKED" ||
    msg === "invalid_grant" ||
    msg === "invalid_grant_reused" ||
    msg === "REFRESH_TOKEN_REUSED" ||
    msg === "INVALID_REFRESH_TOKEN" ||
    msg === "INVALID_PAIRING_CODE" ||
    msg === "INVALID_PAIRING_NONCE"
  ) {
    return 401;
  }
  if (msg === "USER_ALREADY_EXISTS") return 409;
  if (msg === "DEVICE_NOT_FOUND" || msg === "USER_NOT_FOUND") return 404;
  if (msg === "PAIRING_EXPIRED") return 410;
  if (msg === "PAYLOAD_TOO_LARGE") return 413;
  return 400;
}

export interface OrionServerOverrides {
  config?: Partial<OrionBackendConfig>;
  storage?: OrionStorageAdapter;
  heartbeatSweepMs?: number;
}

export function createOrionServer(overrides: OrionServerOverrides = {}) {
  const config: OrionBackendConfig = { ...loadConfig(), ...(overrides.config ?? {}) };
  const storage = overrides.storage ?? new InMemoryStorageAdapter();

  const authService = new AuthenticationService({
    issuer: config.publicBaseUrl,
    signingSecret: config.jwtSigningSecret,
    storage,
    pairingTtlMs: config.pairingTtlMs,
    userTokenTtlSec: config.userTokenTtlSec,
    deviceTokenTtlSec: config.deviceTokenTtlSec,
  });

  const oauth = new OAuth21Service({
    issuer: config.publicBaseUrl,
    signingSecret: config.jwtSigningSecret,
  });

  const sessionService = new DeviceSessionService({
    heartbeatTimeoutMs: config.heartbeatTimeoutMs,
  });

  const wsHub = new DeviceWsHub();
  const approvals = new ApprovalQueue(config.approvalTtlMs);
  const auditStore = new AuditStore();
  const auditService = new AuditService(auditStore);
  const ipLimiter = new SlidingWindowRateLimiter({ windowMs: 60_000 });
  const mcpSessions = new McpSessionManager();
  const capabilityStore = new DeviceCapabilityStore();
  const securityControls = new SecurityControlStore();
  const metrics = new MetricsCollector();
  let shuttingDown = false;
  const metricsToken = (process.env.METRICS_BEARER_TOKEN ?? "").trim();

  const relay = new DeviceRelay({
    wsHub,
    sessionService,
    replayWindowMs: config.replayWindowMs,
    heartbeatSweepMs: overrides.heartbeatSweepMs ?? 30_000,
    hooks: {
      onConnected: ({ userId, deviceId, reconnectCount }) => {
        auditService.recordSecurityEvent({
          userId,
          deviceId,
          category: "session",
          event: reconnectCount > 0 ? "device.reconnected" : "device.connected",
          ok: true,
          reason: reconnectCount > 0 ? `Reconnect #${reconnectCount}` : "Initial connection",
        });
      },
      onDisconnected: ({ userId, deviceId, reason }) => {
        auditService.recordSecurityEvent({
          userId,
          deviceId,
          category: "session",
          event: "device.disconnected",
          ok: true,
          reason,
        });
      },
      onReplayBlocked: ({ userId, deviceId, frameType, code }) => {
        auditService.recordSecurityEvent({
          userId,
          deviceId,
          category: "security",
          event: `ws.replay_blocked:${frameType}`,
          ok: false,
          decision: "blocked_policy",
          errorCode: code,
        });
      },
      onCapabilitiesReported: ({ userId, deviceId, capabilities }) => {
        capabilityStore.recordReport(userId, deviceId, {
          accessibilityEnabled:
            typeof capabilities.accessibilityEnabled === "boolean"
              ? capabilities.accessibilityEnabled
              : undefined,
          overlayGranted:
            typeof capabilities.overlayGranted === "boolean" ? capabilities.overlayGranted : undefined,
          notificationsGranted:
            typeof capabilities.notificationsGranted === "boolean"
              ? capabilities.notificationsGranted
              : undefined,
          notificationListenerEnabled:
            typeof capabilities.notificationListenerEnabled === "boolean"
              ? capabilities.notificationListenerEnabled
              : undefined,
          screenCaptureActive:
            typeof capabilities.screenCaptureActive === "boolean"
              ? capabilities.screenCaptureActive
              : undefined,
          safFolderGranted:
            typeof capabilities.safFolderGranted === "boolean"
              ? capabilities.safFolderGranted
              : undefined,
          androidSdk:
            typeof capabilities.androidSdk === "number" ? capabilities.androidSdk : undefined,
          emergencyStopped:
            typeof capabilities.emergencyStopped === "boolean"
              ? capabilities.emergencyStopped
              : undefined,
          paused: typeof capabilities.paused === "boolean" ? capabilities.paused : undefined,
        });
      },
    },
  });

  const router = new CommandRouter({
    wsHub,
    relay,
    approvals,
    audit: auditStore,
    auditService,
    authService,
    securityControls,
    defaultTimeoutMs: config.defaultCommandTimeoutMs,
    rateLimitPerMin: config.rateLimitPerMin,
    replayWindowMs: config.replayWindowMs,
  });

  const verifyUserBearer = (req: http.IncomingMessage): VerifiedOrionToken | null => {
    const bearer = extractBearer(req);
    if (!bearer) return null;
    return authService.verifyUserToken(bearer);
  };

  const verifyDeviceBearer = (token: string): { sub: string; did: string; jti?: string } => {
    try {
      const v = authService.verifyDeviceToken(token);
      return { sub: v.sub, did: v.did!, jti: v.jti };
    } catch (authErr) {
      const msg = authErr instanceof Error ? authErr.message : "";
      if (msg === "DEVICE_REVOKED" || msg === "TOKEN_REVOKED" || msg === "TOKEN_EXPIRED") {
        throw authErr;
      }
      // Fall back to OAuth 2.1 issued device_ws token only when not an authService token/revocation
      const legacy = oauth.verifyToken(token, "device_ws");
      const registeredDevice = authService.getDeviceForUser(legacy.sub, legacy.did);
      if (registeredDevice && registeredDevice.status === "revoked") {
        throw new Error("DEVICE_REVOKED");
      }
      return { sub: legacy.sub, did: legacy.did, jti: legacy.jti };
    }
  };

  const requestHandler: http.RequestListener = async (req, res) => {
    const url = new URL(req.url || "/", config.publicBaseUrl);
    const origin = req.headers.origin;
    const corsHeaders: Record<string, string> = {};
    if (origin && config.allowedCorsOrigins.includes(origin)) {
      corsHeaders["Access-Control-Allow-Origin"] = origin;
      corsHeaders["Vary"] = "Origin";
      corsHeaders["Access-Control-Allow-Headers"] =
        "Authorization, Content-Type, X-Orion-Nonce, X-Orion-Timestamp, Mcp-Session-Id, Last-Event-ID, MCP-Protocol-Version";
      corsHeaders["Access-Control-Expose-Headers"] = "Mcp-Session-Id";
      corsHeaders["Access-Control-Allow-Methods"] = "GET, POST, DELETE, OPTIONS";
    }

    if (req.method === "OPTIONS") {
      res.writeHead(204, corsHeaders);
      res.end();
      return;
    }

    const requestStartedAtMs = Date.now();
    res.once("finish", () => {
      metrics.recordHttpRequest(res.statusCode, Date.now() - requestStartedAtMs);
      if (res.statusCode === 401 || res.statusCode === 403 || res.statusCode === 429) {
        metrics.recordSecurityEvent();
      }
      if (url.pathname === "/mcp" && res.statusCode >= 400) {
        metrics.recordMcpFailure();
      }
      if (url.pathname === "/v1/commands" && res.statusCode >= 500) {
        metrics.recordCommandError();
      }
    });

    const clientIp = extractClientKey(req);

    // Rate-limit sensitive auth / pairing / OAuth endpoints strictly
    const isAuthOrPairing =
      url.pathname.startsWith("/v1/auth/") ||
      url.pathname.startsWith("/v1/pairing/") ||
      url.pathname.startsWith("/oauth/");
    if (isAuthOrPairing) {
      const rl = ipLimiter.check(`${clientIp}:auth`, config.authRateLimitPerMin);
      if (!rl.allowed) {
        return writeJson(
          res,
          429,
          { error: "RATE_LIMITED" },
          { ...corsHeaders, "Retry-After": String(rl.retryAfterSec) }
        );
      }
    } else if (url.pathname.startsWith("/v1/") || url.pathname === "/mcp") {
      const rl = ipLimiter.check(`${clientIp}:api`, config.rateLimitPerMin * 2);
      if (!rl.allowed) {
        return writeJson(
          res,
          429,
          { error: "RATE_LIMITED" },
          { ...corsHeaders, "Retry-After": String(rl.retryAfterSec) }
        );
      }
    }

    try {
      // Health, readiness & Prometheus metrics
      if (url.pathname === "/health" && req.method === "GET") {
        const snap = metrics.snapshot({
          activeSockets: relay.activeSocketCount(),
          activeSessions: sessionService.activeSessionCount(),
          shuttingDown,
        });
        return writeJson(
          res,
          200,
          {
            status: "ok",
            version: "1.1.0",
            service: "orion-mcp-cloud-backend",
            environment: process.env.NODE_ENV || "development",
            uptimeSec: snap.uptimeSec,
            storageDriver: storage.driver,
            tlsDirectEnabled: Boolean(config.tlsCertPath && config.tlsKeyPath),
          },
          corsHeaders
        );
      }

      if (url.pathname === "/ready" && req.method === "GET") {
        return writeJson(
          res,
          shuttingDown ? 503 : 200,
          {
            status: shuttingDown ? "draining" : "ready",
            activeSockets: relay.activeSocketCount(),
            activeSessions: sessionService.activeSessionCount(),
          },
          corsHeaders
        );
      }

      if (url.pathname === "/metrics" && req.method === "GET") {
        if (metricsToken) {
          const authHeader = String(req.headers.authorization || "");
          const expected = `Bearer ${metricsToken}`;
          const a = Buffer.from(authHeader, "utf8");
          const b = Buffer.from(expected, "utf8");
          if (a.length !== b.length || !crypto.timingSafeEqual(a, b)) {
            return writeJson(res, 401, { error: "unauthorized" }, corsHeaders);
          }
        } else {
          const remoteAddr = req.socket.remoteAddress || "";
          const isLoopback =
            remoteAddr === "127.0.0.1" || remoteAddr === "::1" || remoteAddr === "::ffff:127.0.0.1";
          if (!isLoopback) {
            return writeJson(res, 403, { error: "metrics_token_required" }, corsHeaders);
          }
        }
        const body = metrics.toPrometheusText({
          activeSockets: relay.activeSocketCount(),
          activeSessions: sessionService.activeSessionCount(),
          shuttingDown,
        });
        res.writeHead(200, {
          "Content-Type": "text/plain; version=0.0.4; charset=utf-8",
          "Cache-Control": "no-store",
          "X-Content-Type-Options": "nosniff",
        });
        res.end(body);
        return;
      }

      if (url.pathname === "/" && req.method === "GET") {
        res.writeHead(200, {
          "Content-Type": "text/html; charset=utf-8",
          "X-Content-Type-Options": "nosniff",
          "Strict-Transport-Security": "max-age=31536000; includeSubDomains",
          "Content-Security-Policy": "default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; frame-ancestors 'none'",
        });
        res.end(renderPortalHtml(config.publicBaseUrl));
        return;
      }

      // ------------------------------------------------------------------
      // 1. AuthenticationService REST API
      // ------------------------------------------------------------------
      if (url.pathname === "/v1/auth/register" && req.method === "POST") {
        const body = parseStrict(registerUserSchema, await readJsonBody(req));
        const result = authService.registerUser(body);
        auditService.recordSecurityEvent({
          userId: result.user.userId,
          category: "auth",
          event: "auth.user_registered",
          ok: true,
          ipHint: clientIp,
        });
        return writeJson(res, 201, result, corsHeaders);
      }

      if (url.pathname === "/v1/auth/login" && req.method === "POST") {
        const body = parseStrict(loginSchema, await readJsonBody(req));
        const result = authService.authenticateUser(body);
        auditService.recordSecurityEvent({
          userId: result.user.userId,
          category: "auth",
          event: "auth.user_login",
          ok: true,
          ipHint: clientIp,
        });
        return writeJson(res, 200, result, corsHeaders);
      }

      if (url.pathname === "/v1/auth/logout" && req.method === "POST") {
        const bearer = extractBearer(req);
        if (!bearer) return writeJson(res, 401, { error: "unauthorized" }, corsHeaders);
        const claims = authService.verifyUserToken(bearer);
        authService.revokeTokenByJti(claims.jti);
        auditService.recordSecurityEvent({
          userId: claims.sub,
          category: "revocation",
          event: "auth.token_revoked",
          ok: true,
          ipHint: clientIp,
        });
        return writeJson(res, 200, { status: "revoked" }, corsHeaders);
      }

      if (url.pathname === "/v1/auth/device/refresh" && req.method === "POST") {
        const body = parseStrict(refreshSchema, await readJsonBody(req));
        const tokens = authService.refreshDeviceToken(body.refresh_token);
        return writeJson(res, 200, tokens, corsHeaders);
      }

      // ------------------------------------------------------------------
      // 2. Device registration & pairing REST API
      // ------------------------------------------------------------------
      if (url.pathname === "/v1/devices/register" && req.method === "POST") {
        const claims = verifyUserBearer(req);
        if (!claims) return writeJson(res, 401, { error: "unauthorized" }, corsHeaders);
        const body = parseStrict(registerDeviceSchema, await readJsonBody(req));
        const device = authService.registerDevice(claims.sub, body);
        auditService.recordSecurityEvent({
          userId: claims.sub,
          deviceId: device.deviceId,
          category: "auth",
          event: "device.registered",
          ok: true,
          ipHint: clientIp,
        });
        return writeJson(res, 201, { device }, corsHeaders);
      }

      if (url.pathname === "/v1/devices" && req.method === "GET") {
        const claims = verifyUserBearer(req);
        if (!claims) return writeJson(res, 401, { error: "unauthorized" }, corsHeaders);
        const devices = authService.listDevicesForUser(claims.sub).map((d) => ({
          ...d,
          online: relay.isOnline(claims.sub, d.deviceId),
          session: sessionService.getSession(claims.sub, d.deviceId),
        }));
        return writeJson(res, 200, { devices }, corsHeaders);
      }

      const deviceRevokeMatch = url.pathname.match(/^\/v1\/devices\/([a-zA-Z0-9_-]+)\/revoke$/);
      if (deviceRevokeMatch && req.method === "POST") {
        const claims = verifyUserBearer(req);
        if (!claims) return writeJson(res, 401, { error: "unauthorized" }, corsHeaders);
        const deviceId = deviceRevokeMatch[1]!;
        const revoked = authService.revokeDevice(claims.sub, deviceId);
        if (!revoked) return writeJson(res, 404, { error: "DEVICE_NOT_FOUND" }, corsHeaders);
        oauth.revokeAllForUser(claims.sub, deviceId);
        const cancelledApprovals = approvals.revokeForDevice(claims.sub, deviceId);
        const closedSockets = relay.disconnectDevice(claims.sub, deviceId, "DEVICE_REVOKED");
        const closedMcpSessions = await mcpSessions.terminateForDevice(claims.sub, deviceId);
        auditService.recordSecurityEvent({
          userId: claims.sub,
          deviceId,
          category: "revocation",
          event: "device.revoked",
          ok: true,
          ipHint: clientIp,
          reason: `Closed ${closedSockets} WS socket(s), ${closedMcpSessions} MCP session(s), cancelled ${cancelledApprovals} approval(s)`,
        });
        return writeJson(
          res,
          200,
          { status: "revoked", deviceId, closedSockets, closedMcpSessions, cancelledApprovals },
          corsHeaders
        );
      }

      const deviceCapsMatch = url.pathname.match(/^\/v1\/devices\/([a-zA-Z0-9_-]+)\/capabilities$/);
      if (deviceCapsMatch && req.method === "GET") {
        const claims = verifyUserBearer(req);
        if (!claims) return writeJson(res, 401, { error: "AUTHENTICATION_FAILURE" }, corsHeaders);
        const device = authService.getDeviceForUser(claims.sub, deviceCapsMatch[1]!);
        if (!device) return writeJson(res, 404, { error: "DEVICE_NOT_FOUND" }, corsHeaders);
        const online = relay.isOnline(claims.sub, device.deviceId);
        const snapshot = capabilityStore.getSnapshot(claims.sub, device.deviceId);
        return writeJson(
          res,
          200,
          {
            deviceId: device.deviceId,
            online,
            capabilities: snapshot,
          },
          corsHeaders
        );
      }

      const deviceGetMatch = url.pathname.match(/^\/v1\/devices\/([a-zA-Z0-9_-]+)$/);
      if (deviceGetMatch && req.method === "GET") {
        const claims = verifyUserBearer(req);
        if (!claims) return writeJson(res, 401, { error: "unauthorized" }, corsHeaders);
        const device = authService.getDeviceForUser(claims.sub, deviceGetMatch[1]!);
        if (!device) return writeJson(res, 404, { error: "DEVICE_NOT_FOUND" }, corsHeaders);
        return writeJson(
          res,
          200,
          {
            device,
            online: relay.isOnline(claims.sub, device.deviceId),
            session: sessionService.getSession(claims.sub, device.deviceId),
            capabilities: capabilityStore.getSnapshot(claims.sub, device.deviceId),
          },
          corsHeaders
        );
      }

      if (url.pathname === "/v1/pairing/sessions" && req.method === "POST") {
        const claims = verifyUserBearer(req);
        if (!claims) return writeJson(res, 401, { error: "unauthorized" }, corsHeaders);
        const body = parseStrict(createPairingSchema, await readJsonBody(req));
        const pairing = authService.createPairingSession(claims.sub, body);
        auditService.recordSecurityEvent({
          userId: claims.sub,
          deviceId: pairing.deviceId,
          category: "pairing",
          event: "pairing.session_created",
          ok: true,
          ipHint: clientIp,
        });
        return writeJson(res, 201, pairing, corsHeaders);
      }

      if (url.pathname === "/v1/pairing/complete" && req.method === "POST") {
        const body = parseStrict(completePairingSchema, await readJsonBody(req));
        const paired = authService.completePairingSession(body);
        auditService.recordSecurityEvent({
          userId: paired.userId,
          deviceId: paired.device.deviceId,
          category: "pairing",
          event: "pairing.completed",
          ok: true,
          ipHint: clientIp,
        });
        return writeJson(
          res,
          200,
          {
            device: paired.device,
            token_type: paired.token_type,
            access_token: paired.access_token,
            expires_in: paired.expires_in,
            refresh_token: paired.refresh_token,
            scope: paired.scope,
            relay_path: "/v1/device/ws",
          },
          corsHeaders
        );
      }

      // ------------------------------------------------------------------
      // 3. DeviceSessionService REST API
      // ------------------------------------------------------------------
      if (url.pathname === "/v1/sessions" && req.method === "GET") {
        const claims = verifyUserBearer(req);
        if (!claims) return writeJson(res, 401, { error: "unauthorized" }, corsHeaders);
        return writeJson(
          res,
          200,
          { sessions: sessionService.listSessionsForUser(claims.sub) },
          corsHeaders
        );
      }

      // ------------------------------------------------------------------
      // 4. CommandRouter REST API (with replay protection & tracking)
      // ------------------------------------------------------------------
      if (url.pathname === "/v1/commands" && req.method === "POST") {
        const claims = verifyUserBearer(req);
        if (!claims) return writeJson(res, 401, { error: "unauthorized" }, corsHeaders);
        const body = parseStrict(restCommandSchema, await readJsonBody(req));
        const allowedScopes = (body.scopes && body.scopes.length > 0 ? body.scopes : SUPPORTED_SCOPES).filter(
          (s): s is OAuthScope => (SUPPORTED_SCOPES as readonly string[]).includes(s)
        );
        const syntheticClaims: AccessTokenClaims = {
          jti: claims.jti,
          sub: claims.sub,
          cid: "orion_rest_api",
          cname: "Orion REST Client",
          gid: claims.jti,
          did: body.deviceId,
          scopes: allowedScopes,
          typ: "mcp_access",
          iat: claims.iat,
          exp: claims.exp,
        };
        const headerNonce = req.headers["x-orion-nonce"];
        const headerTs = req.headers["x-orion-timestamp"];
        const nonce = body.nonce ?? (typeof headerNonce === "string" ? headerNonce : undefined);
        const timestampMs =
          body.timestampMs ?? (typeof headerTs === "string" ? Number.parseInt(headerTs, 10) : undefined);

        const result = await router.execute(syntheticClaims, body.tool, body.args ?? {}, {
          commandId: body.commandId,
          nonce,
          timestampMs,
          ipHint: clientIp,
        });
        const status = result.ok
          ? 200
          : result.errorCode === "RATE_LIMITED"
            ? 429
            : result.errorCode === "DEVICE_OFFLINE"
              ? 503
              : result.errorCode === "COMMAND_TIMEOUT"
                ? 504
                  : result.errorCode === "PERMISSION_MISSING" ||
                      result.errorCode === "DEVICE_REVOKED" ||
                      result.errorCode === "AUTOMATION_DISABLED" ||
                      result.errorCode === "TOOL_REVOKED"
                    ? 403
                    : result.errorCode === "REPLAY_DETECTED" || result.errorCode === "TIMESTAMP_OUT_OF_WINDOW"
                      ? 409
                      : 400;
        return writeJson(res, status, result, corsHeaders);
      }

      if (url.pathname === "/v1/commands" && req.method === "GET") {
        const claims = verifyUserBearer(req);
        if (!claims) return writeJson(res, 401, { error: "unauthorized" }, corsHeaders);
        const deviceId = url.searchParams.get("deviceId") || undefined;
        const limit = Number.parseInt(url.searchParams.get("limit") || "50", 10);
        return writeJson(
          res,
          200,
          { commands: router.listRecentCommands(claims.sub, deviceId, Number.isFinite(limit) ? limit : 50) },
          corsHeaders
        );
      }

      const cmdMatch = url.pathname.match(/^\/v1\/commands\/([a-zA-Z0-9_-]+)$/);
      if (cmdMatch && req.method === "GET") {
        const claims = verifyUserBearer(req);
        if (!claims) return writeJson(res, 401, { error: "unauthorized" }, corsHeaders);
        const rec = router.getCommandStatus(claims.sub, cmdMatch[1]!);
        if (!rec) return writeJson(res, 404, { error: "COMMAND_NOT_FOUND" }, corsHeaders);
        return writeJson(res, 200, { command: rec }, corsHeaders);
      }

      // ------------------------------------------------------------------
      // 5. AuditService REST API (metadata-only security investigations)
      // ------------------------------------------------------------------
      if (url.pathname === "/v1/audit" && req.method === "GET") {
        const claims = verifyUserBearer(req);
        if (!claims) return writeJson(res, 401, { error: "unauthorized" }, corsHeaders);
        const deviceId = url.searchParams.get("deviceId") || undefined;
        const tool = url.searchParams.get("tool") || undefined;
        const category = (url.searchParams.get("category") || undefined) as AuditCategory | undefined;
        const decision = (url.searchParams.get("decision") || undefined) as AuditDecision | undefined;
        const okParam = url.searchParams.get("ok");
        const ok = okParam === "true" ? true : okParam === "false" ? false : undefined;
        const limit = Number.parseInt(url.searchParams.get("limit") || "50", 10);
        const events = auditService.query({
          userId: claims.sub,
          deviceId,
          tool,
          category,
          decision,
          ok,
          limit: Number.isFinite(limit) ? limit : 50,
        });
        return writeJson(res, 200, { events }, corsHeaders);
      }

      if (url.pathname === "/v1/audit/summary" && req.method === "GET") {
        const claims = verifyUserBearer(req);
        if (!claims) return writeJson(res, 401, { error: "unauthorized" }, corsHeaders);
        return writeJson(res, 200, auditService.summarizeSecurity(claims.sub), corsHeaders);
      }

      if ((url.pathname === "/v1/audit" || url.pathname === "/v1/data") && req.method === "DELETE") {
        const claims = verifyUserBearer(req);
        if (!claims) return writeJson(res, 401, { error: "unauthorized" }, corsHeaders);
        const deletedAuditEvents = auditService.deleteForUser(claims.sub);
        const deletedCommandRecords = router.deleteHistoryForUser(claims.sub);
        if (url.pathname === "/v1/data") {
          securityControls.deleteForUser(claims.sub);
        }
        return writeJson(
          res,
          200,
          {
            status: "deleted",
            deletedAuditEvents,
            deletedCommandRecords,
          },
          corsHeaders
        );
      }

      // ------------------------------------------------------------------
      // 5.5. Security Controls API (master switch, per-tool revocation, disconnect all)
      // ------------------------------------------------------------------
      if (url.pathname === "/v1/security/controls" && req.method === "GET") {
        const claims = verifyUserBearer(req);
        if (!claims) return writeJson(res, 401, { error: "unauthorized" }, corsHeaders);
        const controls = securityControls.getSnapshot(claims.sub);
        const activeSessions = mcpSessions.listSessionsForUser(claims.sub);
        return writeJson(
          res,
          200,
          {
            ...controls,
            activeMcpSessionsCount: activeSessions.length,
          },
          corsHeaders
        );
      }

      if (url.pathname === "/v1/security/master-switch" && req.method === "PUT") {
        const claims = verifyUserBearer(req);
        if (!claims) return writeJson(res, 401, { error: "unauthorized" }, corsHeaders);
        const body = parseStrict(masterSwitchSchema, await readJsonBody(req));
        const snapshot = securityControls.setMasterAutomationEnabled(claims.sub, body.enabled);
        let cancelledApprovals = 0;
        if (!body.enabled) {
          cancelledApprovals = approvals.revokeAllForUser(claims.sub);
        }
        auditService.recordSecurityEvent({
          userId: claims.sub,
          category: "security",
          event: body.enabled ? "security.master_switch_enabled" : "security.master_switch_disabled",
          ok: true,
          ipHint: clientIp,
          reason: body.enabled ? "Automation enabled" : `Automation disabled; cancelled ${cancelledApprovals} approval(s)`,
        });
        return writeJson(res, 200, { ...snapshot, cancelledApprovals }, corsHeaders);
      }

      if (url.pathname === "/v1/security/tool-permissions" && req.method === "PUT") {
        const claims = verifyUserBearer(req);
        if (!claims) return writeJson(res, 401, { error: "unauthorized" }, corsHeaders);
        const body = parseStrict(toolPermissionSchema, await readJsonBody(req));
        const snapshot = securityControls.setToolAllowed(claims.sub, body.tool, body.allowed);
        auditService.recordSecurityEvent({
          userId: claims.sub,
          category: "revocation",
          event: body.allowed ? "security.tool_permission_granted" : "security.tool_permission_revoked",
          ok: true,
          ipHint: clientIp,
          reason: body.tool,
        });
        return writeJson(res, 200, snapshot, corsHeaders);
      }

      if (url.pathname === "/v1/security/disconnect-all-clients" && req.method === "POST") {
        const claims = verifyUserBearer(req);
        if (!claims) return writeJson(res, 401, { error: "unauthorized" }, corsHeaders);
        const revokedGrants = oauth.revokeAllForUser(claims.sub);
        const closedMcpSessions = await mcpSessions.terminateForUser(claims.sub);
        const cancelledApprovals = approvals.revokeAllForUser(claims.sub);
        auditService.recordSecurityEvent({
          userId: claims.sub,
          category: "revocation",
          event: "security.all_clients_disconnected",
          ok: true,
          ipHint: clientIp,
          reason: `Revoked ${revokedGrants} grant(s), closed ${closedMcpSessions} MCP session(s), cancelled ${cancelledApprovals} approval(s)`,
        });
        return writeJson(
          res,
          200,
          { status: "disconnected", revokedGrants, closedMcpSessions, cancelledApprovals },
          corsHeaders
        );
      }

      // ------------------------------------------------------------------
      // 6. OAuth 2.1 Discovery, Registration, Token & Revocation
      // ------------------------------------------------------------------
      if (url.pathname === "/.well-known/oauth-protected-resource" && req.method === "GET") {
        return writeJson(res, 200, oauth.getProtectedResourceMetadata(), corsHeaders);
      }
      if (url.pathname === "/.well-known/oauth-authorization-server" && req.method === "GET") {
        return writeJson(res, 200, oauth.getAuthorizationServerMetadata(), corsHeaders);
      }

      if (url.pathname === "/oauth/register" && req.method === "POST") {
        const body = await readJsonBody(req);
        const client = oauth.registerClient({
          clientName: typeof body.client_name === "string" ? body.client_name : "",
          redirectUris: Array.isArray(body.redirect_uris) ? body.redirect_uris.map(String) : [],
        });
        return writeJson(
          res,
          201,
          {
            client_id: client.clientId,
            client_name: client.clientName,
            redirect_uris: client.redirectUris,
            token_endpoint_auth_method: "none",
          },
          corsHeaders
        );
      }

      if (url.pathname === "/oauth/token" && req.method === "POST") {
        const body = await readJsonBody(req);
        const grantType = String(body.grant_type || "");
        if (grantType === "authorization_code") {
          const tokens = oauth.exchangeAuthorizationCode({
            code: String(body.code || ""),
            clientId: String(body.client_id || ""),
            redirectUri: String(body.redirect_uri || ""),
            codeVerifier: String(body.code_verifier || ""),
          });
          return writeJson(res, 200, tokens, corsHeaders);
        }
        if (grantType === "refresh_token") {
          const tokens = oauth.rotateRefreshToken(String(body.refresh_token || ""));
          return writeJson(res, 200, tokens, corsHeaders);
        }
        return writeJson(res, 400, { error: "unsupported_grant_type" }, corsHeaders);
      }

      if (url.pathname === "/oauth/revoke" && req.method === "POST") {
        const body = await readJsonBody(req);
        const token = typeof body.token === "string" ? body.token : "";
        if (!token) return writeJson(res, 400, { error: "invalid_request" }, corsHeaders);
        oauth.revokeToken(token);
        authService.revokeToken(token);
        return writeJson(res, 200, { status: "revoked" }, corsHeaders);
      }

      // ------------------------------------------------------------------
      // 7. External AI Provider Compatibility Registry & Connection Management
      // ------------------------------------------------------------------
      if (url.pathname === "/v1/integrations/providers" && req.method === "GET") {
        const providers = PROVIDER_COMPATIBILITY_REGISTRY.map((p) => ({
          ...p,
          endpointConfig: buildEndpointConfiguration(config.publicBaseUrl, p.providerId),
        }));
        return writeJson(
          res,
          200,
          {
            server: "orion-android-mcp",
            version: "1.1.0",
            role: "mcp_device_capability_provider",
            supportedProtocolVersions: SUPPORTED_MCP_PROTOCOL_VERSIONS,
            providers,
          },
          corsHeaders
        );
      }

      if (url.pathname === "/v1/integrations/config" && req.method === "GET") {
        const rawProvider = url.searchParams.get("providerId") || undefined;
        const providerId = rawProvider && getProviderEntry(rawProvider) ? (rawProvider as ProviderId) : undefined;
        return writeJson(
          res,
          200,
          buildEndpointConfiguration(config.publicBaseUrl, providerId),
          corsHeaders
        );
      }

      if (url.pathname === "/v1/integrations/check-client" && req.method === "POST") {
        const body = parseStrict(checkClientSchema, await readJsonBody(req));
        const verdict = evaluateClientCompatibility(body);
        return writeJson(res, verdict.compatible ? 200 : 400, verdict, corsHeaders);
      }

      if (url.pathname === "/v1/integrations/sessions" && req.method === "GET") {
        const claims = verifyUserBearer(req);
        if (!claims) return writeJson(res, 401, { error: "AUTHENTICATION_FAILURE" }, corsHeaders);
        const deviceId = url.searchParams.get("deviceId") || undefined;
        const activeMcpSessions = mcpSessions.listSessionsForUser(claims.sub, deviceId);
        const grants = oauth
          .listGrantsForUser(claims.sub)
          .filter((g) => !deviceId || g.deviceId === deviceId);
        return writeJson(
          res,
          200,
          {
            activeSessions: activeMcpSessions,
            grants,
          },
          corsHeaders
        );
      }

      if (url.pathname === "/v1/integrations/authorize" && req.method === "POST") {
        const claims = verifyUserBearer(req);
        if (!claims) return writeJson(res, 401, { error: "AUTHENTICATION_FAILURE" }, corsHeaders);
        const body = parseStrict(authorizeClientSchema, await readJsonBody(req));
        const device = authService.getDeviceForUser(claims.sub, body.deviceId);
        if (!device) return writeJson(res, 404, { error: "DEVICE_NOT_FOUND" }, corsHeaders);
        if (device.status === "revoked") {
          return writeJson(res, 403, { error: "PERMISSION_DENIED", detail: "DEVICE_REVOKED" }, corsHeaders);
        }
        const client = oauth.registerClient({
          clientName: body.clientName,
          redirectUris: [body.redirectUri],
        });
        const pkceVerifier = `ver_${crypto.randomBytes(24).toString("base64url")}`;
        const pkceChallenge = crypto.createHash("sha256").update(pkceVerifier).digest("base64url");
        const code = oauth.issueAuthorizationCode({
          clientId: client.clientId,
          redirectUri: body.redirectUri,
          codeChallenge: pkceChallenge,
          codeChallengeMethod: "S256",
          userId: claims.sub,
          deviceId: body.deviceId,
          scopes: body.scopes,
        });
        const tokens = oauth.exchangeAuthorizationCode({
          code,
          clientId: client.clientId,
          redirectUri: body.redirectUri,
          codeVerifier: pkceVerifier,
        });
        auditService.recordSecurityEvent({
          userId: claims.sub,
          deviceId: body.deviceId,
          category: "auth",
          event: "integration.client_authorized",
          ok: true,
          ipHint: clientIp,
          reason: `Authorized ${client.clientName}`,
        });
        return writeJson(
          res,
          201,
          {
            client: {
              clientId: client.clientId,
              clientName: client.clientName,
              redirectUris: client.redirectUris,
            },
            ...tokens,
            endpointConfig: buildEndpointConfiguration(config.publicBaseUrl),
          },
          corsHeaders
        );
      }

      const sessionDeleteMatch = url.pathname.match(/^\/v1\/integrations\/sessions\/([a-zA-Z0-9_-]+)$/);
      if (sessionDeleteMatch && req.method === "DELETE") {
        const claims = verifyUserBearer(req);
        if (!claims) return writeJson(res, 401, { error: "AUTHENTICATION_FAILURE" }, corsHeaders);
        const outcome = await mcpSessions.terminateSessionForUser(claims.sub, sessionDeleteMatch[1]!);
        if (outcome === "not_found") return writeJson(res, 404, { error: "SESSION_NOT_FOUND" }, corsHeaders);
        if (outcome === "forbidden") return writeJson(res, 403, { error: "PERMISSION_DENIED" }, corsHeaders);
        auditService.recordSecurityEvent({
          userId: claims.sub,
          category: "revocation",
          event: "integration.session_terminated",
          ok: true,
          ipHint: clientIp,
          reason: sessionDeleteMatch[1]!,
        });
        return writeJson(res, 200, { status: "terminated", sessionId: sessionDeleteMatch[1]! }, corsHeaders);
      }

      const grantRevokeMatch = url.pathname.match(/^\/v1\/integrations\/grants\/([a-zA-Z0-9_-]+)\/revoke$/);
      if (grantRevokeMatch && req.method === "POST") {
        const claims = verifyUserBearer(req);
        if (!claims) return writeJson(res, 401, { error: "AUTHENTICATION_FAILURE" }, corsHeaders);
        const grantId = grantRevokeMatch[1]!;
        const revoked = oauth.revokeGrant(claims.sub, grantId);
        if (!revoked) return writeJson(res, 404, { error: "GRANT_NOT_FOUND" }, corsHeaders);
        const closedMcpSessions = await mcpSessions.terminateForGrant(claims.sub, grantId);
        auditService.recordSecurityEvent({
          userId: claims.sub,
          category: "revocation",
          event: "integration.grant_revoked",
          ok: true,
          ipHint: clientIp,
          reason: `Revoked ${grantId}, closed ${closedMcpSessions} session(s)`,
        });
        return writeJson(
          res,
          200,
          { status: "revoked", grantId, closedMcpSessions },
          corsHeaders
        );
      }

      // ------------------------------------------------------------------
      // 8. MCP Tool Catalogue (JSON Schema + Live Android Permissions) & Streamable HTTP
      // ------------------------------------------------------------------
      if (url.pathname === "/v1/mcp/tools" && req.method === "GET") {
        const deviceId = url.searchParams.get("deviceId") || undefined;
        const claims = verifyUserBearer(req);
        const ownedDevice =
          claims && deviceId ? authService.getDeviceForUser(claims.sub, deviceId) : null;
        const deviceOnline =
          claims && ownedDevice ? relay.isOnline(claims.sub, ownedDevice.deviceId) : false;
        const snapshot =
          claims && ownedDevice ? capabilityStore.getSnapshot(claims.sub, ownedDevice.deviceId) : null;
        const rawTools =
          claims && ownedDevice
            ? buildToolCatalogueWithPermissions({
                capabilityStore,
                online: deviceOnline,
                snapshot,
                grantedScopes: claims.scopes,
              })
            : buildToolCatalogueWithPermissions();
        const userControls = claims ? securityControls.getSnapshot(claims.sub) : null;
        const tools = userControls
          ? rawTools.map((t) => {
              if (!userControls.masterAutomationEnabled) {
                return { ...t, available: false, unavailableReason: "AUTOMATION_DISABLED" };
              }
              if (userControls.revokedTools.includes(t.name) || userControls.revokedTools.includes(t.androidEngineTool)) {
                return { ...t, available: false, unavailableReason: "TOOL_REVOKED" };
              }
              return t;
            })
          : rawTools;
        return writeJson(
          res,
          200,
          {
            server: "orion-android-mcp",
            version: "1.1.0",
            transport: "streamable-http",
            endpoint: "/mcp",
            supportedProtocolVersions: SUPPORTED_MCP_PROTOCOL_VERSIONS,
            deviceContext:
              claims && ownedDevice
                ? { deviceId: ownedDevice.deviceId, online: deviceOnline, hasPermissionSnapshot: Boolean(snapshot) }
                : null,
            permissionModel: ["read_only", "normal", "confirm_required", "blocked"],
            tools,
            blockedOperations: BLOCKED_OPERATIONS,
          },
          corsHeaders
        );
      }

      if (url.pathname === "/mcp") {
        const bearer = extractBearer(req);
        if (!bearer) {
          return writeJson(
            res,
            401,
            {
              error: "AUTHENTICATION_FAILURE",
              detail: "Missing Authorization: Bearer token.",
            },
            {
              ...corsHeaders,
              "WWW-Authenticate": `Bearer resource_metadata="${config.publicBaseUrl}/.well-known/oauth-protected-resource"`,
            }
          );
        }
        let claims: AccessTokenClaims;
        try {
          claims = oauth.verifyToken(bearer, "mcp_access");
        } catch (authErr) {
          const rawCode = authErr instanceof Error ? authErr.message : "INVALID_TOKEN";
          const normalized = normalizeIntegrationError(rawCode);
          return writeJson(
            res,
            401,
            { error: normalized.code, rawCode, message: normalized.message },
            {
              ...corsHeaders,
              "WWW-Authenticate": `Bearer error="invalid_token", resource_metadata="${config.publicBaseUrl}/.well-known/oauth-protected-resource"`,
            }
          );
        }
        const regDevice = authService.getDeviceForUser(claims.sub, claims.did);
        if (regDevice && regDevice.status === "revoked") {
          return writeJson(
            res,
            403,
            { error: "PERMISSION_DENIED", rawCode: "DEVICE_REVOKED" },
            corsHeaders
          );
        }

        // Apply CORS headers for MCP responses (including Mcp-Session-Id exposure)
        for (const [k, v] of Object.entries(corsHeaders)) {
          res.setHeader(k, v);
        }

        const rawSessionId = req.headers["mcp-session-id"];
        const sessionId = typeof rawSessionId === "string" && rawSessionId.trim().length > 0 ? rawSessionId.trim() : undefined;

        if (req.method === "DELETE") {
          if (!sessionId) return writeJson(res, 400, { error: "MISSING_SESSION_ID" }, corsHeaders);
          const lookup = mcpSessions.getAuthorized(sessionId, claims);
          if ("error" in lookup) {
            return writeJson(res, lookup.error === "forbidden" ? 403 : 404, { error: lookup.error }, corsHeaders);
          }
          await mcpSessions.terminate(sessionId);
          return writeJson(res, 200, { status: "session_terminated" }, corsHeaders);
        }

        if (sessionId) {
          const lookup = mcpSessions.getAuthorized(sessionId, claims);
          if ("error" in lookup) {
            return writeJson(res, lookup.error === "forbidden" ? 403 : 404, { error: lookup.error }, corsHeaders);
          }
          const body = req.method === "POST" ? await readJsonBody(req) : undefined;
          await lookup.session.transport.handleRequest(req, res, body);
          return;
        }

        if (req.method === "POST") {
          const body = await readJsonBody(req);
          if (!isInitializeRequest(body)) {
            return writeJson(
              res,
              400,
              {
                jsonrpc: "2.0",
                error: { code: -32000, message: "Bad Request: No valid Mcp-Session-Id header provided" },
                id: null,
              },
              corsHeaders
            );
          }

          // Reject explicitly unsupported MCP protocol versions cleanly
          const initParams = body.params as Record<string, unknown> | undefined;
          const requestedProtocolVersion =
            typeof initParams?.protocolVersion === "string"
              ? initParams.protocolVersion.trim()
              : undefined;
          if (requestedProtocolVersion) {
            const compat = evaluateClientCompatibility({
              clientName: claims.cname,
              protocolVersion: requestedProtocolVersion,
            });
            if (!compat.compatible) {
              return writeJson(
                res,
                400,
                {
                  jsonrpc: "2.0",
                  error: {
                    code: -32002,
                    message: compat.reason,
                    data: { error: "UNSUPPORTED_MCP_CLIENT", recommendedAction: compat.recommendedAction },
                  },
                  id: ((body as Record<string, unknown>).id as string | number | null) ?? null,
                },
                corsHeaders
              );
            }
          }

          const mcpServer = createScopedMcpServer(router, claims, {
            capabilityStore,
            isDeviceOnline: (uid, did) => relay.isOnline(uid, did),
          });
          const transport = new StreamableHTTPServerTransport({
            sessionIdGenerator: () => mcpSessions.generateSessionId(),
            onsessioninitialized: (initializedId) => {
              mcpSessions.register(initializedId, claims, transport, mcpServer);
            },
          });
          transport.onclose = () => {
            if (transport.sessionId) {
              void mcpSessions.terminate(transport.sessionId);
            }
          };
          await mcpServer.connect(transport);
          await transport.handleRequest(req, res, body);
          return;
        }

        return writeJson(
          res,
          400,
          { error: "MISSING_SESSION_ID" },
          corsHeaders
        );
      }

      // ------------------------------------------------------------------
      // 8. T2 Human Approval decision endpoint (authenticated by device token)
      // ------------------------------------------------------------------
      const approvalMatch = url.pathname.match(/^\/v1\/approvals\/([a-zA-Z0-9_-]+)\/decision$/);
      if (approvalMatch && req.method === "POST") {
        const bearer = extractBearer(req);
        if (!bearer) return writeJson(res, 401, { error: "unauthorized" }, corsHeaders);
        const claims = verifyDeviceBearer(bearer);
        const body = await readJsonBody(req);
        const decision = body.decision === "approve" ? "approve" : body.decision === "deny" ? "deny" : null;
        if (!decision) return writeJson(res, 400, { error: "invalid_decision" }, corsHeaders);
        const result = approvals.decide(claims.sub, approvalMatch[1]!, decision, claims.did);
        if (result.outcome === "expired") return writeJson(res, 410, { error: "APPROVAL_EXPIRED" }, corsHeaders);
        if (result.outcome === "not_found_or_already_decided") {
          return writeJson(res, 409, { error: "already_decided_or_not_found" }, corsHeaders);
        }
        if (result.outcome === "denied") {
          auditService.record({
            userId: claims.sub,
            deviceId: claims.did,
            clientName: result.action.clientName,
            tool: result.action.tool,
            tier: "T2",
            decision: "denied",
            ok: true,
            durationMs: 0,
            category: "command",
            commandId: result.action.commandId,
            ipHint: clientIp,
          });
          return writeJson(res, 200, { status: "denied" }, corsHeaders);
        }
        approvals.markExecuted(claims.sub, result.action.actionId);
        auditService.record({
          userId: claims.sub,
          deviceId: claims.did,
          clientName: result.action.clientName,
          tool: result.action.tool,
          tier: "T2",
          decision: "approved_executed",
          ok: true,
          durationMs: 0,
          category: "command",
          commandId: result.action.commandId,
          ipHint: clientIp,
        });
        return writeJson(res, 200, { status: "approved_executed", action_id: result.action.actionId }, corsHeaders);
      }

      return writeJson(res, 404, { error: "not_found" }, corsHeaders);
    } catch (err) {
      const msg = err instanceof Error ? err.message : "internal_error";
      const safeStatus = mapErrorStatus(msg);
      const isKnownClientError =
        msg.startsWith("VALIDATION_ERROR:") ||
        msg === "INVALID_JSON" ||
        msg === "PAYLOAD_TOO_LARGE" ||
        msg === "INVALID_EMAIL" ||
        msg === "WEAK_PASSWORD" ||
        msg === "USER_ALREADY_EXISTS" ||
        msg === "INVALID_CREDENTIALS" ||
        msg === "USER_NOT_FOUND" ||
        msg === "DEVICE_NOT_FOUND" ||
        msg === "DEVICE_REVOKED" ||
        msg === "INVALID_DEVICE_NAME" ||
        msg === "INVALID_SCOPES" ||
        msg === "INVALID_PAIRING_SESSION" ||
        msg === "PAIRING_EXPIRED" ||
        msg === "INVALID_PAIRING_CODE" ||
        msg === "INVALID_PAIRING_NONCE" ||
        msg === "REFRESH_TOKEN_REUSED" ||
        msg === "INVALID_REFRESH_TOKEN" ||
        msg === "INVALID_TOKEN" ||
        msg === "TOKEN_EXPIRED" ||
        msg === "TOKEN_REVOKED" ||
        msg === "invalid_grant" ||
        msg === "invalid_grant_reused" ||
        msg.startsWith("UNKNOWN_TOOL:") ||
        msg.startsWith("Disallowed redirect_uri:");
      const publicError = isKnownClientError ? msg : "internal_error";
      return writeJson(res, isKnownClientError ? safeStatus : 500, { error: publicError }, corsHeaders);
    }
  };

  // Support native TLS directly when TLS_CERT_PATH & TLS_KEY_PATH are provided;
  // otherwise run HTTP behind Cloud Run / reverse-proxy TLS termination.
  const server =
    config.tlsCertPath && config.tlsKeyPath
      ? https.createServer(
          {
            cert: fs.readFileSync(config.tlsCertPath),
            key: fs.readFileSync(config.tlsKeyPath),
          },
          requestHandler
        )
      : http.createServer(requestHandler);

  // Outbound Android WSS Device Relay (/v1/device/ws) with strict payload limit
  const wss = new WebSocketServer({
    server,
    path: "/v1/device/ws",
    maxPayload: MAX_WS_PAYLOAD_BYTES,
  });

  wss.on("connection", (socket, req) => {
    try {
      const authHeader = req.headers.authorization;
      const token = authHeader?.startsWith("Bearer ") ? authHeader.slice(7).trim() : null;
      if (!token) {
        socket.close(4001, "Missing device bearer token");
        return;
      }
      const claims = verifyDeviceBearer(token);
      const clientVersion =
        typeof req.headers["x-orion-client-version"] === "string"
          ? req.headers["x-orion-client-version"]
          : undefined;
      relay.attachDeviceSocket(claims.sub, claims.did, socket, clientVersion);
    } catch {
      socket.close(4001, "DEVICE_AUTH_FAILED");
    }
  });

  const beginShutdown = () => {
    shuttingDown = true;
  };

  const close = () => {
    shuttingDown = true;
    return new Promise<void>((resolve) => {
      void mcpSessions.terminateAll().finally(() => {
        relay.dispose();
        wss.close(() => {
          server.closeAllConnections?.();
          server.close(() => resolve());
        });
      });
    });
  };

  return {
    server,
    wss,
    config,
    storage,
    authService,
    oauth,
    sessionService,
    wsHub,
    relay,
    approvals,
    audit: auditStore,
    auditService,
    router,
    mcpSessions,
    capabilityStore,
    securityControls,
    metrics,
    beginShutdown,
    close,
  };
}

if (import.meta.url === `file://${process.argv[1]}`) {
  const { server, config, beginShutdown, close } = createOrionServer();
  server.listen(config.port, "0.0.0.0", () => {
    console.log(
      JSON.stringify({
        event: "orion_backend_started",
        port: config.port,
        publicBaseUrl: config.publicBaseUrl,
        tlsDirect: Boolean(config.tlsCertPath && config.tlsKeyPath),
      })
    );
  });
  let exiting = false;
  const shutdown = (signal: string) => {
    if (exiting) return;
    exiting = true;
    beginShutdown();
    console.log(JSON.stringify({ event: "orion_backend_draining", signal }));
    const forceTimer = setTimeout(() => process.exit(1), 10_000);
    forceTimer.unref();
    close().finally(() => {
      clearTimeout(forceTimer);
      process.exit(0);
    });
  };
  process.on("SIGTERM", () => shutdown("SIGTERM"));
  process.on("SIGINT", () => shutdown("SIGINT"));
}
