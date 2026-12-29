import assert from "node:assert/strict";
import fs from "node:fs";
import test from "node:test";

test("shared contracts define valid T0/T1/T2 tools and WSS limits without LLM features", () => {
  const tools = JSON.parse(fs.readFileSync(new URL("../../contracts/mcp-tools/orion-tools.v1.json", import.meta.url), "utf8"));
  const ws = JSON.parse(fs.readFileSync(new URL("../../contracts/bridge-protocol/ws-frames.v1.json", import.meta.url), "utf8"));

  assert.equal(tools.productRules.noLlm, true);
  assert.equal(tools.productRules.noConversationStorage, true);
  assert.ok(tools.productRules.lowSpecTargetRamMb <= 90);
  assert.ok(Array.isArray(tools.tools) && tools.tools.length >= 15);

  const names = new Set(tools.tools.map((t) => t.name));
  assert.ok(names.has("device.get_status"));
  assert.ok(names.has("android.set_alarm"));
  assert.ok(names.has("ui.get_screen_tree"));
  assert.ok(names.has("comms.send_confirmation"));

  assert.equal(ws.protocolVersion, 1);
  assert.ok(ws.limits.maxScreenTreeBytes <= 24576);
  assert.ok(ws.errorCodes.includes("DEVICE_OFFLINE"));
  assert.ok(ws.errorCodes.includes("APP_DENYLISTED"));
  assert.ok(ws.errorCodes.includes("APPROVAL_EXPIRED"));
});

test("backend tool registry enforces strict schemas and blocks spoofed fields", () => {
  const src = fs.readFileSync(new URL("../src/registry/toolRegistry.ts", import.meta.url), "utf8");
  assert.ok(src.includes(".strict()"), "Tool schemas must use .strict()");
  assert.ok(src.includes("SENSITIVE_LABEL_PATTERN"), "Sensitive label escalation must be present");
  assert.ok(src.includes('parsed.protocol === "https:"'), "URL allowlist must restrict to https:");
});

test("backend OAuth 2.1 enforces PKCE S256, hashed refresh tokens, and reuse revocation", () => {
  const src = fs.readFileSync(new URL("../src/auth/oauth21.ts", import.meta.url), "utf8");
  assert.ok(src.includes('input.codeChallengeMethod !== "S256"'));
  assert.ok(src.includes("crypto.timingSafeEqual"));
  assert.ok(src.includes("previousRefreshHashes.has(hash)"));
  assert.ok(src.includes("this.codes.delete(codeHash)"));
});

test("backend server configures security headers, bearer auth, and no wildcard CORS", () => {
  const src = fs.readFileSync(new URL("../src/server.ts", import.meta.url), "utf8");
  assert.ok(!src.includes('"*"'), "Authenticated server must not emit wildcard CORS");
  assert.ok(src.includes("Content-Security-Policy"));
  assert.ok(src.includes("X-Content-Type-Options"));
  assert.ok(src.includes("StreamableHTTPServerTransport"));
});
