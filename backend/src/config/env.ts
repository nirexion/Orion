import crypto from "node:crypto";

export interface OrionBackendConfig {
  port: number;
  publicBaseUrl: string;
  firebaseProjectId: string;
  jwtSigningSecret: string;
  allowedCorsOrigins: string[];
  defaultCommandTimeoutMs: number;
  approvalTtlMs: number;
  pairingTtlMs: number;
  replayWindowMs: number;
  heartbeatTimeoutMs: number;
  userTokenTtlSec: number;
  deviceTokenTtlSec: number;
  rateLimitPerMin: number;
  authRateLimitPerMin: number;
  tlsCertPath: string;
  tlsKeyPath: string;
}

function clampInt(raw: string | undefined, fallback: number, min: number, max: number): number {
  const parsed = Number.parseInt(raw || String(fallback), 10);
  if (!Number.isFinite(parsed)) return fallback;
  return Math.min(Math.max(parsed, min), max);
}

export function loadConfig(env: NodeJS.ProcessEnv = process.env): OrionBackendConfig {
  const port = Number.parseInt(env.PORT || "8080", 10);
  if (!Number.isFinite(port) || port < 1 || port > 65535) {
    throw new Error(`Invalid PORT: ${env.PORT}`);
  }

  const publicBaseUrl = (env.PUBLIC_BASE_URL || "https://orion.nirexion.dev").replace(/\/+$/, "");
  const parsedBase = new URL(publicBaseUrl);
  if (parsedBase.protocol !== "https:" && parsedBase.hostname !== "127.0.0.1" && parsedBase.hostname !== "localhost") {
    throw new Error(`PUBLIC_BASE_URL must use https:// in production (got ${publicBaseUrl})`);
  }

  // Prefer Secret Manager injected value; fall back to ephemeral in-memory secret only for local dev/tests.
  const jwtSigningSecret = env.JWT_SIGNING_SECRET?.trim() || crypto.randomBytes(32).toString("base64url");
  const allowedCorsOrigins = (env.ALLOWED_CORS_ORIGINS || publicBaseUrl)
    .split(",")
    .map((s) => s.trim())
    .filter(Boolean);

  return {
    port,
    publicBaseUrl,
    firebaseProjectId: (env.FIREBASE_PROJECT_ID || "").trim(),
    jwtSigningSecret,
    allowedCorsOrigins,
    defaultCommandTimeoutMs: clampInt(env.DEFAULT_COMMAND_TIMEOUT_MS, 15_000, 1_000, 60_000),
    approvalTtlMs: clampInt(env.APPROVAL_TTL_MS, 120_000, 10_000, 600_000),
    pairingTtlMs: clampInt(env.PAIRING_TTL_MS, 300_000, 30_000, 600_000),
    replayWindowMs: clampInt(env.REPLAY_WINDOW_MS, 60_000, 5_000, 300_000),
    heartbeatTimeoutMs: clampInt(env.HEARTBEAT_TIMEOUT_MS, 90_000, 15_000, 300_000),
    userTokenTtlSec: clampInt(env.USER_TOKEN_TTL_SEC, 900, 60, 3600),
    deviceTokenTtlSec: clampInt(env.DEVICE_TOKEN_TTL_SEC, 900, 60, 3600),
    rateLimitPerMin: clampInt(env.RATE_LIMIT_PER_MIN, 60, 5, 600),
    authRateLimitPerMin: clampInt(env.AUTH_RATE_LIMIT_PER_MIN, 20, 5, 200),
    tlsCertPath: (env.TLS_CERT_PATH || "").trim(),
    tlsKeyPath: (env.TLS_KEY_PATH || "").trim(),
  };
}
