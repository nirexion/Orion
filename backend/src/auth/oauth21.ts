import crypto from "node:crypto";
import type { OAuthScope } from "../registry/toolRegistry.js";

export const SUPPORTED_SCOPES: readonly OAuthScope[] = [
  "device:read",
  "device:actions",
  "device:ui",
  "device:sensitive",
];

const TRUSTED_REDIRECT_HOSTS = new Set([
  "chatgpt.com",
  "chat.openai.com",
  "claude.ai",
  "gemini.google.com",
  "orion.nirexion.dev",
  "127.0.0.1",
  "localhost",
]);

export interface OAuthClientRecord {
  clientId: string;
  clientName: string;
  redirectUris: string[];
  createdAt: number;
}

export interface OAuthGrantRecord {
  grantId: string;
  userId: string;
  clientId: string;
  clientName: string;
  deviceId: string;
  scopes: OAuthScope[];
  refreshTokenHash: string;
  previousRefreshHashes: Set<string>;
  status: "active" | "revoked";
  createdAt: number;
  expiresAt: number;
  lastUsedAt: number;
  revokedAt?: number;
}

export interface AccessTokenClaims {
  jti?: string;
  sub: string;
  cid: string;
  cname: string;
  gid: string;
  did: string;
  scopes: OAuthScope[];
  typ: "mcp_access" | "device_ws";
  iat: number;
  exp: number;
}

interface AuthCodeRecord {
  codeHash: string;
  clientId: string;
  redirectUri: string;
  codeChallenge: string;
  userId: string;
  deviceId: string;
  scopes: OAuthScope[];
  expiresAt: number;
}

function sha256Base64Url(value: string): string {
  return crypto.createHash("sha256").update(value).digest("base64url");
}

function base64UrlJson(obj: unknown): string {
  return Buffer.from(JSON.stringify(obj), "utf8").toString("base64url");
}

export function isAllowedRedirectUri(rawUri: string): boolean {
  try {
    const u = new URL(rawUri);
    const isLoopback = u.protocol === "http:" && (u.hostname === "127.0.0.1" || u.hostname === "localhost");
    const isTrustedHttps =
      u.protocol === "https:" &&
      (TRUSTED_REDIRECT_HOSTS.has(u.hostname) ||
        u.hostname.endsWith(".openai.com") ||
        u.hostname.endsWith(".chatgpt.com") ||
        u.hostname.endsWith(".anthropic.com") ||
        u.hostname.endsWith(".google.com") ||
        u.hostname.endsWith(".nirexion.dev"));
    return isLoopback || isTrustedHttps;
  } catch {
    return false;
  }
}

export class OAuth21Service {
  private readonly secret: string;
  private readonly issuer: string;
  private readonly grantTtlMs: number;
  private readonly clients = new Map<string, OAuthClientRecord>();
  private readonly codes = new Map<string, AuthCodeRecord>();
  private readonly grants = new Map<string, OAuthGrantRecord>();
  private readonly revokedJtis = new Map<string, number>();

  constructor(options: { issuer: string; signingSecret: string; grantTtlMs?: number }) {
    this.issuer = options.issuer;
    this.secret = options.signingSecret;
    this.grantTtlMs = options.grantTtlMs ?? 30 * 24 * 60 * 60_000;
  }

  getProtectedResourceMetadata() {
    return {
      resource: `${this.issuer}/mcp`,
      authorization_servers: [this.issuer],
      bearer_methods_supported: ["header"],
      scopes_supported: [...SUPPORTED_SCOPES],
    };
  }

  getAuthorizationServerMetadata() {
    return {
      issuer: this.issuer,
      authorization_endpoint: `${this.issuer}/oauth/authorize`,
      token_endpoint: `${this.issuer}/oauth/token`,
      registration_endpoint: `${this.issuer}/oauth/register`,
      revocation_endpoint: `${this.issuer}/oauth/revoke`,
      response_types_supported: ["code"],
      grant_types_supported: ["authorization_code", "refresh_token"],
      code_challenge_methods_supported: ["S256"],
      token_endpoint_auth_methods_supported: ["none"],
      scopes_supported: [...SUPPORTED_SCOPES],
    };
  }

