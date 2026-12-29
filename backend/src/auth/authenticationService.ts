import crypto from "node:crypto";
import type { OAuthScope } from "../registry/toolRegistry.js";
import {
  constantTimeEqualString,
  generateOpaqueId,
  generatePairingCode,
  hashPassword,
  sha256Base64Url,
  verifyPassword,
} from "../security/guards.js";
import {
  InMemoryStorageAdapter,
  type OrionStorageAdapter,
  type StoredDeviceRecord,
  type StoredUserRecord,
} from "../storage/storeAdapter.js";
import { SUPPORTED_SCOPES } from "./oauth21.js";

export type OrionTokenType = "user_access" | "device_ws";

export interface VerifiedOrionToken {
  jti: string;
  iss: string;
  sub: string;
  did?: string;
  typ: OrionTokenType;
  scopes: string[];
  uep: number; // user revocation epoch
  dep?: number; // device revocation epoch
  iat: number;
  exp: number;
}

export interface PairingSessionPublic {
  pairingId: string;
  deviceId: string;
  pairingCode: string;
  challengeNonce: string;
  expiresAt: string;
  ttlSec: number;
}

interface PairingSessionInternal {
  pairingId: string;
  userId: string;
  deviceId: string;
  pairingCodeHash: string;
  challengeNonce: string;
  scopes: OAuthScope[];
  createdAt: number;
  expiresAt: number;
  consumedAt?: number;
}

interface DeviceRefreshRecord {
  userId: string;
  deviceId: string;
  scopes: OAuthScope[];
  currentHash: string;
  previousHashes: Set<string>;
  revoked: boolean;
  expiresAt: number;
}

/**
 * Core Service #1: AuthenticationService.
 *
 * Manages user registration/authentication (scrypt hashed passwords),
 * device registration & ownership enforcement, short-lived single-use pairing
 * sessions, short-lived HMAC-signed access tokens with immediate revocation
 * (per-token JTI, per-device epoch, and per-user epoch), and rotating device
 * refresh tokens with reuse detection.
 */
export class AuthenticationService {
  private readonly issuer: string;
  private readonly signingSecret: string;
  private readonly storage: OrionStorageAdapter;
  private readonly pairingTtlMs: number;
  private readonly userTokenTtlSec: number;
  private readonly deviceTokenTtlSec: number;

  private readonly pairingSessions = new Map<string, PairingSessionInternal>();
  private readonly revokedJtis = new Map<string, number>(); // jti -> expiresAtMs
  private readonly deviceRefreshes = new Map<string, DeviceRefreshRecord>(); // deviceKey -> record

  constructor(options: {
    issuer: string;
    signingSecret: string;
    storage?: OrionStorageAdapter;
    pairingTtlMs?: number;
    userTokenTtlSec?: number;
    deviceTokenTtlSec?: number;
  }) {
    this.issuer = options.issuer;
    this.signingSecret = options.signingSecret;
    this.storage = options.storage ?? new InMemoryStorageAdapter();
    this.pairingTtlMs = options.pairingTtlMs ?? 300_000;
    this.userTokenTtlSec = options.userTokenTtlSec ?? 900;
    this.deviceTokenTtlSec = options.deviceTokenTtlSec ?? 900;
  }

  private deviceKey(userId: string, deviceId: string): string {
    return `${userId}:${deviceId}`;
  }

  registerUser(input: { email: string; password: string; displayName?: string }) {
    const email = input.email.trim().toLowerCase();
    if (!email || !email.includes("@") || email.length > 254) {
      throw new Error("INVALID_EMAIL");
    }
    if (!input.password || input.password.length < 8 || input.password.length > 128) {
      throw new Error("WEAK_PASSWORD");
    }
    if (this.storage.getUserByEmail(email)) {
      throw new Error("USER_ALREADY_EXISTS");
    }
    const displayName = (input.displayName?.trim() || email.split("@")[0] || "Orion User").slice(0, 80);
    const user: StoredUserRecord = {
      userId: generateOpaqueId("usr", 12),
      email,
      displayName,
      passwordHash: hashPassword(input.password),
      createdAt: Date.now(),
      revocationEpoch: 0,
    };
    this.storage.saveUser(user);
    const token = this.issueUserToken(user);
    return {
      user: { userId: user.userId, email: user.email, displayName: user.displayName },
      ...token,
    };
  }

  authenticateUser(input: { email: string; password: string }) {
    const email = input.email.trim().toLowerCase();
    const user = this.storage.getUserByEmail(email);
    if (!user || !verifyPassword(input.password, user.passwordHash)) {
      throw new Error("INVALID_CREDENTIALS");
    }
    const token = this.issueUserToken(user);
    return {
      user: { userId: user.userId, email: user.email, displayName: user.displayName },
      ...token,
    };
  }

