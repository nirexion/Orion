import assert from "node:assert/strict";
import test from "node:test";
import { AuditService } from "../dist/audit/auditService.js";
import { ApprovalQueue } from "../dist/approvals/approvalQueue.js";
import { AuditStore } from "../dist/audit/auditStore.js";
import { AuthenticationService } from "../dist/auth/authenticationService.js";
import { DeviceWsHub } from "../dist/bridge/wsHub.js";
import { CommandRouter } from "../dist/router/commandRouter.js";
import { ReplayProtector, SlidingWindowRateLimiter } from "../dist/security/guards.js";
import { DeviceSessionService } from "../dist/sessions/deviceSessionService.js";

test("AuthenticationService hashes passwords, enforces pairing single-use, and supports immediate revocation", () => {
  const auth = new AuthenticationService({
    issuer: "https://orion.test",
    signingSecret: "test-secret-0123456789abcdef0123456789",
    pairingTtlMs: 60_000,
  });

  const reg = auth.registerUser({ email: "Owner@Example.com", password: "StrongPassword!1", displayName: "Owner" });
  assert.equal(reg.user.email, "owner@example.com");
  assert.ok(reg.access_token);
  assert.equal(auth.verifyUserToken(reg.access_token).sub, reg.user.userId);

  assert.throws(() => auth.authenticateUser({ email: "owner@example.com", password: "wrong-password" }), /INVALID_CREDENTIALS/);
  const login = auth.authenticateUser({ email: "owner@example.com", password: "StrongPassword!1" });
  assert.equal(login.user.userId, reg.user.userId);

  // Pairing flow
  const pairing = auth.createPairingSession(reg.user.userId, { deviceName: "Pixel Test" });
  assert.throws(
    () =>
      auth.completePairingSession({
        pairingId: pairing.pairingId,
        pairingCode: "XXXX-YYYY",
        challengeNonce: pairing.challengeNonce,
      }),
    /INVALID_PAIRING_CODE/
  );

  const paired = auth.completePairingSession({
    pairingId: pairing.pairingId,
    pairingCode: pairing.pairingCode,
    challengeNonce: pairing.challengeNonce,
    model: "Pixel 9",
    androidVersion: "15",
  });
  assert.equal(paired.device.status, "paired");
  const deviceClaims = auth.verifyDeviceToken(paired.access_token);
  assert.equal(deviceClaims.did, paired.device.deviceId);

  // Single-use pairing consumption blocks replay
  assert.throws(
    () =>
      auth.completePairingSession({
        pairingId: pairing.pairingId,
        pairingCode: pairing.pairingCode,
        challengeNonce: pairing.challengeNonce,
      }),
    /INVALID_PAIRING_SESSION/
  );

  // Refresh rotation & reuse detection
  const rotated = auth.refreshDeviceToken(paired.refresh_token);
  assert.ok(rotated.access_token);
  assert.throws(() => auth.refreshDeviceToken(paired.refresh_token), /REFRESH_TOKEN_REUSED/);

  // Reused refresh token revoked device immediately
  assert.throws(() => auth.verifyDeviceToken(rotated.access_token), /DEVICE_REVOKED/);

  // Per-token JTI revocation
  auth.revokeTokenByJti(login.jti);
  assert.throws(() => auth.verifyUserToken(login.access_token), /TOKEN_REVOKED/);
});