  registerClient(input: { clientName: string; redirectUris: string[] }): OAuthClientRecord {
    const cleanName = input.clientName.trim().slice(0, 80);
    if (!cleanName) throw new Error("client_name is required");
    if (!Array.isArray(input.redirectUris) || input.redirectUris.length === 0 || input.redirectUris.length > 5) {
      throw new Error("redirect_uris must contain 1..5 entries");
    }
    for (const uri of input.redirectUris) {
      if (!isAllowedRedirectUri(uri)) {
        throw new Error(`Disallowed redirect_uri: ${uri}`);
      }
    }
    const client: OAuthClientRecord = {
      clientId: `cli_${crypto.randomBytes(12).toString("hex")}`,
      clientName: cleanName,
      redirectUris: [...input.redirectUris],
      createdAt: Date.now(),
    };
    this.clients.set(client.clientId, client);
    return client;
  }

  issueAuthorizationCode(input: {
    clientId: string;
    redirectUri: string;
    codeChallenge: string;
    codeChallengeMethod: string;
    userId: string;
    deviceId: string;
    scopes: string[];
  }): string {
    if (input.codeChallengeMethod !== "S256") {
      throw new Error("Only PKCE S256 is supported");
    }
    const client = this.clients.get(input.clientId);
    if (!client || !client.redirectUris.includes(input.redirectUri)) {
      throw new Error("Invalid client_id or redirect_uri");
    }
    const filteredScopes = input.scopes.filter((s): s is OAuthScope =>
      (SUPPORTED_SCOPES as readonly string[]).includes(s)
    );
    if (filteredScopes.length === 0) {
      throw new Error("At least one valid scope is required");
    }
    const rawCode = `orion_code_${crypto.randomBytes(24).toString("base64url")}`;
    const codeHash = sha256Base64Url(rawCode);
    this.codes.set(codeHash, {
      codeHash,
      clientId: client.clientId,
      redirectUri: input.redirectUri,
      codeChallenge: input.codeChallenge,
      userId: input.userId,
      deviceId: input.deviceId,
      scopes: filteredScopes,
      expiresAt: Date.now() + 60_000,
    });
    return rawCode;
  }

  exchangeAuthorizationCode(input: {
    code: string;
    clientId: string;
    redirectUri: string;
    codeVerifier: string;
  }) {
    const codeHash = sha256Base64Url(input.code);
    const rec = this.codes.get(codeHash);
    if (!rec) throw new Error("invalid_grant");
    this.codes.delete(codeHash); // Single-use enforcement

    if (Date.now() > rec.expiresAt) throw new Error("invalid_grant");
    if (rec.clientId !== input.clientId || rec.redirectUri !== input.redirectUri) throw new Error("invalid_grant");

    const computedChallenge = sha256Base64Url(input.codeVerifier);
    const expected = Buffer.from(rec.codeChallenge, "utf8");
    const actual = Buffer.from(computedChallenge, "utf8");
    if (expected.length !== actual.length || !crypto.timingSafeEqual(expected, actual)) {
      throw new Error("invalid_grant");
    }

    const client = this.clients.get(rec.clientId);
    const refreshToken = `orion_rt_${crypto.randomBytes(28).toString("base64url")}`;
    const grant: OAuthGrantRecord = {
      grantId: `grt_${crypto.randomBytes(12).toString("hex")}`,
      userId: rec.userId,
      clientId: rec.clientId,
      clientName: client?.clientName || rec.clientId,
      deviceId: rec.deviceId,
      scopes: rec.scopes,
      refreshTokenHash: sha256Base64Url(refreshToken),
      previousRefreshHashes: new Set(),
      status: "active",
      createdAt: Date.now(),
      expiresAt: Date.now() + this.grantTtlMs,
      lastUsedAt: Date.now(),
    };
    this.grants.set(grant.grantId, grant);

    return {
      token_type: "Bearer",
      access_token: this.signToken({
        sub: grant.userId,
        cid: grant.clientId,
        cname: grant.clientName,
        gid: grant.grantId,
        did: grant.deviceId,
        scopes: grant.scopes,
        typ: "mcp_access",
        ttlSec: 900,
      }),
      expires_in: 900,
      refresh_token: refreshToken,
      scope: grant.scopes.join(" "),
    };
  }