  getUserPublic(userId: string) {
    const user = this.storage.getUserById(userId);
    if (!user) return null;
    return { userId: user.userId, email: user.email, displayName: user.displayName };
  }

  registerDevice(
    userId: string,
    input: {
      deviceName: string;
      model?: string;
      androidVersion?: string;
      capabilities?: string[];
    }
  ): StoredDeviceRecord {
    const user = this.storage.getUserById(userId);
    if (!user) throw new Error("USER_NOT_FOUND");
    const cleanName = input.deviceName.trim().slice(0, 80);
    if (cleanName.length < 2) throw new Error("INVALID_DEVICE_NAME");

    const device: StoredDeviceRecord = {
      deviceId: generateOpaqueId("dev", 10),
      userId,
      deviceName: cleanName,
      platform: "android",
      model: input.model?.trim().slice(0, 80),
      androidVersion: input.androidVersion?.trim().slice(0, 32),
      capabilities: Array.isArray(input.capabilities)
        ? input.capabilities.map((c) => String(c).trim().slice(0, 64)).filter(Boolean).slice(0, 40)
        : [],
      status: "registered",
      revocationEpoch: 0,
      registeredAt: Date.now(),
    };
    this.storage.saveDevice(device);
    return device;
  }

  listDevicesForUser(userId: string): StoredDeviceRecord[] {
    return this.storage.listDevices(userId);
  }

  getDeviceForUser(userId: string, deviceId: string): StoredDeviceRecord | null {
    return this.storage.getDevice(userId, deviceId);
  }

  assertDeviceOwnership(userId: string, deviceId: string): StoredDeviceRecord {
    const device = this.storage.getDevice(userId, deviceId);
    if (!device) throw new Error("DEVICE_NOT_FOUND");
    if (device.status === "revoked") throw new Error("DEVICE_REVOKED");
    return device;
  }

  /**
   * Generates a short-lived, single-use authenticated pairing session.
   * Only the SHA-256 hash of the pairing code is retained in memory/storage.
   */
  createPairingSession(
    userId: string,
    input: { deviceId?: string; deviceName?: string; scopes?: string[] } = {}
  ): PairingSessionPublic {
    const user = this.storage.getUserById(userId);
    if (!user) throw new Error("USER_NOT_FOUND");

    let device: StoredDeviceRecord;
    if (input.deviceId) {
      device = this.assertDeviceOwnership(userId, input.deviceId);
    } else {
      device = this.registerDevice(userId, {
        deviceName: input.deviceName || "Android Device",
      });
    }

    const scopes = (input.scopes && input.scopes.length > 0 ? input.scopes : [...SUPPORTED_SCOPES]).filter(
      (s): s is OAuthScope => (SUPPORTED_SCOPES as readonly string[]).includes(s)
    );
    if (scopes.length === 0) throw new Error("INVALID_SCOPES");

    const now = Date.now();
    const pairingCode = generatePairingCode();
    const challengeNonce = crypto.randomBytes(24).toString("base64url");
    const pairingId = generateOpaqueId("pair", 10);
    const expiresAt = now + this.pairingTtlMs;

    this.pairingSessions.set(pairingId, {
      pairingId,
      userId,
      deviceId: device.deviceId,
      pairingCodeHash: sha256Base64Url(pairingCode.toUpperCase()),
      challengeNonce,
      scopes,
      createdAt: now,
      expiresAt,
    });

    return {
      pairingId,
      deviceId: device.deviceId,
      pairingCode,
      challengeNonce,
      expiresAt: new Date(expiresAt).toISOString(),
      ttlSec: Math.round(this.pairingTtlMs / 1000),
    };
  }

  /**
   * Consumes a single-use pairing session atomically from the Android app and
   * returns short-lived device WebSocket credentials + rotating refresh token.
   */
  completePairingSession(input: {
    pairingId: string;
    pairingCode: string;
    challengeNonce: string;
    model?: string;
    androidVersion?: string;
    capabilities?: string[];
  }) {
    const session = this.pairingSessions.get(input.pairingId);
    if (!session || session.consumedAt !== undefined) {
      throw new Error("INVALID_PAIRING_SESSION");
    }
    const now = Date.now();
    if (now > session.expiresAt) {
      this.pairingSessions.delete(input.pairingId);
      throw new Error("PAIRING_EXPIRED");
    }

    const providedCodeHash = sha256Base64Url(input.pairingCode.trim().toUpperCase());
    if (!constantTimeEqualString(providedCodeHash, session.pairingCodeHash)) {
      throw new Error("INVALID_PAIRING_CODE");
    }
    if (!constantTimeEqualString(input.challengeNonce.trim(), session.challengeNonce)) {
      throw new Error("INVALID_PAIRING_NONCE");
    }

    // Consume atomically before issuing tokens so replay fails immediately.
    session.consumedAt = now;
    this.pairingSessions.delete(input.pairingId);

    const device = this.storage.getDevice(session.userId, session.deviceId);
    if (!device || device.status === "revoked") {
      throw new Error("DEVICE_REVOKED");
    }

    const updatedDevice: StoredDeviceRecord = {
      ...device,
      model: input.model?.trim().slice(0, 80) || device.model,
      androidVersion: input.androidVersion?.trim().slice(0, 32) || device.androidVersion,
      capabilities: Array.isArray(input.capabilities)
        ? input.capabilities.map((c) => String(c).trim().slice(0, 64)).filter(Boolean).slice(0, 40)
        : device.capabilities,
      status: "paired",
      pairedAt: now,
    };
    this.storage.saveDevice(updatedDevice);

    const tokens = this.issueDeviceCredentials(updatedDevice, session.scopes);
    return {
      userId: updatedDevice.userId,
      device: updatedDevice,
      ...tokens,
    };
  }

