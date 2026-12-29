package com.example.orion.mcp

import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/**
 * RFC-compliant On-Device OAuth 2.1 Authorization & Protected Resource Engine for ORION MCP.
 *
 * Implements the full ChatGPT / MCP Authorization specification:
 * - RFC 9728: Protected Resource Metadata (`/.well-known/oauth-protected-resource`)
 * - RFC 8414: Authorization Server Metadata (`/.well-known/oauth-authorization-server`)
 * - RFC 7591: Dynamic Client Registration (`POST /oauth/register`) with strict redirect URI allowlist
 * - OAuth 2.1 Authorization Code Flow with mandatory PKCE S256 (`GET/POST /oauth/authorize`)
 * - RFC 8707: Resource audience binding (`resource` parameter validation)
 * - Token issuance, refresh rotation, and revocation (`POST /oauth/token`, `POST /oauth/revoke`)
 *
 * Security guarantees:
 * - Pairing token verified with constant-time comparison
 * - Single-use CSRF nonces on consent forms and single-use 5-minute authorization codes
 * - HTML-escaped consent rendering (zero raw injection)
 * - Instant full token revocation on Emergency Stop or pairing token rotation
 */
class OrionMcpOAuthEngine(
    private val pairingTokenProvider: () -> String
) {
    data class RegisteredOAuthClient(
        val clientId: String,
        val clientName: String,
        val redirectUris: List<String>,
        val createdAtMs: Long
    )

    private data class PendingConsentNonce(
        val nonce: String,
        val clientId: String,
        val clientName: String,
        val redirectUri: String,
        val codeChallenge: String,
        val state: String,
        val scope: String,
        val resource: String,
        val expiresAtMs: Long,
        @Volatile var failedAttempts: Int = 0
    )

    private data class IssuedAuthCode(
        val code: String,
        val clientId: String,
        val clientName: String,
        val redirectUri: String,
        val codeChallenge: String,
        val scope: String,
        val resource: String,
        val expiresAtMs: Long
    )

    data class IssuedAccessToken(
        val token: String,
        val clientId: String,
        val clientName: String,
        val scope: String,
        val resource: String,
        val issuedAtMs: Long,
        val expiresAtMs: Long
    )

    private data class IssuedRefreshToken(
        val token: String,
        val clientId: String,
        val clientName: String,
        val scope: String,
        val resource: String,
        val expiresAtMs: Long
    )

    data class OAuthHttpReply(
        val statusCode: Int,
        val statusText: String,
        val contentType: String,
        val body: String,
        val extraHeaders: Map<String, String> = emptyMap()
    )

    data class VerifiedOAuthSession(
        val clientId: String,
        val clientName: String,
        val scope: String
    )

    data class OAuthClientSnapshot(
        val clientId: String,
        val clientName: String,
        val scope: String,
        val expiresAtMs: Long
    )

    private val moshi = Moshi.Builder().build()
    private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(mapType)

    private val registeredClients = ConcurrentHashMap<String, RegisteredOAuthClient>()
    private val pendingNonces = ConcurrentHashMap<String, PendingConsentNonce>()
    private val authCodes = ConcurrentHashMap<String, IssuedAuthCode>()
    private val accessTokens = ConcurrentHashMap<String, IssuedAccessToken>()
    private val refreshTokens = ConcurrentHashMap<String, IssuedRefreshToken>()
    private val usedRefreshTokenHashes = ConcurrentHashMap<String, Pair<String, Long>>() // sha256 -> (clientId, expiresAtMs)

    fun buildProtectedResourceMetadata(origin: String, resourcePath: String = "/mcp"): String {
        val cleanOrigin = origin.trimEnd('/')
        val resourceUri = "$cleanOrigin$resourcePath"
        val payload = linkedMapOf<String, Any>(
            "resource" to resourceUri,
            "authorization_servers" to listOf(cleanOrigin),
            "bearer_methods_supported" to listOf("header"),
            "scopes_supported" to listOf("orion:observe", "orion:automate"),
            "resource_name" to "ORION Android MCP Server",
            "resource_documentation" to "$cleanOrigin/health"
        )
        return mapAdapter.toJson(payload)
    }

    fun buildAuthorizationServerMetadata(origin: String): String {
        val cleanOrigin = origin.trimEnd('/')
        val payload = linkedMapOf<String, Any>(
            "issuer" to cleanOrigin,
            "authorization_endpoint" to "$cleanOrigin/oauth/authorize",
            "token_endpoint" to "$cleanOrigin/oauth/token",
            "registration_endpoint" to "$cleanOrigin/oauth/register",
            "revocation_endpoint" to "$cleanOrigin/oauth/revoke",
            "response_types_supported" to listOf("code"),
            "response_modes_supported" to listOf("query"),
            "grant_types_supported" to listOf("authorization_code", "refresh_token"),
            "token_endpoint_auth_methods_supported" to listOf("none", "client_secret_post"),
            "code_challenge_methods_supported" to listOf("S256"),
            "scopes_supported" to listOf("orion:observe", "orion:automate"),
            "service_documentation" to "$cleanOrigin/health"
        )
        return mapAdapter.toJson(payload)
    }

    fun buildWwwAuthenticateHeader(origin: String): String {
        val cleanOrigin = origin.trimEnd('/')
        return "Bearer realm=\"orion-mcp\", resource_metadata=\"$cleanOrigin/.well-known/oauth-protected-resource\", scope=\"orion:observe orion:automate\""
    }

    fun handleDynamicClientRegistration(rawBody: String): OAuthHttpReply {
        pruneExpired()
        val bodyMap = runCatching { mapAdapter.fromJson(rawBody) }.getOrNull()
            ?: return jsonError(400, "invalid_client_metadata", "Request body must be valid JSON.")

        val clientName = (bodyMap["client_name"] as? String)?.trim().orEmpty()
            .take(80)
            .ifBlank { "AI MCP Connector" }
        val rawRedirects = (bodyMap["redirect_uris"] as? List<*>)
            ?.mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() } }
            .orEmpty()

        if (rawRedirects.isEmpty()) {
            return jsonError(400, "invalid_redirect_uri", "At least one redirect_uri is required.")
        }
        val invalidUri = rawRedirects.firstOrNull { !isAllowedRedirectUri(it) }
        if (invalidUri != null) {
            return jsonError(
                400,
                "invalid_redirect_uri",
                "Redirect URI is not in ORION's trusted AI connector allowlist."
            )
        }

        val clientId = "orion_cli_${randomToken(18)}"
        val now = System.currentTimeMillis()
        if (registeredClients.size >= MAX_REGISTERED_CLIENTS) {
            val oldest = registeredClients.entries.minByOrNull { it.value.createdAtMs }?.key
            if (oldest != null) registeredClients.remove(oldest)
        }
        val client = RegisteredOAuthClient(
            clientId = clientId,
            clientName = clientName,
            redirectUris = rawRedirects,
            createdAtMs = now
        )
        registeredClients[clientId] = client

        val response = linkedMapOf<String, Any>(
            "client_id" to clientId,
            "client_name" to clientName,
            "client_id_issued_at" to (now / 1000L),
            "redirect_uris" to rawRedirects,
            "grant_types" to listOf("authorization_code", "refresh_token"),
            "response_types" to listOf("code"),
            "token_endpoint_auth_method" to "none"
        )
        return OAuthHttpReply(
            statusCode = 201,
            statusText = "Created",
            contentType = "application/json; charset=utf-8",
            body = mapAdapter.toJson(response),
            extraHeaders = NO_STORE_HEADERS
        )
    }

    fun handleAuthorizeGet(queryParams: Map<String, String>, origin: String): OAuthHttpReply {
        pruneExpired()
        val responseType = queryParams["response_type"].orEmpty().trim()
        val clientId = queryParams["client_id"].orEmpty().trim()
        val redirectUri = queryParams["redirect_uri"].orEmpty().trim()
        val codeChallenge = queryParams["code_challenge"].orEmpty().trim()
        val codeChallengeMethod = queryParams["code_challenge_method"].orEmpty().trim()
        val state = queryParams["state"].orEmpty().trim()
        val scope = queryParams["scope"].orEmpty().trim().ifBlank { "orion:observe orion:automate" }
        val resource = queryParams["resource"].orEmpty().trim().ifBlank { "${origin.trimEnd('/')}/mcp" }

        val validationError = validateAuthorizeRequest(
            responseType = responseType,
            clientId = clientId,
            redirectUri = redirectUri,
            codeChallenge = codeChallenge,
            codeChallengeMethod = codeChallengeMethod
        )
        if (validationError != null) {
            return OAuthHttpReply(
                statusCode = 400,
                statusText = "Bad Request",
                contentType = "text/html; charset=utf-8",
                body = renderErrorHtml("Authorization Request Rejected", validationError),
                extraHeaders = NO_STORE_HEADERS
            )
        }

        val clientName = registeredClients[clientId]?.clientName ?: inferClientNameFromId(clientId)
        val nonce = "orion_nonce_${randomToken(18)}"
        pendingNonces[nonce] = PendingConsentNonce(
            nonce = nonce,
            clientId = clientId,
            clientName = clientName,
            redirectUri = redirectUri,
            codeChallenge = codeChallenge,
            state = state,
            scope = scope,
            resource = resource,
            expiresAtMs = System.currentTimeMillis() + CONSENT_TTL_MS
        )

        val html = renderConsentHtml(
            nonce = nonce,
            clientName = clientName,
            scope = scope,
            resource = resource,
            errorMessage = null
        )
        return OAuthHttpReply(
            statusCode = 200,
            statusText = "OK",
            contentType = "text/html; charset=utf-8",
            body = html,
            extraHeaders = NO_STORE_HEADERS + mapOf(
                "Content-Security-Policy" to "default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; frame-ancestors 'none'"
            )
        )
    }

    fun handleAuthorizePost(rawBody: String, contentType: String): OAuthHttpReply {
        pruneExpired()
        val params = parseBodyParams(rawBody, contentType)
        val nonce = params["form_nonce"].orEmpty().trim()
        val action = params["action"].orEmpty().trim().lowercase()
        val suppliedToken = params["pairing_token"].orEmpty().trim()

        val pending = pendingNonces[nonce]
        if (pending == null || System.currentTimeMillis() > pending.expiresAtMs) {
            pendingNonces.remove(nonce)
            return OAuthHttpReply(
                statusCode = 400,
                statusText = "Bad Request",
                contentType = "text/html; charset=utf-8",
                body = renderErrorHtml(
                    "Authorization Session Expired",
                    "This OAuth consent request has expired. Please restart connection from your AI app."
                ),
                extraHeaders = NO_STORE_HEADERS
            )
        }

        if (action == "deny") {
            pendingNonces.remove(nonce)
            val redirectTarget = appendQueryParams(
                pending.redirectUri,
                buildMap {
                    put("error", "access_denied")
                    put("error_description", "Device owner denied access")
                    if (pending.state.isNotEmpty()) put("state", pending.state)
                }
            )
            return redirectReply(redirectTarget)
        }

        val expectedPairingToken = pairingTokenProvider().trim()
        if (!constantTimeEquals(suppliedToken, expectedPairingToken)) {
            val attempts = synchronized(pending) {
                pending.failedAttempts += 1
                pending.failedAttempts
            }
            if (attempts >= MAX_CONSENT_ATTEMPTS) {
                pendingNonces.remove(nonce)
                return OAuthHttpReply(
                    statusCode = 429,
                    statusText = "Too Many Requests",
                    contentType = "text/html; charset=utf-8",
                    body = renderErrorHtml(
                        "Authorization Session Locked",
                        "Too many invalid pairing token attempts. Restart authorization from your AI client."
                    ),
                    extraHeaders = NO_STORE_HEADERS
                )
            }
            return OAuthHttpReply(
                statusCode = 401,
                statusText = "Unauthorized",
                contentType = "text/html; charset=utf-8",
                body = renderConsentHtml(
                    nonce = nonce,
                    clientName = pending.clientName,
                    scope = pending.scope,
                    resource = pending.resource,
                    errorMessage = "Invalid ORION Pairing Token. Copy the current token from ORION on your Android device."
                ),
                extraHeaders = NO_STORE_HEADERS
            )
        }

        // Valid owner consent: consume nonce and mint single-use authorization code
        pendingNonces.remove(nonce)
        val code = "orion_code_${randomToken(24)}"
        authCodes[code] = IssuedAuthCode(
            code = code,
            clientId = pending.clientId,
            clientName = pending.clientName,
            redirectUri = pending.redirectUri,
            codeChallenge = pending.codeChallenge,
            scope = pending.scope,
            resource = pending.resource,
            expiresAtMs = System.currentTimeMillis() + AUTH_CODE_TTL_MS
        )

        val redirectTarget = appendQueryParams(
            pending.redirectUri,
            buildMap {
                put("code", code)
                if (pending.state.isNotEmpty()) put("state", pending.state)
            }
        )
        return redirectReply(redirectTarget)
    }

    fun handleTokenPost(rawBody: String, contentType: String, canonicalResource: String): OAuthHttpReply {
        pruneExpired()
        val params = parseBodyParams(rawBody, contentType)
        val grantType = params["grant_type"].orEmpty().trim()

        return when (grantType) {
            "authorization_code" -> exchangeAuthorizationCode(params, canonicalResource)
            "refresh_token" -> exchangeRefreshToken(params, canonicalResource)
            else -> jsonError(400, "unsupported_grant_type", "Supported grant_type values: authorization_code, refresh_token.")
        }
    }

    private fun exchangeAuthorizationCode(
        params: Map<String, String>,
        canonicalResource: String
    ): OAuthHttpReply {
        val code = params["code"].orEmpty().trim()
        val clientId = params["client_id"].orEmpty().trim()
        val redirectUri = params["redirect_uri"].orEmpty().trim()
        val codeVerifier = params["code_verifier"].orEmpty().trim()
        val requestedResource = params["resource"].orEmpty().trim()

        if (code.isEmpty() || codeVerifier.isEmpty()) {
            return jsonError(400, "invalid_request", "Missing required code or PKCE code_verifier.")
        }

        // Single-use atomic removal prevents code replay
        val issued = authCodes.remove(code)
            ?: return jsonError(400, "invalid_grant", "Authorization code is invalid or has already been used.")

        if (System.currentTimeMillis() > issued.expiresAtMs) {
            return jsonError(400, "invalid_grant", "Authorization code has expired.")
        }
        if (clientId.isNotEmpty() && clientId != issued.clientId) {
            return jsonError(400, "invalid_grant", "client_id does not match authorization code.")
        }
        if (redirectUri.isNotEmpty() && redirectUri != issued.redirectUri) {
            return jsonError(400, "invalid_grant", "redirect_uri does not match authorization request.")
        }
        if (requestedResource.isNotEmpty() && !resourcesMatch(requestedResource, issued.resource)) {
            return jsonError(400, "invalid_target", "Requested resource does not match authorized audience.")
        }
        if (!verifyPkceS256(codeVerifier, issued.codeChallenge)) {
            return jsonError(400, "invalid_grant", "PKCE S256 code_verifier verification failed.")
        }

        return issueTokenPairResponse(
            clientId = issued.clientId,
            clientName = issued.clientName,
            scope = issued.scope,
            resource = issued.resource.ifBlank { canonicalResource }
        )
    }

    private fun exchangeRefreshToken(
        params: Map<String, String>,
        canonicalResource: String
    ): OAuthHttpReply {
        val refreshToken = params["refresh_token"].orEmpty().trim()
        val clientId = params["client_id"].orEmpty().trim()
        if (refreshToken.isEmpty()) {
            return jsonError(400, "invalid_request", "Missing refresh_token.")
        }
        val tokenHash = sha256Base64Url(refreshToken)
        val reusedEntry = usedRefreshTokenHashes[tokenHash]
        if (reusedEntry != null) {
            revokeClientTokens(reusedEntry.first)
            return jsonError(400, "invalid_grant", "Refresh token reuse detected. Client session revoked.")
        }
        val existing = refreshTokens.remove(refreshToken)
            ?: return jsonError(400, "invalid_grant", "Refresh token is invalid or revoked.")
        if (System.currentTimeMillis() > existing.expiresAtMs) {
            return jsonError(400, "invalid_grant", "Refresh token has expired.")
        }
        if (clientId.isNotEmpty() && clientId != existing.clientId) {
            return jsonError(400, "invalid_grant", "client_id does not match refresh token.")
        }
        usedRefreshTokenHashes[tokenHash] = existing.clientId to existing.expiresAtMs

        return issueTokenPairResponse(
            clientId = existing.clientId,
            clientName = existing.clientName,
            scope = existing.scope,
            resource = existing.resource.ifBlank { canonicalResource }
        )
    }

    private fun issueTokenPairResponse(
        clientId: String,
        clientName: String,
        scope: String,
        resource: String
    ): OAuthHttpReply {
        val now = System.currentTimeMillis()
        val newAccess = "orion_oauth_${randomToken(28)}"
        val newRefresh = "orion_ref_${randomToken(28)}"

        accessTokens[newAccess] = IssuedAccessToken(
            token = newAccess,
            clientId = clientId,
            clientName = clientName,
            scope = scope,
            resource = resource,
            issuedAtMs = now,
            expiresAtMs = now + ACCESS_TOKEN_TTL_MS
        )
        refreshTokens[newRefresh] = IssuedRefreshToken(
            token = newRefresh,
            clientId = clientId,
            clientName = clientName,
            scope = scope,
            resource = resource,
            expiresAtMs = now + REFRESH_TOKEN_TTL_MS
        )

        val payload = linkedMapOf<String, Any>(
            "access_token" to newAccess,
            "token_type" to "Bearer",
            "expires_in" to (ACCESS_TOKEN_TTL_MS / 1000L),
            "refresh_token" to newRefresh,
            "scope" to scope
        )
        return OAuthHttpReply(
            statusCode = 200,
            statusText = "OK",
            contentType = "application/json; charset=utf-8",
            body = mapAdapter.toJson(payload),
            extraHeaders = NO_STORE_HEADERS
        )
    }

    fun handleRevokePost(rawBody: String, contentType: String): OAuthHttpReply {
        val params = parseBodyParams(rawBody, contentType)
        val token = params["token"].orEmpty().trim()
        if (token.isNotEmpty()) {
            accessTokens.remove(token)
            refreshTokens.remove(token)
        }
        return OAuthHttpReply(
            statusCode = 200,
            statusText = "OK",
            contentType = "application/json; charset=utf-8",
            body = """{"revoked":true}""",
            extraHeaders = NO_STORE_HEADERS
        )
    }

    /**
     * Validates an incoming OAuth 2.1 Bearer access token and verifies RFC 8707 audience match.
     */
    fun verifyAccessToken(bearerToken: String, expectedResource: String): VerifiedOAuthSession? {
        if (!bearerToken.startsWith("orion_oauth_")) return null
        pruneExpired()
        val record = accessTokens[bearerToken] ?: return null
        if (!constantTimeEquals(record.token, bearerToken)) return null
        if (System.currentTimeMillis() > record.expiresAtMs) {
            accessTokens.remove(bearerToken)
            return null
        }
        if (record.resource.isNotBlank() && expectedResource.isNotBlank() &&
            !resourcesMatch(record.resource, expectedResource)
        ) {
            return null
        }
        return VerifiedOAuthSession(
            clientId = record.clientId,
            clientName = record.clientName,
            scope = record.scope
        )
    }

    fun revokeClientTokens(clientId: String) {
        accessTokens.entries.removeIf { it.value.clientId == clientId }
        refreshTokens.entries.removeIf { it.value.clientId == clientId }
    }

    fun revokeAllTokens() {
        pendingNonces.clear()
        authCodes.clear()
        accessTokens.clear()
        refreshTokens.clear()
        usedRefreshTokenHashes.clear()
    }

    fun activeAccessTokenCount(): Int {
        pruneExpired()
        return accessTokens.size
    }

    fun activeClientsSnapshot(): List<OAuthClientSnapshot> {
        pruneExpired()
        return accessTokens.values
            .sortedByDescending { it.issuedAtMs }
            .map {
                OAuthClientSnapshot(
                    clientId = it.clientId,
                    clientName = it.clientName,
                    scope = it.scope,
                    expiresAtMs = it.expiresAtMs
                )
            }
    }

    private fun validateAuthorizeRequest(
        responseType: String,
        clientId: String,
        redirectUri: String,
        codeChallenge: String,
        codeChallengeMethod: String
    ): String? {
        if (responseType != "code") {
            return "Only response_type=code is supported by OAuth 2.1."
        }
        if (clientId.isBlank()) {
            return "Missing client_id."
        }
        if (redirectUri.isBlank() || !isAllowedRedirectUri(redirectUri)) {
            return "redirect_uri is missing or not allowed by ORION's trusted AI connector policy."
        }
        val registered = registeredClients[clientId]
        if (registered != null && redirectUri !in registered.redirectUris) {
            return "redirect_uri does not match the URI registered for this client_id."
        }
        if (codeChallenge.length < 32) {
            return "OAuth 2.1 requires a valid PKCE code_challenge."
        }
        if (!codeChallengeMethod.equals("S256", ignoreCase = true)) {
            return "OAuth 2.1 requires code_challenge_method=S256."
        }
        return null
    }

    private fun pruneExpired(nowMs: Long = System.currentTimeMillis()) {
        pendingNonces.entries.removeIf { nowMs > it.value.expiresAtMs }
        authCodes.entries.removeIf { nowMs > it.value.expiresAtMs }
        accessTokens.entries.removeIf { nowMs > it.value.expiresAtMs }
        refreshTokens.entries.removeIf { nowMs > it.value.expiresAtMs }
        usedRefreshTokenHashes.entries.removeIf { nowMs > it.value.second }
    }

    private fun parseBodyParams(rawBody: String, contentType: String): Map<String, String> {
        val trimmed = rawBody.trim()
        if (trimmed.isEmpty()) return emptyMap()
        if (contentType.contains("application/json", ignoreCase = true) || trimmed.startsWith("{")) {
            val map = runCatching { mapAdapter.fromJson(trimmed) }.getOrNull().orEmpty()
            return map.mapNotNull { (k, v) ->
                val str = v?.toString()?.trim()
                if (str != null) k to str else null
            }.toMap()
        }
        return trimmed.split("&").mapNotNull { pair ->
            val eq = pair.indexOf('=')
            if (eq > 0) {
                val key = runCatching { URLDecoder.decode(pair.substring(0, eq), "UTF-8") }.getOrDefault(pair.substring(0, eq))
                val value = runCatching { URLDecoder.decode(pair.substring(eq + 1), "UTF-8") }.getOrDefault(pair.substring(eq + 1))
                key to value
            } else null
        }.toMap()
    }

    private fun jsonError(statusCode: Int, error: String, description: String): OAuthHttpReply {
        val body = mapAdapter.toJson(
            linkedMapOf("error" to error, "error_description" to description)
        )
        return OAuthHttpReply(
            statusCode = statusCode,
            statusText = if (statusCode == 401) "Unauthorized" else "Bad Request",
            contentType = "application/json; charset=utf-8",
            body = body,
            extraHeaders = NO_STORE_HEADERS
        )
    }

    private fun redirectReply(location: String): OAuthHttpReply = OAuthHttpReply(
        statusCode = 302,
        statusText = "Found",
        contentType = "text/plain; charset=utf-8",
        body = "Redirecting...",
        extraHeaders = NO_STORE_HEADERS + mapOf("Location" to location)
    )

    private fun renderConsentHtml(
        nonce: String,
        clientName: String,
        scope: String,
        resource: String,
        errorMessage: String?
    ): String {
        val safeClient = escapeHtml(clientName)
        val safeScope = escapeHtml(scope)
        val safeResource = escapeHtml(resource)
        val safeNonce = escapeHtml(nonce)
        val errorHtml = if (!errorMessage.isNullOrBlank()) {
            """<div class="err">${escapeHtml(errorMessage)}</div>"""
        } else {
            ""
        }
        return """
            <!doctype html>
            <html lang="en">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width,initial-scale=1" />
              <title>Authorize ORION MCP</title>
              <style>
                body{font-family:system-ui,-apple-system,sans-serif;background:#080D18;color:#EEF4FF;margin:0;padding:24px;display:flex;justify-content:center}
                .card{max-width:440px;width:100%;background:#10192B;border:1px solid #243656;border-radius:18px;padding:24px;box-sizing:border-box}
                h1{margin:0 0 8px;font-size:20px;color:#5CE1E6}
                p{margin:0 0 14px;font-size:14px;color:#AFC0DC;line-height:1.45}
                .meta{background:#0B1220;border:1px solid #1E2E4D;border-radius:12px;padding:12px;margin-bottom:16px;font-size:13px;word-break:break-all}
                .meta div{margin-bottom:6px}.meta div:last-child{margin-bottom:0}
                label{display:block;font-size:13px;margin-bottom:6px;color:#D8E4FA}
                input[type=password]{width:100%;padding:12px;border-radius:10px;border:1px solid #2D436B;background:#080D18;color:#FFF;box-sizing:border-box;font-size:14px;margin-bottom:14px}
                .err{background:#3A1420;border:1px solid #EF4444;color:#FECACA;border-radius:10px;padding:10px;font-size:13px;margin-bottom:14px}
                .row{display:flex;gap:10px}
                button{flex:1;padding:12px;border-radius:12px;border:0;font-weight:600;font-size:14px;cursor:pointer}
                .approve{background:#2563EB;color:#FFF}
                .deny{background:#1F2B44;color:#CBD5E1;border:1px solid #334155}
              </style>
            </head>
            <body>
              <div class="card">
                <h1>Authorize ORION Android MCP</h1>
                <p><strong>$safeClient</strong> is requesting OAuth 2.1 access to your ORION Android MCP server.</p>
                <div class="meta">
                  <div><strong>Endpoint:</strong> $safeResource</div>
                  <div><strong>Scopes:</strong> $safeScope</div>
                </div>
                $errorHtml
                <form method="POST" action="/oauth/authorize">
                  <input type="hidden" name="form_nonce" value="$safeNonce" />
                  <label for="pairing_token">ORION Pairing Token (from ORION app)</label>
                  <input id="pairing_token" name="pairing_token" type="password" autocomplete="off" placeholder="orion_mcp_..." required />
                  <div class="row">
                    <button class="deny" type="submit" name="action" value="deny" formnovalidate>Deny</button>
                    <button class="approve" type="submit" name="action" value="approve">Approve Connection</button>
                  </div>
                </form>
              </div>
            </body>
            </html>
        """.trimIndent()
    }

    private fun renderErrorHtml(title: String, detail: String): String = """
        <!doctype html>
        <html lang="en"><head><meta charset="utf-8"/><title>${escapeHtml(title)}</title>
        <style>body{font-family:system-ui,sans-serif;background:#080D18;color:#EEF4FF;padding:28px}.box{max-width:440px;margin:0 auto;background:#10192B;border:1px solid #EF4444;border-radius:16px;padding:20px}h2{margin:0 0 8px;color:#FCA5A5}p{margin:0;color:#CBD5E1;font-size:14px}</style>
        </head><body><div class="box"><h2>${escapeHtml(title)}</h2><p>${escapeHtml(detail)}</p></div></body></html>
    """.trimIndent()

    companion object {
        private const val CONSENT_TTL_MS = 10 * 60_000L
        private const val AUTH_CODE_TTL_MS = 5 * 60_000L
        private const val ACCESS_TOKEN_TTL_MS = 60 * 60_000L
        private const val REFRESH_TOKEN_TTL_MS = 24 * 60 * 60_000L
        private const val MAX_CONSENT_ATTEMPTS = 5
        private const val MAX_REGISTERED_CLIENTS = 500

        private fun sha256Base64Url(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(input.toByteArray(StandardCharsets.UTF_8))
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
        }

        private val NO_STORE_HEADERS = mapOf(
            "Cache-Control" to "no-store",
            "Pragma" to "no-cache"
        )

        private val TRUSTED_REDIRECT_HOSTS = setOf(
            "chatgpt.com",
            "chat.openai.com",
            "platform.openai.com",
            "claude.ai",
            "claude.com",
            "www.claude.ai",
            "www.claude.com",
            "console.anthropic.com",
            "gemini.google.com",
            "aistudio.google.com",
            "localhost",
            "127.0.0.1",
            "orion.open",
            "orion.nirexion.dev"
        )

        fun isAllowedRedirectUri(rawUri: String): Boolean {
            val uri = runCatching { URI(rawUri.trim()) }.getOrNull() ?: return false
            val scheme = uri.scheme?.lowercase().orEmpty()
            val host = uri.host?.lowercase().orEmpty()
            if (host.isBlank()) return false
            if (host !in TRUSTED_REDIRECT_HOSTS) return false
            return when (host) {
                "localhost", "127.0.0.1", "orion.open" -> scheme == "http" || scheme == "https"
                else -> scheme == "https"
            }
        }

        fun verifyPkceS256(codeVerifier: String, expectedChallenge: String): Boolean {
            if (codeVerifier.length < 43 || codeVerifier.length > 128) return false
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(codeVerifier.toByteArray(StandardCharsets.US_ASCII))
            val computed = Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
            return constantTimeEquals(computed, expectedChallenge)
        }

        fun computePkceS256Challenge(codeVerifier: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(codeVerifier.toByteArray(StandardCharsets.US_ASCII))
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
        }

        fun constantTimeEquals(a: String, b: String): Boolean {
            if (a.isEmpty() || b.isEmpty()) return false
            return MessageDigest.isEqual(
                a.toByteArray(StandardCharsets.UTF_8),
                b.toByteArray(StandardCharsets.UTF_8)
            )
        }

        private fun resourcesMatch(a: String, b: String): Boolean {
            val normA = a.trim().trimEnd('/').lowercase()
            val normB = b.trim().trimEnd('/').lowercase()
            if (normA == normB) return true
            // Allow matching root origin against /mcp canonical endpoint
            return normA.removeSuffix("/mcp") == normB.removeSuffix("/mcp")
        }

        private fun inferClientNameFromId(clientId: String): String {
            val lower = clientId.lowercase()
            return when {
                lower.contains("openai") || lower.contains("chatgpt") -> "ChatGPT Connector"
                lower.contains("claude") || lower.contains("anthropic") -> "Claude Connector"
                lower.contains("gemini") || lower.contains("google") -> "Gemini Connector"
                else -> "OAuth MCP Client"
            }
        }

        private fun randomToken(numBytes: Int): String {
            val bytes = ByteArray(numBytes)
            SecureRandom().nextBytes(bytes)
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }

        private fun appendQueryParams(baseUri: String, params: Map<String, String>): String {
            val sep = if (baseUri.contains('?')) "&" else "?"
            val encoded = params.entries.joinToString("&") { (k, v) ->
                "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
            }
            return "$baseUri$sep$encoded"
        }

        fun escapeHtml(input: String): String = buildString(input.length) {
            input.forEach { ch ->
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&#39;")
                    else -> append(ch)
                }
            }
        }
    }
}
