import crypto from "node:crypto";
import type http from "node:http";

export function sha256Base64Url(value: string): string {
  return crypto.createHash("sha256").update(value, "utf8").digest("base64url");
}

export function generateOpaqueId(prefix: string, byteLength = 12): string {
  return `${prefix}_${crypto.randomBytes(byteLength).toString("base64url")}`;
}

/**
 * Generates a readable 8-character pairing code from an unambiguous uppercase alphabet.
 */
export function generatePairingCode(): string {
  const alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
  const bytes = crypto.randomBytes(8);
  let out = "";
  for (let i = 0; i < 8; i += 1) {
    out += alphabet[bytes[i]! % alphabet.length];
  }
  return `${out.slice(0, 4)}-${out.slice(4)}`;
}

export function constantTimeEqualString(a: string, b: string): boolean {
  const bufA = Buffer.from(a, "utf8");
  const bufB = Buffer.from(b, "utf8");
  if (bufA.length !== bufB.length) return false;
  return crypto.timingSafeEqual(bufA, bufB);
}

export function hashPassword(password: string): string {
  const salt = crypto.randomBytes(16).toString("base64url");
  const derived = crypto.scryptSync(password, salt, 64).toString("base64url");
  return `scrypt$${salt}$${derived}`;
}

export function verifyPassword(password: string, storedHash: string): boolean {
  const parts = storedHash.split("$");
  if (parts.length !== 3 || parts[0] !== "scrypt") return false;
  const salt = parts[1]!;
  const expected = parts[2]!;
  const actual = crypto.scryptSync(password, salt, 64).toString("base64url");
  return constantTimeEqualString(actual, expected);
}

export function extractClientKey(req: http.IncomingMessage): string {
  const forwarded = req.headers["x-forwarded-for"];
  if (typeof forwarded === "string" && forwarded.trim().length > 0) {
    return forwarded.split(",")[0]!.trim().slice(0, 64);
  }
  return (req.socket.remoteAddress || "unknown").slice(0, 64);
}

export interface RateLimitDecision {
  allowed: boolean;
  remaining: number;
  retryAfterSec: number;
}

/**
 * Bounded sliding-window rate limiter safe against unbounded memory growth.
 */
export class SlidingWindowRateLimiter {
  private readonly buckets = new Map<string, number[]>();
  private readonly maxKeys: number;
  private readonly windowMs: number;

  constructor(options: { windowMs?: number; maxKeys?: number } = {}) {
    this.windowMs = options.windowMs ?? 60_000;
    this.maxKeys = options.maxKeys ?? 10_000;
  }

  check(key: string, limit: number, nowMs = Date.now()): RateLimitDecision {
    const cutoff = nowMs - this.windowMs;
    const existing = this.buckets.get(key);
    const active = existing ? existing.filter((t) => t > cutoff) : [];

    if (active.length >= limit) {
      const oldest = active[0] ?? nowMs;
      const retryAfterSec = Math.max(1, Math.ceil((oldest + this.windowMs - nowMs) / 1000));
      this.buckets.set(key, active);
      return { allowed: false, remaining: 0, retryAfterSec };
    }

    active.push(nowMs);
    this.buckets.set(key, active);
    if (this.buckets.size > this.maxKeys) {
      this.prune(cutoff);
    }
    return { allowed: true, remaining: Math.max(0, limit - active.length), retryAfterSec: 0 };
  }

  allow(key: string, limit: number, nowMs = Date.now()): boolean {
    return this.check(key, limit, nowMs).allowed;
  }

  private prune(cutoff: number): void {
    for (const [k, timestamps] of this.buckets.entries()) {
      const kept = timestamps.filter((t) => t > cutoff);
      if (kept.length === 0) {
        this.buckets.delete(k);
      } else {
        this.buckets.set(k, kept);
      }
    }
    if (this.buckets.size > this.maxKeys) {
      const excess = this.buckets.size - this.maxKeys;
      let removed = 0;
      for (const k of this.buckets.keys()) {
        this.buckets.delete(k);
        removed += 1;
        if (removed >= excess) break;
      }
    }
  }
}

export type ReplayCheckOutcome =
  | { ok: true }
  | { ok: false; code: "REPLAY_DETECTED" | "TIMESTAMP_OUT_OF_WINDOW" | "INVALID_NONCE" };

/**
 * Timestamp freshness + single-use nonce/idempotency-key replay guard.
 * Nonces are stored only as SHA-256 digests with bounded TTL cleanup.
 */
export class ReplayProtector {
  private readonly seen = new Map<string, number>();
  private readonly windowMs: number;
  private readonly maxEntries: number;

  constructor(options: { windowMs?: number; maxEntries?: number } = {}) {
    this.windowMs = options.windowMs ?? 60_000;
    this.maxEntries = options.maxEntries ?? 20_000;
  }

  validateAndConsume(
    scopeKey: string,
    nonce: string,
    timestampMs?: number,
    nowMs = Date.now()
  ): ReplayCheckOutcome {
    const cleanNonce = nonce.trim();
    if (cleanNonce.length < 8 || cleanNonce.length > 160) {
      return { ok: false, code: "INVALID_NONCE" };
    }
    if (typeof timestampMs === "number") {
      if (!Number.isFinite(timestampMs) || Math.abs(nowMs - timestampMs) > this.windowMs) {
        return { ok: false, code: "TIMESTAMP_OUT_OF_WINDOW" };
      }
    }

    const digest = sha256Base64Url(`${scopeKey}:${cleanNonce}`);
    const expiresAt = this.seen.get(digest);
    if (expiresAt !== undefined && expiresAt > nowMs) {
      return { ok: false, code: "REPLAY_DETECTED" };
    }

    this.seen.set(digest, nowMs + this.windowMs * 2);
    if (this.seen.size > this.maxEntries) {
      this.prune(nowMs);
    }
    return { ok: true };
  }

  private prune(nowMs: number): void {
    for (const [k, exp] of this.seen.entries()) {
      if (exp <= nowMs) this.seen.delete(k);
    }
    if (this.seen.size > this.maxEntries) {
      const excess = this.seen.size - this.maxEntries;
      let removed = 0;
      for (const k of this.seen.keys()) {
        this.seen.delete(k);
        removed += 1;
        if (removed >= excess) break;
      }
    }
  }
}
