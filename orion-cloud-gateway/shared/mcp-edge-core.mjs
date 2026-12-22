/**
 * ORION Web Cloud Core — MCP 2025-06-18 + OAuth 2.1 (PKCE S256) + RFC 7591 Dynamic Client Registration.
 *
 * Runtime-agnostic Web Standards module (runs natively on both Cloudflare Workers and Node.js 22+).
 * - Handles /.well-known/oauth-protected-resource (RFC 9728)
 * - Handles /.well-known/oauth-authorization-server (RFC 8414)
 * - Handles /oauth/register (RFC 7591) & /api/mcp/clients management
 * - Handles /oauth/authorize (with CSRF nonce + ORION secret/pairing verification) & /oauth/token (PKCE S256)
 * - Handles /mcp (JSON-RPC 2.0 Streamable HTTP) natively when Android phone is offline,
 *   while exposing live bridge status & queued objectives.
 */

export const MCP_PROTOCOL_VERSION = "2025-06-18";
export const SERVER_VERSION = "2.3.0";
export const MAX_REGISTERED_CLIENTS = 100;
const AUTH_CODE_TTL_MS = 5 * 60_000;
const CONSENT_TTL_MS = 10 * 60_000;
const ACCESS_TOKEN_TTL_MS = 60 * 60_000;
const REFRESH_TOKEN_TTL_MS = 24 * 60 * 60_000;

export function isEdgeManagedApiRoute(pathname) {
  return (
    pathname === "/api/mcp/clients" ||
    pathname.startsWith("/api/mcp/clients/") ||
    pathname === "/api/bridge/status" ||
    pathname === "/api/bridge/objectives" ||
    pathname.startsWith("/api/bridge/objectives/")
  );
}

export const CLOUD_MCP_TOOLS = [
  {
    name: "search",
    description: "Search ORION cloud workspace, registered MCP clients, and queued Android bridge tasks.",
    inputSchema: {
      type: "object",
      properties: { query: { type: "string", description: "Search query string" } },
      required: ["query"],
    },
  },
  {
    name: "fetch",
    description: "Fetch a specific ORION record by ID (status, clients, or queued task ID).",
    inputSchema: {
      type: "object",
      properties: { id: { type: "string", description: "Document ID returned by search" } },
      required: ["id"],
    },
  },
  {
    name: "get_orion_status",
    description: "Get live ORION Web Cloud Gateway and Android bridge connection status.",
    inputSchema: { type: "object", properties: {} },
  },
  {
    name: "list_registered_clients",
    description: "List MCP clients registered with this ORION server via RFC 7591 or the Web Portal.",
    inputSchema: { type: "object", properties: {} },
  },
  {
    name: "queue_android_objective",
    description: "Queue an objective for the ORION Android agent to execute once the phone bridge is online.",
    inputSchema: {
      type: "object",
      properties: {
        objective: { type: "string", description: "Natural language task for ORION Android" },
      },
      required: ["objective"],
    },
  },
];

export const ALLOWED_REDIRECT_HOSTS = new Set([
  "claude.ai",
  "claude.com",
  "www.claude.ai",
  "www.claude.com",
  "chatgpt.com",
  "chat.openai.com",
  "platform.openai.com",
  "gemini.google.com",
  "aistudio.google.com",
  "cursor.sh",
  "vscode.dev",
  "localhost",
  "127.0.0.1",
]);

export function constantTimeEqual(a, b) {
  if (typeof a !== "string" || typeof b !== "string") return false;
  const enc = new TextEncoder();
  const ba = enc.encode(a);
  const bb = enc.encode(b);
  if (ba.length !== bb.length) return false;
  let diff = 0;
  for (let i = 0; i < ba.length; i++) {
    diff |= ba[i] ^ bb[i];
  }
  return diff === 0;
}