  rotateRefreshToken(refreshToken: string) {
    const hash = sha256Base64Url(refreshToken);
    for (const grant of this.grants.values()) {
      if (grant.previousRefreshHashes.has(hash)) {
        // Reuse detection: revoke entire token family immediately
        grant.status = "revoked";
        grant.revokedAt = Date.now();
        throw new Error("invalid_grant_reused");
      }
      if (grant.refreshTokenHash === hash) {
        if (grant.status !== "active" || Date.now() > grant.expiresAt) {
          grant.status = "revoked";
          grant.revokedAt = grant.revokedAt ?? Date.now();
          throw new Error("invalid_grant");
        }
        grant.previousRefreshHashes.add(hash);
        const nextRefresh = `orion_rt_${crypto.randomBytes(28).toString("base64url")}`;
        grant.refreshTokenHash = sha256Base64Url(nextRefresh);
        grant.lastUsedAt = Date.now();
        return {
          token_type: "Bearer",
          access_token: this.signToken({
            sub: grant.userId,
            cid: grant.clientId,
            cname: grant.clientName,
            gid: grant.grantId,
            did: grant.deviceId,
            scopes: grant.scopes,
            typ: "mcp_access",
            ttlSec: 900,
          }),
          expires_in: 900,
          refresh_token: nextRefresh,
          scope: grant.scopes.join(" "),
        };
      }
    }
    throw new Error("invalid_grant");
  }

  issueDeviceWsToken(userId: string, deviceId: string, ttlSec = 900): string {
    return this.signToken({
      sub: userId,
      cid: "android_device",
      cname: "Orion Android",
      gid: `dev_${deviceId}`,
      did: deviceId,
      scopes: [...SUPPORTED_SCOPES],
      typ: "device_ws",
      ttlSec,
    });
  }

  revokeToken(rawToken: string): boolean {
    const parts = rawToken.split(".");
    if (parts.length === 3) {
      const [headerB64, payloadB64, sigB64] = parts;
      if (!headerB64 || !payloadB64 || !sigB64) return false;
      const expectedSig = crypto
        .createHmac("sha256", this.secret)
        .update(`${headerB64}.${payloadB64}`)
        .digest("base64url");
      const a = Buffer.from(sigB64, "utf8");
      const b = Buffer.from(expectedSig, "utf8");
      if (a.length !== b.length || !crypto.timingSafeEqual(a, b)) {
        return false;
      }
      try {
        const claims = JSON.parse(Buffer.from(payloadB64, "base64url").toString("utf8")) as AccessTokenClaims;
        if (claims.jti && typeof claims.exp === "number" && Number.isFinite(claims.exp)) {
          this.revokedJtis.set(claims.jti, claims.exp * 1000);
          return true;
        }
      } catch {
        return false;
      }
      return false;
    }
    const hash = sha256Base64Url(rawToken);
    for (const grant of this.grants.values()) {
      if (grant.refreshTokenHash === hash) {
        grant.status = "revoked";
        grant.revokedAt = Date.now();
        return true;
      }
    }
    return false;
  }

  revokeGrant(userId: string, grantId: string): boolean {
    const grant = this.grants.get(grantId);
    if (!grant || grant.userId !== userId) return false;
    grant.status = "revoked";
    grant.revokedAt = Date.now();
    return true;
  }

  revokeAllForUser(userId: string, deviceId?: string): number {
    let count = 0;
    for (const grant of this.grants.values()) {
      if (grant.userId === userId && (!deviceId || grant.deviceId === deviceId) && grant.status === "active") {
        grant.status = "revoked";
        grant.revokedAt = Date.now();
        count += 1;
      }
    }
    return count;
  }