  refreshDeviceToken(refreshToken: string) {
    const providedHash = sha256Base64Url(refreshToken.trim());
    for (const [key, rec] of this.deviceRefreshes.entries()) {
      if (rec.previousHashes.has(providedHash)) {
        // Reuse detected — revoke device credentials immediately.
        rec.revoked = true;
        this.revokeDevice(rec.userId, rec.deviceId);
        throw new Error("REFRESH_TOKEN_REUSED");
      }
      if (rec.currentHash === providedHash) {
        if (rec.revoked || Date.now() > rec.expiresAt) {
          throw new Error("INVALID_REFRESH_TOKEN");
        }
        const device = this.assertDeviceOwnership(rec.userId, rec.deviceId);
        rec.previousHashes.add(providedHash);
        const nextRefresh = generateOpaqueId("orion_drt", 28);
        rec.currentHash = sha256Base64Url(nextRefresh);
        rec.expiresAt = Date.now() + 30 * 24 * 60 * 60_000;
        this.deviceRefreshes.set(key, rec);

        const access = this.issueDeviceAccessToken(device, rec.scopes);
        return {
          token_type: "Bearer" as const,
          access_token: access.token,
          expires_in: access.expiresInSec,
          jti: access.jti,
          refresh_token: nextRefresh,
          scope: rec.scopes.join(" "),
        };
      }
    }
    throw new Error("INVALID_REFRESH_TOKEN");
  }

  revokeToken(token: string): boolean {
    const decoded = this.decodeAndVerifySignature(token);
    if (!decoded) return false;
    this.revokedJtis.set(decoded.jti, decoded.exp * 1000);
    this.pruneRevokedJtis();
    return true;
  }

  revokeTokenByJti(jti: string, ttlMs = 3600_000): void {
    this.revokedJtis.set(jti, Date.now() + ttlMs);
    this.pruneRevokedJtis();
  }

  isJtiRevoked(jti: string): boolean {
    const exp = this.revokedJtis.get(jti);
    if (exp === undefined) return false;
    if (exp <= Date.now()) {
      this.revokedJtis.delete(jti);
      return false;
    }
    return true;
  }

  /**
   * Immediately revokes a device and invalidates all active device access and refresh tokens.
   */
  revokeDevice(userId: string, deviceId: string): StoredDeviceRecord | null {
    const device = this.storage.getDevice(userId, deviceId);
    if (!device) return null;
    const updated: StoredDeviceRecord = {
      ...device,
      status: "revoked",
      revocationEpoch: device.revocationEpoch + 1,
      revokedAt: Date.now(),
    };
    this.storage.saveDevice(updated);
    const key = this.deviceKey(userId, deviceId);
    const refresh = this.deviceRefreshes.get(key);
    if (refresh) {
      refresh.revoked = true;
      this.deviceRefreshes.delete(key);
    }
    return updated;
  }

  /**
   * Immediately invalidates all user & device tokens for a user account.
   */
  revokeAllTokensForUser(userId: string): number {
    const user = this.storage.getUserById(userId);
    if (!user) return 0;
    this.storage.saveUser({ ...user, revocationEpoch: user.revocationEpoch + 1 });
    let devicesRevoked = 0;
    for (const d of this.storage.listDevices(userId)) {
      if (d.status !== "revoked") {
        this.revokeDevice(userId, d.deviceId);
        devicesRevoked += 1;
      }
    }
    return devicesRevoked;
  }

  verifyUserToken(token: string): VerifiedOrionToken {
    const claims = this.decodeAndVerifySignature(token);
    if (!claims || claims.typ !== "user_access") {
      throw new Error("INVALID_TOKEN");
    }
    const nowSec = Math.floor(Date.now() / 1000);
    if (claims.exp <= nowSec) throw new Error("TOKEN_EXPIRED");
    if (this.isJtiRevoked(claims.jti)) throw new Error("TOKEN_REVOKED");

    const user = this.storage.getUserById(claims.sub);
    if (!user || claims.uep !== user.revocationEpoch) {
      throw new Error("TOKEN_REVOKED");
    }
    return claims;
  }