test("DeviceSessionService tracks reconnects, ignores stale disconnects, and evicts stale heartbeats", () => {
  const sessions = new DeviceSessionService({ heartbeatTimeoutMs: 1000 });
  const s1 = sessions.registerConnected({ userId: "u1", deviceId: "d1", connectionId: "c1", nowMs: 1000 });
  assert.equal(s1.status, "online");
  assert.equal(s1.reconnectCount, 0);

  // Fast reconnect supersedes c1 with c2
  const s2 = sessions.registerConnected({ userId: "u1", deviceId: "d1", connectionId: "c2", nowMs: 1500 });
  assert.equal(s2.reconnectCount, 1);

  // Late close from c1 must NOT mark c2 offline
  assert.equal(sessions.markDisconnected("u1", "d1", "c1", "OLD_SOCKET", 1600), false);
  assert.equal(sessions.getSession("u1", "d1")?.status, "online");

  // Heartbeat keeps session fresh
  sessions.recordHeartbeat("u1", "d1", 42, 2200);
  assert.equal(sessions.getSession("u1", "d1")?.lastLatencyMs, 42);
  assert.equal(sessions.pruneStaleSessions(2500).length, 0);

  // Exceeding timeout evicts session
  const stale = sessions.pruneStaleSessions(5000);
  assert.equal(stale.length, 1);
  assert.equal(sessions.getSession("u1", "d1")?.status, "offline");
  assert.equal(sessions.getSession("u1", "d1")?.disconnectReason, "HEARTBEAT_TIMEOUT");
});

test("ReplayProtector and SlidingWindowRateLimiter enforce strict bounds", () => {
  const replay = new ReplayProtector({ windowMs: 10_000 });
  const now = 100_000;
  assert.deepEqual(replay.validateAndConsume("scopeA", "nonce-123456", now, now), { ok: true });
  assert.deepEqual(replay.validateAndConsume("scopeA", "nonce-123456", now, now), {
    ok: false,
    code: "REPLAY_DETECTED",
  });
  assert.deepEqual(replay.validateAndConsume("scopeA", "nonce-fresh99", now - 60_000, now), {
    ok: false,
    code: "TIMESTAMP_OUT_OF_WINDOW",
  });
  assert.deepEqual(replay.validateAndConsume("scopeA", "short", now, now), {
    ok: false,
    code: "INVALID_NONCE",
  });

  const rl = new SlidingWindowRateLimiter({ windowMs: 1000 });
  assert.equal(rl.allow("k", 2, 1000), true);
  assert.equal(rl.allow("k", 2, 1100), true);
  assert.equal(rl.allow("k", 2, 1200), false);
  assert.equal(rl.allow("k", 2, 2200), true);
});

test("CommandRouter blocks unknown shell tools, enforces replay protection, and records metadata-only audit", async () => {
  const auditService = new AuditService(new AuditStore());
  const router = new CommandRouter({
    wsHub: new DeviceWsHub(),
    approvals: new ApprovalQueue(60_000),
    audit: auditService.baseStore,
    auditService,
    defaultTimeoutMs: 500,
    rateLimitPerMin: 10,
  });

  const claims = {
    sub: "u1",
    cid: "cli1",
    cname: "Test Client",
    gid: "g1",
    did: "d1",
    scopes: ["device:read", "device:actions"],
    typ: "mcp_access",
    iat: Math.floor(Date.now() / 1000),
    exp: Math.floor(Date.now() / 1000) + 900,
  };

  // No arbitrary remote shell execution
  const shellRes = await router.execute(claims, "system.exec_shell", { cmd: "rm -rf /" });
  assert.equal(shellRes.ok, false);
  assert.equal(shellRes.errorCode, "UNKNOWN_TOOL");

  // Extra spoofed field blocked by .strict()
  const spoofRes = await router.execute(claims, "device.get_status", { approved: true });
  assert.equal(spoofRes.ok, false);
  assert.equal(spoofRes.errorCode, "INVALID_ARGUMENTS");

  // Replay protection
  const nonce = "uniq-nonce-0001";
  const ts = Date.now();
  await router.execute(claims, "device.get_status", {}, { nonce, timestampMs: ts });
  const replayRes = await router.execute(claims, "device.get_status", {}, { nonce, timestampMs: ts });
  assert.equal(replayRes.ok, false);
  assert.equal(replayRes.errorCode, "REPLAY_DETECTED");

  // Command status tracked
  const tracked = router.getCommandStatus("u1", replayRes.commandId);
  assert.equal(tracked?.errorCode, "REPLAY_DETECTED");

  const summary = auditService.summarizeSecurity("u1");
  assert.equal(summary.replayBlockedCount, 1);
  assert.ok(summary.blockedPolicyCount >= 3);
});