export function escapeHtml(raw) {
  return String(raw ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;");
}

export function randomToken(prefix = "orion_", byteLen = 24) {
  const bytes = new Uint8Array(byteLen);
  crypto.getRandomValues(bytes);
  const b64 = bytesToBase64Url(bytes);
  return `${prefix}${b64}`;
}

export function bytesToBase64Url(bytes) {
  let bin = "";
  for (let i = 0; i < bytes.length; i++) {
    bin += String.fromCharCode(bytes[i]);
  }
  return btoa(bin).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

export async function sha256Base64Url(input) {
  const data = new TextEncoder().encode(String(input ?? ""));
  const digest = await crypto.subtle.digest("SHA-256", data);
  return bytesToBase64Url(new Uint8Array(digest));
}

export async function verifyPkceS256(codeVerifier, expectedChallenge) {
  if (typeof codeVerifier !== "string" || typeof expectedChallenge !== "string") return false;
  if (codeVerifier.length < 43 || codeVerifier.length > 128) return false;
  const computed = await sha256Base64Url(codeVerifier);
  return constantTimeEqual(computed, expectedChallenge);
}

export function isValidRedirectUri(rawUri, allowAnyHttps = false) {
  if (typeof rawUri !== "string" || rawUri.length > 512) return false;
  let parsed;
  try {
    parsed = new URL(rawUri.trim());
  } catch {
    return false;
  }
  const proto = parsed.protocol.toLowerCase();
  const host = parsed.hostname.toLowerCase();
  if (!host) return false;
  if (host === "localhost" || host === "127.0.0.1") {
    return proto === "http:" || proto === "https:";
  }
  if (proto !== "https:") return false;
  if (allowAnyHttps) {
    // Reject private/link-local literal IPs even when custom https redirect is entered in UI
    if (/^(10\.|127\.|169\.254\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.|0\.)/.test(host)) return false;
    return host.includes(".");
  }
  return ALLOWED_REDIRECT_HOSTS.has(host);
}

export function corsHeaders(originHeader) {
  const allowOrigin = originHeader && /^https?:\/\//.test(originHeader) ? originHeader : "*";
  return {
    "Access-Control-Allow-Origin": allowOrigin,
    "Access-Control-Allow-Methods": "GET, POST, DELETE, OPTIONS",
    "Access-Control-Allow-Headers": "Authorization, Content-Type, Accept, Mcp-Session-Id, Mcp-Protocol-Version, X-Orion-Bridge-Secret",
    "Access-Control-Expose-Headers": "Mcp-Session-Id, WWW-Authenticate",
    "Vary": "Origin",
  };
}

export function jsonResponse(payload, status = 200, extraHeaders = {}) {
  return {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      "X-Content-Type-Options": "nosniff",
      ...extraHeaders,
    },
    body: JSON.stringify(payload),
  };
}

export function htmlResponse(html, status = 200, extraHeaders = {}) {
  return {
    status,
    headers: {
      "Content-Type": "text/html; charset=utf-8",
      "Content-Security-Policy":
        "default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; connect-src 'self'; frame-ancestors 'none'; base-uri 'self'; form-action 'self'",
      "X-Content-Type-Options": "nosniff",
      "Referrer-Policy": "no-referrer",
      "Cache-Control": "no-store",
      ...extraHeaders,
    },
    body: html,
  };
}

/**
 * Stateful store adapter:
 * - In Cloudflare Durable Objects, pass `{ load: () => state.storage.get("orion_state"), save: (s) => state.storage.put("orion_state", s) }`
 * - In Node.js, pass default in-memory store (or file-backed adapter).
 */
export class OrionEdgeMcpCore {
  constructor(storageAdapter = null) {
    this.storageAdapter = storageAdapter;
    this.loaded = false;
    this.state = {
      clients: [],
      tokens: [],
      authCodes: [],
      consents: [],
      queuedObjectives: [],
    };
  }

  async ensureLoaded() {
    if (this.loaded) return;
    if (this.storageAdapter && typeof this.storageAdapter.load === "function") {
      try {
        const persisted = await this.storageAdapter.load();
        if (persisted && typeof persisted === "object") {
          this.state = {
            clients: Array.isArray(persisted.clients) ? persisted.clients : [],
            tokens: Array.isArray(persisted.tokens) ? persisted.tokens : [],
            authCodes: Array.isArray(persisted.authCodes) ? persisted.authCodes : [],
            consents: Array.isArray(persisted.consents) ? persisted.consents : [],
            queuedObjectives: Array.isArray(persisted.queuedObjectives) ? persisted.queuedObjectives : [],
          };
        }
      } catch {
        // Keep clean default state if storage read fails
      }
    }
    this.loaded = true;
  }

  async persist() {
    const now = Date.now();
    this.state.authCodes = this.state.authCodes.filter((c) => c.expiresAt > now).slice(-50);
    this.state.consents = this.state.consents.filter((c) => c.expiresAt > now).slice(-50);
    this.state.tokens = this.state.tokens.filter((t) => t.refreshExpiresAt > now).slice(-100);
    this.state.clients = this.state.clients.slice(-MAX_REGISTERED_CLIENTS);
    this.state.queuedObjectives = this.state.queuedObjectives.slice(-50);

    if (this.storageAdapter && typeof this.storageAdapter.save === "function") {
      await this.storageAdapter.save(this.state);
    }
  }

  getBridgeSecret(envSecret) {
    return String(envSecret || "").trim();
  }

  isAdminAuthorized(headers, configuredSecret) {
    if (!configuredSecret) return true;
    const headerSecret = String(headers["x-orion-bridge-secret"] || "").trim();
    if (headerSecret && constantTimeEqual(headerSecret, configuredSecret)) return true;
    const auth = String(headers["authorization"] || "").trim();
    if (auth.toLowerCase().startsWith("bearer ")) {
      const token = auth.slice(7).trim();
      if (constantTimeEqual(token, configuredSecret)) return true;
    }
    return false;
  }

  isBearerAuthorized(headers, configuredSecret) {
    if (this.isAdminAuthorized(headers, configuredSecret)) return { ok: true, subject: "orion-owner" };
    const auth = String(headers["authorization"] || "").trim();
    if (!auth.toLowerCase().startsWith("bearer ")) return { ok: false };
    const token = auth.slice(7).trim();
    const now = Date.now();
    const match = this.state.tokens.find((t) => t.expiresAt > now && constantTimeEqual(t.accessToken, token));
    if (match) {
      return { ok: true, subject: match.clientId, scope: match.scope };
    }
    return { ok: false };
  }

  buildProtectedResourceMetadata(origin) {
    return {
      resource: `${origin}/mcp`,
      authorization_servers: [origin],
      bearer_methods_supported: ["header"],
      scopes_supported: ["mcp:tools", "mcp:read", "mcp:write", "orion:android"],
      resource_documentation: `${origin}/`,
    };
  }

  buildAuthServerMetadata(origin) {
    return {
      issuer: origin,
      authorization_endpoint: `${origin}/oauth/authorize`,
      token_endpoint: `${origin}/oauth/token`,
      registration_endpoint: `${origin}/oauth/register`,
      response_types_supported: ["code"],
      grant_types_supported: ["authorization_code", "refresh_token"],
      code_challenge_methods_supported: ["S256"],
      token_endpoint_auth_methods_supported: ["none", "client_secret_post"],
      scopes_supported: ["mcp:tools", "mcp:read", "mcp:write", "orion:android"],
      service_documentation: `${origin}/`,
    };
  }

  /**
   * Handles Web App API, OAuth 2.1, RFC 7591 Registration, Discovery, and standalone Cloud MCP.
   * Returns `{ status, headers, body }` or `null` if the route is not handled here.
   */
  async handleRequest({ method, pathname, query, headers, body, origin, configuredSecret, deviceConnected, deviceInfo }) {
    await this.ensureLoaded();
    const upperMethod = String(method || "GET").toUpperCase();
    const cors = corsHeaders(headers["origin"]);

    if (upperMethod === "OPTIONS") {
      return { status: 204, headers: cors, body: "" };
    }

    // 1. OAuth 2.1 Discovery Metadata (RFC 9728 & RFC 8414)
    if (
      upperMethod === "GET" &&
      (pathname === "/.well-known/oauth-protected-resource" ||
        pathname === "/.well-known/oauth-protected-resource/mcp")
    ) {
      return jsonResponse(this.buildProtectedResourceMetadata(origin), 200, cors);
    }

    if (
      upperMethod === "GET" &&
      (pathname === "/.well-known/oauth-authorization-server" ||
        pathname === "/.well-known/openid-configuration")
    ) {
      return jsonResponse(this.buildAuthServerMetadata(origin), 200, cors);
    }

    // 2. Public Health & Status JSON
    if (upperMethod === "GET" && pathname === "/health") {
      return jsonResponse(
        {
          status: "online",
          mode: deviceConnected ? "android_bridge_live" : "web_cloud_standalone",
          server: "orion-web-mcp-gateway",
          version: SERVER_VERSION,
          protocolVersion: MCP_PROTOCOL_VERSION,
          deviceConnected: Boolean(deviceConnected),
          deviceSlug: deviceInfo?.deviceSlug || "orion",
          connectedAt: deviceInfo?.connectedAt || null,
          registeredClientsCount: this.state.clients.length,
          authProtected: Boolean(configuredSecret),
          endpoints: {
            website: `${origin}/`,
            mcp: `${origin}/mcp`,
            bridgeStatus: `${origin}/api/bridge/status`,
            bridgeTools: `${origin}/api/bridge/tools`,
            bridgeToolCall: `${origin}/api/bridge/tools/call`,
            bridgeObjectives: `${origin}/api/bridge/objectives`,
            bridgeWebSocket: `${origin.replace(/^http/, "ws")}/bridge/connect`,
            oauthProtectedResource: `${origin}/.well-known/oauth-protected-resource`,
            oauthAuthorizationServer: `${origin}/.well-known/oauth-authorization-server`,
            dynamicClientRegistration: `${origin}/oauth/register`,
          },
        },
        200,
        cors
      );
    }

    // 2b. Website Bridge Status & Device Objectives Queue API (used by AI clients, Web UI, and Android Bridge)
    if (upperMethod === "GET" && pathname === "/api/bridge/status") {
      const queuedCount = this.state.queuedObjectives.filter((t) => t.status === "queued_for_android").length;
      const inProgressCount = this.state.queuedObjectives.filter((t) => t.status === "in_progress").length;
      return jsonResponse(
        {
          status: deviceConnected ? "device_online" : "device_offline",
          deviceConnected: Boolean(deviceConnected),
          deviceSlug: deviceInfo?.deviceSlug || "orion",
          connectedAt: deviceInfo?.connectedAt || null,
          serverVersion: deviceInfo?.serverVersion || SERVER_VERSION,
          queuedObjectivesCount: queuedCount,
          inProgressObjectivesCount: inProgressCount,
          totalObjectivesCount: this.state.queuedObjectives.length,
          endpoints: {
            mcp: `${origin}/mcp`,
            toolsList: `${origin}/api/bridge/tools`,
            toolsCall: `${origin}/api/bridge/tools/call`,
            objectives: `${origin}/api/bridge/objectives`,
            bridgeWebSocket: `${origin.replace(/^http/, "ws")}/bridge/connect`,
          },
        },
        200,
        cors
      );
    }

    if (pathname === "/api/bridge/objectives") {
      const auth = this.isBearerAuthorized(headers, configuredSecret);
      if (!auth.ok) {
        return jsonResponse(
          { error: "unauthorized", message: "Provide Authorization: Bearer token or X-Orion-Bridge-Secret." },
          401,
          cors
        );
      }

      if (upperMethod === "GET") {
        const statusFilter = String(query?.status || "").trim();
        const items = statusFilter
          ? this.state.queuedObjectives.filter((t) => t.status === statusFilter)
          : this.state.queuedObjectives;
        return jsonResponse(
          {
            deviceConnected: Boolean(deviceConnected),
            objectives: items.slice().reverse(),
          },
          200,
          cors
        );
      }

      if (upperMethod === "POST") {
        let parsed;
        try {
          parsed = JSON.parse(body || "{}");
        } catch {
          return jsonResponse({ error: "invalid_json", message: "Malformed JSON body." }, 400, cors);
        }
        const objective = String(parsed.objective || "").trim().slice(0, 500);
        if (!objective) {
          return jsonResponse({ error: "invalid_request", message: "objective is required." }, 400, cors);
        }
        const source = String(parsed.source || auth.subject || "web").trim().slice(0, 64);
        const task = {
          id: randomToken("task_", 8),
          objective,
          source,
          status: "queued_for_android",
          createdAt: new Date().toISOString(),
          claimedAt: null,
          completedAt: null,
          resultSummary: null,
          errorMessage: null,
        };
        this.state.queuedObjectives.push(task);
        await this.persist();
        return jsonResponse(task, 201, cors);
      }
    }

    if (upperMethod === "POST" && pathname.startsWith("/api/bridge/objectives/")) {
      if (!this.isAdminAuthorized(headers, configuredSecret)) {
        return jsonResponse(
          { error: "unauthorized", message: "Android device bridge secret required to claim or update objectives." },
          401,
          cors
        );
      }
      const rest = pathname.slice("/api/bridge/objectives/".length);
      const match = /^([^/]+)\/(claim|complete|fail)$/.exec(rest);
      if (match) {
        const taskId = decodeURIComponent(match[1]);
        const action = match[2];
        const task = this.state.queuedObjectives.find((t) => t.id === taskId);
        if (!task) {
          return jsonResponse({ error: "not_found", message: "Objective ID not found." }, 404, cors);
        }
        let parsed = {};
        if (body) {
          try {
            parsed = JSON.parse(body);
          } catch {
            return jsonResponse({ error: "invalid_json", message: "Malformed JSON body." }, 400, cors);
          }
        }
        if (action === "claim") {
          if (task.status !== "queued_for_android") {
            return jsonResponse(
              { error: "conflict", message: `Objective already in status '${task.status}'.` },
              409,
              cors
            );
          }
          task.status = "in_progress";
          task.claimedAt = new Date().toISOString();
          await this.persist();
          return jsonResponse(task, 200, cors);
        }
        if (action === "complete") {
          task.status = "completed";
          task.completedAt = new Date().toISOString();
          task.resultSummary = String(parsed.result || parsed.summary || "Completed on Android device.").slice(0, 2000);
          await this.persist();
          return jsonResponse(task, 200, cors);
        }
        if (action === "fail") {
          task.status = "failed";
          task.completedAt = new Date().toISOString();
          task.errorMessage = String(parsed.error || "Execution failed on Android device.").slice(0, 1000);
          await this.persist();
          return jsonResponse(task, 200, cors);
        }
      }
    }

    // 3. RFC 7591 Dynamic Client Registration (used by Claude, ChatGPT, and the Web UI)
    if (upperMethod === "POST" && pathname === "/oauth/register") {
      return this.handleRegisterClient({ body, headers, origin, configuredSecret, cors, allowCustomHttps: false });
    }

    // 4. Web UI Registration Management API
    if (pathname === "/api/mcp/clients") {
      if (!this.isAdminAuthorized(headers, configuredSecret)) {
        return jsonResponse(
          { error: "unauthorized", message: "Unlock with your ORION Bridge Secret to manage MCP registrations." },
          401,
          cors
        );
      }
      if (upperMethod === "GET") {
        const sanitized = this.state.clients.map((c) => ({
          client_id: c.client_id,
          client_name: c.client_name,
          client_type: c.client_type || "custom",
          redirect_uris: c.redirect_uris,
          scope: c.scope,
          token_endpoint_auth_method: c.token_endpoint_auth_method,
          created_at: c.created_at,
          source: c.source || "web",
        }));
        return jsonResponse(
          {
            clients: sanitized,
            mcp_endpoint: `${origin}/mcp`,
            discovery_url: `${origin}/.well-known/oauth-protected-resource`,
            registration_endpoint: `${origin}/oauth/register`,
          },
          200,
          cors
        );
      }
      if (upperMethod === "POST") {
        return this.handleRegisterClient({ body, headers, origin, configuredSecret, cors, allowCustomHttps: true });
      }
    }

    if (upperMethod === "DELETE" && pathname.startsWith("/api/mcp/clients/")) {
      if (!this.isAdminAuthorized(headers, configuredSecret)) {
        return jsonResponse(
          { error: "unauthorized", message: "Unlock with your ORION Bridge Secret to revoke MCP clients." },
          401,
          cors
        );
      }
      const targetId = decodeURIComponent(pathname.slice("/api/mcp/clients/".length)).trim();
      const before = this.state.clients.length;
      this.state.clients = this.state.clients.filter((c) => c.client_id !== targetId);
      this.state.tokens = this.state.tokens.filter((t) => t.clientId !== targetId);
      if (this.state.clients.length === before) {
        return jsonResponse({ error: "not_found", message: "Client ID not found." }, 404, cors);
      }
      await this.persist();
      return jsonResponse({ deleted: true, client_id: targetId }, 200, cors);
    }

    // 5. OAuth 2.1 Authorization Endpoint (GET consent screen, POST approval)
    if (pathname === "/oauth/authorize") {
      if (upperMethod === "GET") {
        return this.handleAuthorizeGet({ query, origin });
      }
      if (upperMethod === "POST") {
        return this.handleAuthorizePost({ body, origin, configuredSecret });
      }
    }

    // 6. OAuth 2.1 Token Endpoint (authorization_code + PKCE S256 & refresh_token)
    if (upperMethod === "POST" && pathname === "/oauth/token") {
      return this.handleTokenPost({ body, headers, origin, cors });
    }

    // 7. Standalone Web Cloud MCP Endpoint (used when Android bridge is offline)
    if (pathname === "/mcp" || pathname === "/sse") {
      return this.handleCloudMcp({
        method: upperMethod,
        headers,
        body,
        origin,
        configuredSecret,
        deviceConnected,
        deviceInfo,
        cors,
      });
    }

    return null;
  }

  async handleRegisterClient({ body, origin, cors, allowCustomHttps }) {
    let parsed;
    try {
      parsed = JSON.parse(body || "{}");
    } catch {
      return jsonResponse({ error: "invalid_client_metadata", error_description: "Malformed JSON body." }, 400, cors);
    }

    const clientName = String(parsed.client_name || "MCP Client").trim().slice(0, 80) || "MCP Client";
    const clientType = String(parsed.client_type || "oauth_dcr").trim().slice(0, 32);
    const rawUris = Array.isArray(parsed.redirect_uris) ? parsed.redirect_uris : [];
    const redirectUris = rawUris
      .map((u) => String(u || "").trim())
      .filter((u) => u.length > 0)
      .slice(0, 8);

    if (redirectUris.length === 0) {
      return jsonResponse(
        { error: "invalid_redirect_uri", error_description: "At least one redirect_uri is required." },
        400,
        cors
      );
    }

    for (const uri of redirectUris) {
      if (!isValidRedirectUri(uri, allowCustomHttps)) {
        return jsonResponse(
          {
            error: "invalid_redirect_uri",
            error_description: `Redirect URI not allowed: ${uri}. Use a valid https:// callback URL (or http://localhost).`,
          },
          400,
          cors
        );
      }
    }

    const scope = String(parsed.scope || "mcp:tools mcp:read orion:android").trim().slice(0, 160);
    const authMethod =
      parsed.token_endpoint_auth_method === "client_secret_post" ? "client_secret_post" : "none";
    const clientId = randomToken("orion_client_", 16);
    const clientSecret = authMethod === "client_secret_post" ? randomToken("orion_csec_", 24) : undefined;
    const issuedAt = Math.floor(Date.now() / 1000);

    const record = {
      client_id: clientId,
      client_secret: clientSecret,
      client_name: clientName,
      client_type: clientType,
      redirect_uris: redirectUris,
      grant_types: ["authorization_code", "refresh_token"],
      response_types: ["code"],
      token_endpoint_auth_method: authMethod,
      scope,
      client_id_issued_at: issuedAt,
      created_at: new Date().toISOString(),
      source: allowCustomHttps ? "web_portal" : "rfc7591_dcr",
    };

    this.state.clients.push(record);
    await this.persist();

    const responsePayload = {
      client_id: record.client_id,
      ...(record.client_secret ? { client_secret: record.client_secret } : {}),
      client_id_issued_at: record.client_id_issued_at,
      client_name: record.client_name,
      redirect_uris: record.redirect_uris,
      grant_types: record.grant_types,
      response_types: record.response_types,
      token_endpoint_auth_method: record.token_endpoint_auth_method,
      scope: record.scope,
      mcp_endpoint: `${origin}/mcp`,
      authorization_endpoint: `${origin}/oauth/authorize`,
      token_endpoint: `${origin}/oauth/token`,
    };
    return jsonResponse(responsePayload, 201, cors);
  }

  async handleAuthorizeGet({ query, origin }) {
    const clientId = String(query.client_id || "").trim();
    const redirectUri = String(query.redirect_uri || "").trim();
    const responseType = String(query.response_type || "").trim();
    const stateParam = String(query.state || "").trim();
    const scope = String(query.scope || "mcp:tools mcp:read orion:android").trim();
    const codeChallenge = String(query.code_challenge || "").trim();
    const codeChallengeMethod = String(query.code_challenge_method || "").trim();
    const resource = String(query.resource || `${origin}/mcp`).trim();

    if (responseType !== "code") {
      return htmlResponse(this.renderOAuthError("Unsupported Response Type", "Only response_type=code is supported."), 400);
    }

    const client = this.state.clients.find((c) => c.client_id === clientId);
    if (!client) {
      return htmlResponse(this.renderOAuthError("Unknown MCP Client", "Register the client via /oauth/register or the ORION Web Portal first."), 400);
    }
    if (!client.redirect_uris.includes(redirectUri)) {
      return htmlResponse(this.renderOAuthError("Redirect URI Mismatch", "The requested redirect_uri is not registered for this client."), 400);
    }
    if (!codeChallenge || codeChallengeMethod.toUpperCase() !== "S256") {
      return htmlResponse(this.renderOAuthError("PKCE S256 Required", "OAuth 2.1 requires code_challenge with code_challenge_method=S256."), 400);
    }

    const formNonce = randomToken("nonce_", 18);
    this.state.consents.push({
      nonce: formNonce,
      clientId,
      clientName: client.client_name,
      redirectUri,
      state: stateParam,
      scope,
      codeChallenge,
      resource,
      expiresAt: Date.now() + CONSENT_TTL_MS,
    });
    await this.persist();

    return htmlResponse(this.renderOAuthConsent({ clientName: client.client_name, resource, scope, formNonce }), 200);
  }

  async handleAuthorizePost({ body, configuredSecret }) {
    const params = new URLSearchParams(body || "");
    const formNonce = String(params.get("form_nonce") || "").trim();
    const action = String(params.get("action") || "approve").trim();
    const suppliedSecret = String(params.get("bridge_secret") || "").trim();

    const idx = this.state.consents.findIndex((c) => c.nonce === formNonce && c.expiresAt > Date.now());
    if (idx === -1) {
      return htmlResponse(this.renderOAuthError("Session Expired", "Authorization request expired. Restart sign-in from your AI client."), 400);
    }
    const consent = this.state.consents[idx];

    if (action === "deny") {
      this.state.consents.splice(idx, 1);
      await this.persist();
      const target = new URL(consent.redirectUri);
      target.searchParams.set("error", "access_denied");
      if (consent.state) target.searchParams.set("state", consent.state);
      return { status: 302, headers: { Location: target.toString(), "Cache-Control": "no-store" }, body: "" };
    }

    if (configuredSecret && !constantTimeEqual(suppliedSecret, configuredSecret)) {
      return htmlResponse(
        this.renderOAuthConsent({
          clientName: consent.clientName,
          resource: consent.resource,
          scope: consent.scope,
          formNonce: consent.nonce,
          errorMsg: "Invalid ORION Bridge Secret. Enter the exact secret configured in GitHub/Cloudflare.",
        }),
        401
      );
    }

    this.state.consents.splice(idx, 1);
    const code = randomToken("orion_code_", 24);
    this.state.authCodes.push({
      code,
      clientId: consent.clientId,
      redirectUri: consent.redirectUri,
      scope: consent.scope,
      codeChallenge: consent.codeChallenge,
      resource: consent.resource,
      expiresAt: Date.now() + AUTH_CODE_TTL_MS,
    });
    await this.persist();

    const target = new URL(consent.redirectUri);
    target.searchParams.set("code", code);
    if (consent.state) target.searchParams.set("state", consent.state);
    return { status: 302, headers: { Location: target.toString(), "Cache-Control": "no-store" }, body: "" };
  }

  async handleTokenPost({ body, headers, cors }) {
    const contentType = String(headers["content-type"] || "").toLowerCase();
    let params;
    if (contentType.includes("application/json")) {
      try {
        const obj = JSON.parse(body || "{}");
        params = new URLSearchParams(Object.entries(obj).map(([k, v]) => [k, String(v ?? "")]));
      } catch {
        return jsonResponse({ error: "invalid_request", error_description: "Malformed JSON body." }, 400, cors);
      }
    } else {
      params = new URLSearchParams(body || "");
    }

    const grantType = String(params.get("grant_type") || "").trim();
    const clientId = String(params.get("client_id") || "").trim();

    if (grantType === "authorization_code") {
      const code = String(params.get("code") || "").trim();
      const redirectUri = String(params.get("redirect_uri") || "").trim();
      const codeVerifier = String(params.get("code_verifier") || "").trim();

      const idx = this.state.authCodes.findIndex((c) => c.code === code && c.expiresAt > Date.now());
      if (idx === -1) {
        return jsonResponse({ error: "invalid_grant", error_description: "Authorization code is invalid or expired." }, 400, cors);
      }
      const record = this.state.authCodes[idx];
      this.state.authCodes.splice(idx, 1);

      if (clientId && record.clientId !== clientId) {
        await this.persist();
        return jsonResponse({ error: "invalid_grant", error_description: "client_id mismatch." }, 400, cors);
      }
      if (redirectUri && record.redirectUri !== redirectUri) {
        await this.persist();
        return jsonResponse({ error: "invalid_grant", error_description: "redirect_uri mismatch." }, 400, cors);
      }
      const pkceValid = await verifyPkceS256(codeVerifier, record.codeChallenge);
      if (!pkceValid) {
        await this.persist();
        return jsonResponse({ error: "invalid_grant", error_description: "PKCE S256 verification failed." }, 400, cors);
      }

      const accessToken = randomToken("orion_at_", 28);
      const refreshToken = randomToken("orion_rt_", 28);
      const now = Date.now();
      this.state.tokens.push({
        accessToken,
        refreshToken,
        clientId: record.clientId,
        scope: record.scope,
        expiresAt: now + ACCESS_TOKEN_TTL_MS,
        refreshExpiresAt: now + REFRESH_TOKEN_TTL_MS,
      });
      await this.persist();

      return jsonResponse(
        {
          access_token: accessToken,
          token_type: "Bearer",
          expires_in: Math.floor(ACCESS_TOKEN_TTL_MS / 1000),
          refresh_token: refreshToken,
          scope: record.scope,
        },
        200,
        cors
      );
    }

    if (grantType === "refresh_token") {
      const refreshToken = String(params.get("refresh_token") || "").trim();
      const now = Date.now();
      const existing = this.state.tokens.find(
        (t) => t.refreshExpiresAt > now && constantTimeEqual(t.refreshToken, refreshToken)
      );
      if (!existing) {
        return jsonResponse({ error: "invalid_grant", error_description: "Refresh token invalid or expired." }, 400, cors);
      }
      existing.accessToken = randomToken("orion_at_", 28);
      existing.expiresAt = now + ACCESS_TOKEN_TTL_MS;
      await this.persist();
      return jsonResponse(
        {
          access_token: existing.accessToken,
          token_type: "Bearer",
          expires_in: Math.floor(ACCESS_TOKEN_TTL_MS / 1000),
          refresh_token: existing.refreshToken,
          scope: existing.scope,
        },
        200,
        cors
      );
    }

    return jsonResponse({ error: "unsupported_grant_type" }, 400, cors);
  }

  async handleCloudMcp({ method, headers, body, origin, configuredSecret, deviceConnected, deviceInfo, cors }) {
    const authResult = this.isBearerAuthorized(headers, configuredSecret);
    if (!authResult.ok) {
      return jsonResponse(
        {
          jsonrpc: "2.0",
          error: {
            code: -32001,
            message: "Authentication required. Complete OAuth 2.1 login or provide Authorization: Bearer <ORION_BRIDGE_SECRET>.",
          },
        },
        401,
        {
          ...cors,
          "WWW-Authenticate": `Bearer resource_metadata="${origin}/.well-known/oauth-protected-resource", scope="mcp:tools mcp:read orion:android"`,
        }
      );
    }

    if (method === "GET") {
      return jsonResponse(
        {
          server: "orion-web-mcp-gateway",
          version: SERVER_VERSION,
          protocolVersion: MCP_PROTOCOL_VERSION,
          mode: deviceConnected ? "android_bridge_live" : "web_cloud_standalone",
          endpoint: `${origin}/mcp`,
          registeredClients: this.state.clients.length,
        },
        200,
        cors
      );
    }

    let rpc;
    try {
      rpc = JSON.parse(body || "{}");
    } catch {
      return jsonResponse({ jsonrpc: "2.0", id: null, error: { code: -32700, message: "Parse error" } }, 400, cors);
    }

    const id = rpc.id ?? null;
    const rpcMethod = String(rpc.method || "");
    const params = rpc.params && typeof rpc.params === "object" ? rpc.params : {};

    if (rpcMethod === "notifications/initialized" || rpcMethod === "notifications/cancelled") {
      return { status: 202, headers: cors, body: "" };
    }

    if (rpcMethod === "ping") {
      return jsonResponse({ jsonrpc: "2.0", id, result: {} }, 200, cors);
    }

    if (rpcMethod === "initialize") {
      return jsonResponse(
        {
          jsonrpc: "2.0",
          id,
          result: {
            protocolVersion: MCP_PROTOCOL_VERSION,
            capabilities: {
              tools: { listChanged: true },
              resources: { listChanged: false },
              prompts: { listChanged: false },
            },
            serverInfo: {
              name: "ORION Bridge (Web + Android MCP)",
              version: SERVER_VERSION,
            },
            instructions: deviceConnected
              ? "ORION Android device is live via encrypted bridge."
              : "ORION Web Cloud Gateway is active. Connect your ORION Android app bridge to enable on-device screen & automation tools, or queue objectives directly.",
          },
        },
        200,
        { ...cors, "Mcp-Session-Id": randomToken("sess_", 12) }
      );
    }

    if (rpcMethod === "tools/list") {
      return jsonResponse(
        {
          jsonrpc: "2.0",
          id,
          result: {
            tools: [
              {
                name: "search",
                description: "Search ORION cloud workspace, registered MCP clients, and queued Android bridge tasks.",
                inputSchema: {
                  type: "object",
                  properties: { query: { type: "string", description: "Search query string" } },
                  required: ["query"],
                },
              },
              {
                name: "fetch",
                description: "Fetch a specific ORION record by ID (status, clients, or queued task ID).",
                inputSchema: {
                  type: "object",
                  properties: { id: { type: "string", description: "Document ID returned by search" } },
                  required: ["id"],
                },
              },
              {
                name: "get_orion_status",
                description: "Get live ORION Web Cloud Gateway and Android bridge connection status.",
                inputSchema: { type: "object", properties: {} },
              },
              {
                name: "list_registered_clients",
                description: "List MCP clients registered with this ORION server via RFC 7591 or the Web Portal.",
                inputSchema: { type: "object", properties: {} },
              },
              {
                name: "queue_android_objective",
                description: "Queue an objective for the ORION Android agent to execute once the phone bridge is online.",
                inputSchema: {
                  type: "object",
                  properties: {
                    objective: { type: "string", description: "Natural language task for ORION Android" },
                  },
                  required: ["objective"],
                },
              },
            ],
          },
        },
        200,
        cors
      );
    }

    if (rpcMethod === "prompts/list") {
      return jsonResponse(
        {
          jsonrpc: "2.0",
          id,
          result: {
            prompts: [
              {
                name: "orion_status_brief",
                description: "Inspect ORION Android bridge connectivity, registered MCP clients, and queued tasks.",
              },
            ],
          },
        },
        200,
        cors
      );
    }

    if (rpcMethod === "resources/list") {
      return jsonResponse(
        {
          jsonrpc: "2.0",
          id,
          result: {
            resources: [
              {
                uri: "orion://gateway/status",
                name: "ORION Gateway Status",
                mimeType: "application/json",
              },
            ],
          },
        },
        200,
        cors
      );
    }

    if (rpcMethod === "tools/call") {
      const toolName = String(params.name || "");
      const args = params.arguments && typeof params.arguments === "object" ? params.arguments : {};

      if (toolName === "get_orion_status") {
        const summary = {
          mode: deviceConnected ? "android_bridge_live" : "web_cloud_standalone",
          deviceConnected: Boolean(deviceConnected),
          deviceSlug: deviceInfo?.deviceSlug || "orion",
          websiteUrl: `${origin}/`,
          mcpUrl: `${origin}/mcp`,
          registeredClients: this.state.clients.length,
          queuedObjectives: this.state.queuedObjectives.length,
        };
        return jsonResponse(
          { jsonrpc: "2.0", id, result: { content: [{ type: "text", text: JSON.stringify(summary, null, 2) }] } },
          200,
          cors
        );
      }

      if (toolName === "list_registered_clients") {
        const list = this.state.clients.map((c) => ({
          client_id: c.client_id,
          client_name: c.client_name,
          redirect_uris: c.redirect_uris,
          created_at: c.created_at,
        }));
        return jsonResponse(
          { jsonrpc: "2.0", id, result: { content: [{ type: "text", text: JSON.stringify(list, null, 2) }] } },
          200,
          cors
        );
      }

      if (toolName === "queue_android_objective") {
        const objective = String(args.objective || "").trim().slice(0, 500);
        if (!objective) {
          return jsonResponse(
            { jsonrpc: "2.0", id, error: { code: -32602, message: "objective is required" } },
            400,
            cors
          );
        }
        const task = {
          id: randomToken("task_", 8),
          objective,
          status: "queued_for_android",
          createdAt: new Date().toISOString(),
        };
        this.state.queuedObjectives.push(task);
        await this.persist();
        return jsonResponse(
          { jsonrpc: "2.0", id, result: { content: [{ type: "text", text: JSON.stringify(task, null, 2) }] } },
          200,
          cors
        );
      }

      if (toolName === "search") {
        const q = String(args.query || "").toLowerCase();
        const results = [
          {
            id: "orion:status",
            title: "ORION Gateway & Android Bridge Status",
            url: `${origin}/health`,
            text: `Mode: ${deviceConnected ? "Android Bridge Live" : "Web Cloud Standalone"}, Registered Clients: ${this.state.clients.length}, Queued Tasks: ${this.state.queuedObjectives.length}`,
          },
          ...this.state.clients
            .filter((c) => !q || c.client_name.toLowerCase().includes(q) || c.client_id.toLowerCase().includes(q))
            .map((c) => ({
              id: `client:${c.client_id}`,
              title: `MCP Client: ${c.client_name}`,
              url: `${origin}/`,
              text: `Client ID ${c.client_id}, Redirects: ${c.redirect_uris.join(", ")}`,
            })),
          ...this.state.queuedObjectives
            .filter((t) => !q || t.objective.toLowerCase().includes(q))
            .map((t) => ({
              id: `task:${t.id}`,
              title: `Queued Android Objective: ${t.objective.slice(0, 60)}`,
              url: `${origin}/`,
              text: `Status: ${t.status} (${t.createdAt})`,
            })),
        ];
        return jsonResponse(
          { jsonrpc: "2.0", id, result: { content: [{ type: "text", text: JSON.stringify({ results }) }] } },
          200,
          cors
        );
      }

      if (toolName === "fetch") {
        const docId = String(params.arguments?.id || "");
        if (docId === "orion:status") {
          return jsonResponse(
            {
              jsonrpc: "2.0",
              id,
              result: {
                content: [
                  {
                    type: "text",
                    text: JSON.stringify({
                      id: "orion:status",
                      title: "ORION Gateway & Android Bridge Status",
                      url: `${origin}/health`,
                      text: JSON.stringify({
                        mode: deviceConnected ? "android_bridge_live" : "web_cloud_standalone",
                        deviceConnected,
                        registeredClients: this.state.clients.length,
                        queuedObjectives: this.state.queuedObjectives.length,
                      }),
                    }),
                  },
                ],
              },
            },
            200,
            cors
          );
        }
        if (docId.startsWith("client:")) {
          const cid = docId.slice("client:".length);
          const found = this.state.clients.find((c) => c.client_id === cid);
          if (found) {
            return jsonResponse(
              {
                jsonrpc: "2.0",
                id,
                result: {
                  content: [
                    {
                      type: "text",
                      text: JSON.stringify({
                        id: docId,
                        title: found.client_name,
                        url: `${origin}/`,
                        text: JSON.stringify({
                          client_id: found.client_id,
                          client_name: found.client_name,
                          redirect_uris: found.redirect_uris,
                          scope: found.scope,
                          created_at: found.created_at,
                        }),
                      }),
                    },
                  ],
                },
              },
              200,
              cors
            );
          }
        }
        return jsonResponse(
          { jsonrpc: "2.0", id, error: { code: -32004, message: `Document not found: ${docId}` } },
          404,
          cors
        );
      }

      return jsonResponse(
        { jsonrpc: "2.0", id, error: { code: -32601, message: `Unknown tool: ${toolName}` } },
        404,
        cors
      );
    }

    return jsonResponse(
      { jsonrpc: "2.0", id, error: { code: -32601, message: `Method not found: ${rpcMethod}` } },
      404,
      cors
    );
  }

  renderOAuthConsent({ clientName, resource, scope, formNonce, errorMsg = "" }) {
    const safeClient = escapeHtml(clientName);
    const safeResource = escapeHtml(resource);
    const safeScope = escapeHtml(scope);
    const safeNonce = escapeHtml(formNonce);
    const errHtml = errorMsg
      ? `<div style="background:rgba(239,68,68,.14);border:1px solid rgba(239,68,68,.5);color:#fca5a5;padding:10px 12px;border-radius:10px;font-size:13px;margin-bottom:14px">${escapeHtml(errorMsg)}</div>`
      : "";
    return `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>Authorize ORION MCP</title>
  <style>
    * { box-sizing:border-box; }
    body { margin:0; min-height:100vh; display:flex; align-items:center; justify-content:center; padding:20px; background:#070b14; color:#f1f5f9; font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif; }
    .card { width:100%; max-width:440px; background:#0f172a; border:1px solid rgba(56,189,248,.28); border-radius:20px; padding:26px; box-shadow:0 24px 60px rgba(0,0,0,.55); }
    .pill { display:inline-block; font-size:11px; font-weight:700; letter-spacing:.08em; color:#38bdf8; background:rgba(56,189,248,.12); border:1px solid rgba(56,189,248,.35); padding:5px 10px; border-radius:999px; margin-bottom:12px; }
    h1 { margin:0 0 8px; font-size:20px; }
    p { margin:0 0 16px; color:#94a3b8; font-size:14px; line-height:1.5; }
    .meta { background:#070b14; border:1px solid rgba(148,163,184,.2); border-radius:12px; padding:12px; font-size:12px; color:#cbd5e1; margin-bottom:16px; word-break:break-all; }
    label { display:block; font-size:12px; color:#94a3b8; margin-bottom:6px; font-weight:600; }
    input { width:100%; padding:12px 14px; border-radius:12px; border:1px solid rgba(148,163,184,.3); background:#070b14; color:#f8fafc; font-size:14px; margin-bottom:16px; }
    .row { display:flex; gap:10px; }
    button { flex:1; padding:12px; border-radius:12px; border:none; font-weight:700; font-size:14px; cursor:pointer; }
    .deny { background:#1e293b; color:#cbd5e1; }
    .approve { background:linear-gradient(135deg,#0284c7,#6366f1); color:#fff; }
  </style>
</head>
<body>
  <div class="card">
    <div class="pill">ORION OAUTH 2.1 + PKCE</div>
    <h1>Authorize ${safeClient}</h1>
    <p>This AI client is requesting permission to connect to your ORION MCP server.</p>
    <div class="meta">
      <div><strong>Endpoint:</strong> ${safeResource}</div>
      <div style="margin-top:6px"><strong>Scopes:</strong> ${safeScope}</div>
    </div>
    ${errHtml}
    <form method="POST" action="/oauth/authorize">
      <input type="hidden" name="form_nonce" value="${safeNonce}" />
      <label for="bridge_secret">ORION Bridge Secret</label>
      <input id="bridge_secret" name="bridge_secret" type="password" autocomplete="off" placeholder="Enter your ORION_BRIDGE_SECRET" required />
      <div class="row">
        <button class="deny" type="submit" name="action" value="deny" formnovalidate>Deny</button>
        <button class="approve" type="submit" name="action" value="approve">Approve</button>
      </div>
    </form>
  </div>
</body>
</html>`;
  }

  renderOAuthError(title, detail) {
    return `<!doctype html>
<html lang="en"><head><meta charset="utf-8"/><meta name="viewport" content="width=device-width,initial-scale=1"/>
<title>${escapeHtml(title)}</title>
<style>body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;background:#070b14;color:#f1f5f9;font-family:system-ui,sans-serif;padding:24px}.box{max-width:440px;background:#0f172a;border:1px solid rgba(239,68,68,.45);border-radius:18px;padding:22px}h2{margin:0 0 8px;color:#fca5a5;font-size:18px}p{margin:0;color:#cbd5e1;font-size:14px;line-height:1.5}</style>
</head><body><div class="box"><h2>${escapeHtml(title)}</h2><p>${escapeHtml(detail)}</p></div></body></html>`;
  }
}