  verifyDeviceToken(token: string): VerifiedOrionToken {
    const claims = this.decodeAndVerifySignature(token);
    if (!claims || claims.typ !== "device_ws" || !claims.did) {
      throw new Error("INVALID_TOKEN");
    }
    const nowSec = Math.floor(Date.now() / 1000);
    if (claims.exp <= nowSec) throw new Error("TOKEN_EXPIRED");
    if (this.isJtiRevoked(claims.jti)) throw new Error("TOKEN_REVOKED");

    const user = this.storage.getUserById(claims.sub);
    const device = this.storage.getDevice(claims.sub, claims.did);
    if (!user || !device || device.status === "revoked") {
      throw new Error("DEVICE_REVOKED");
    }
    if (claims.uep !== user.revocationEpoch || claims.dep !== device.revocationEpoch) {
      throw new Error("TOKEN_REVOKED");
    }
    return claims;
  }

  private issueUserToken(user: StoredUserRecord) {
    const nowSec = Math.floor(Date.now() / 1000);
    const jti = generateOpaqueId("jti", 12);
    const payload: VerifiedOrionToken = {
      jti,
      iss: this.issuer,
      sub: user.userId,
      typ: "user_access",
      scopes: [...SUPPORTED_SCOPES],
      uep: user.revocationEpoch,
      iat: nowSec,
      exp: nowSec + this.userTokenTtlSec,
    };
    return {
      token_type: "Bearer" as const,
      access_token: this.sign(payload),
      expires_in: this.userTokenTtlSec,
      jti,
    };
  }

  private issueDeviceCredentials(device: StoredDeviceRecord, scopes: OAuthScope[]) {
    const access = this.issueDeviceAccessToken(device, scopes);
    const refreshToken = generateOpaqueId("orion_drt", 28);
    this.deviceRefreshes.set(this.deviceKey(device.userId, device.deviceId), {
      userId: device.userId,
      deviceId: device.deviceId,
      scopes,
      currentHash: sha256Base64Url(refreshToken),
      previousHashes: new Set(),
      revoked: false,
      expiresAt: Date.now() + 30 * 24 * 60 * 60_000,
    });
    return {
      token_type: "Bearer" as const,
      access_token: access.token,
      expires_in: access.expiresInSec,
      jti: access.jti,
      refresh_token: refreshToken,
      scope: scopes.join(" "),
    };
  }

  private issueDeviceAccessToken(device: StoredDeviceRecord, scopes: OAuthScope[]) {
    const user = this.storage.getUserById(device.userId);
    const nowSec = Math.floor(Date.now() / 1000);
    const jti = generateOpaqueId("djti", 12);
    const payload: VerifiedOrionToken = {
      jti,
      iss: this.issuer,
      sub: device.userId,
      did: device.deviceId,
      typ: "device_ws",
      scopes: [...scopes],
      uep: user?.revocationEpoch ?? 0,
      dep: device.revocationEpoch,
      iat: nowSec,
      exp: nowSec + this.deviceTokenTtlSec,
    };
    return {
      token: this.sign(payload),
      expiresInSec: this.deviceTokenTtlSec,
      jti,
    };
  }

  private sign(payload: VerifiedOrionToken): string {
    const header = Buffer.from(JSON.stringify({ alg: "HS256", typ: "JWT" }), "utf8").toString("base64url");
    const body = Buffer.from(JSON.stringify(payload), "utf8").toString("base64url");
    const sig = crypto.createHmac("sha256", this.signingSecret).update(`${header}.${body}`).digest("base64url");
    return `${header}.${body}.${sig}`;
  }

  private decodeAndVerifySignature(token: string): VerifiedOrionToken | null {
    const parts = token.split(".");
    if (parts.length !== 3) return null;
    const [h, p, s] = parts;
    if (!h || !p || !s) return null;
    const expected = crypto.createHmac("sha256", this.signingSecret).update(`${h}.${p}`).digest("base64url");
    if (!constantTimeEqualString(s, expected)) return null;
    try {
      const parsed = JSON.parse(Buffer.from(p, "base64url").toString("utf8")) as VerifiedOrionToken;
      if (!parsed.jti || !parsed.sub || !parsed.typ || typeof parsed.exp !== "number") return null;
      return parsed;
    } catch {
      return null;
    }
  }

  private pruneRevokedJtis(): void {
    const now = Date.now();
    for (const [jti, exp] of this.revokedJtis.entries()) {
      if (exp <= now) this.revokedJtis.delete(jti);
    }
  }
}