  listGrantsForUser(userId: string) {
    return [...this.grants.values()]
      .filter((g) => g.userId === userId)
      .map((g) => ({
        grantId: g.grantId,
        clientId: g.clientId,
        clientName: g.clientName,
        deviceId: g.deviceId,
        scopes: g.scopes,
        status: g.status,
        createdAt: new Date(g.createdAt).toISOString(),
        lastUsedAt: new Date(g.lastUsedAt).toISOString(),
        revokedAt: g.revokedAt ? new Date(g.revokedAt).toISOString() : undefined,
      }));
  }

  verifyToken(token: string, expectedType: "mcp_access" | "device_ws"): AccessTokenClaims {
    const parts = token.split(".");
    if (parts.length !== 3) throw new Error("INVALID_TOKEN");
    const [headerB64, payloadB64, sigB64] = parts;
    if (!headerB64 || !payloadB64 || !sigB64) throw new Error("INVALID_TOKEN");

    const data = `${headerB64}.${payloadB64}`;
    const expectedSig = crypto.createHmac("sha256", this.secret).update(data).digest("base64url");
    const a = Buffer.from(sigB64, "utf8");
    const b = Buffer.from(expectedSig, "utf8");
    if (a.length !== b.length || !crypto.timingSafeEqual(a, b)) {
      throw new Error("INVALID_TOKEN_SIGNATURE");
    }

    let claims: AccessTokenClaims;
    try {
      claims = JSON.parse(Buffer.from(payloadB64, "base64url").toString("utf8")) as AccessTokenClaims;
    } catch {
      throw new Error("INVALID_TOKEN");
    }
    if (
      !claims ||
      typeof claims !== "object" ||
      typeof claims.sub !== "string" ||
      typeof claims.gid !== "string" ||
      typeof claims.did !== "string" ||
      typeof claims.exp !== "number" ||
      !Number.isFinite(claims.exp) ||
      !Array.isArray(claims.scopes)
    ) {
      throw new Error("INVALID_TOKEN");
    }
    const nowSec = Math.floor(Date.now() / 1000);
    if (claims.typ !== expectedType || claims.exp <= nowSec) {
      throw new Error("TOKEN_EXPIRED_OR_WRONG_TYPE");
    }
    if (claims.jti && this.revokedJtis.has(claims.jti)) {
      const exp = this.revokedJtis.get(claims.jti)!;
      if (exp > Date.now()) throw new Error("TOKEN_REVOKED");
      this.revokedJtis.delete(claims.jti);
    }
    if (expectedType === "mcp_access") {
      const grant = this.grants.get(claims.gid);
      if (!grant || grant.status !== "active" || Date.now() > grant.expiresAt) {
        if (grant && grant.status === "active" && Date.now() > grant.expiresAt) {
          grant.status = "revoked";
          grant.revokedAt = Date.now();
        }
        throw new Error("TOKEN_REVOKED");
      }
      grant.lastUsedAt = Date.now();
    }
    return claims;
  }

  private signToken(input: {
    sub: string;
    cid: string;
    cname: string;
    gid: string;
    did: string;
    scopes: OAuthScope[];
    typ: "mcp_access" | "device_ws";
    ttlSec: number;
  }): string {
    const nowSec = Math.floor(Date.now() / 1000);
    const header = base64UrlJson({ alg: "HS256", typ: "JWT" });
    const payload = base64UrlJson({
      jti: `jti_${crypto.randomBytes(10).toString("hex")}`,
      iss: this.issuer,
      sub: input.sub,
      cid: input.cid,
      cname: input.cname,
      gid: input.gid,
      did: input.did,
      scopes: input.scopes,
      typ: input.typ,
      iat: nowSec,
      exp: nowSec + input.ttlSec,
    });
    const sig = crypto.createHmac("sha256", this.secret).update(`${header}.${payload}`).digest("base64url");
    return `${header}.${payload}.${sig}`;
  }
}
