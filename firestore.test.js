const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_orion_1";
const BOB_UID = "bob_orion_2";
const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated users cannot read or write any Orion collection", async () => {
  const db = testEnv.unauthenticatedContext().firestore();
  await assertFails(db.doc(`users/${ALICE_UID}`).get());
  await assertFails(db.collection(`users/${ALICE_UID}/devices`).get());
  await assertFails(db.collection(`users/${ALICE_UID}/auditLog`).get());
  await assertFails(db.collection("oauthClients").doc("client_1").get());
  await assertFails(db.collection("oauthCodes").doc("hash_1").get());
});

test("Owner can create and update user profile and toggle kill switch; cross-user blocked", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}`).set({
      userId: ALICE_UID,
      email: "alice@example.com",
      killSwitchActive: false,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}`).update({
      killSwitchActive: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject ghost field / future timestamp / cross-user access
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}`).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}`).update({
      killSwitchActive: false,
      updatedAt: new Date(Date.now() + 60000),
    })
  );
  await assertFails(bobDb.doc(`users/${ALICE_UID}`).get());
  await assertFails(bobDb.doc(`users/${ALICE_UID}`).update({ killSwitchActive: false, updatedAt: now }));
});

test("Owner can register, list, update, and delete Android devices; cross-user blocked", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/devices/dev_pixel_1`).set({
      userId: ALICE_UID,
      name: "Pixel 7a",
      platform: "android",
      osVersion: "15",
      appVersion: "1.0",
      status: "online",
      capabilities: ["device.get_status", "android.set_alarm"],
      policyVersion: 1,
      lastSeenAt: now,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Matches Kotlin repository query: users/{uid}/devices
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/devices`).get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/devices`).get());

  // Reject @DocumentId "id" key inside payload
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/devices/dev_bad_id`).set({
      id: "dev_bad_id",
      userId: ALICE_UID,
      name: "Bad",
      platform: "android",
      osVersion: "15",
      appVersion: "1.0",
      status: "online",
      capabilities: [],
      policyVersion: 1,
      lastSeenAt: now,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/devices/dev_pixel_1`).update({
      status: "paused",
      lastSeenAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertSucceeds(aliceDb.doc(`users/${ALICE_UID}/devices/dev_pixel_1`).delete());
});

test("OAuth grants are server-created; owner can read and revoke once without widening scopes", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 1000);

  // Client cannot forge grants
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/oauthGrants/grant_1`).set({
      userId: ALICE_UID,
      clientId: "chatgpt",
      clientName: "ChatGPT",
      deviceId: "dev_pixel_1",
      scopes: ["device:read"],
      status: "active",
      createdAt: now,
      lastUsedAt: now,
    })
  );

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().doc(`users/${ALICE_UID}/oauthGrants/grant_1`).set({
      userId: ALICE_UID,
      clientId: "chatgpt",
      clientName: "ChatGPT",
      deviceId: "dev_pixel_1",
      scopes: ["device:read"],
      status: "active",
      createdAt: now,
      lastUsedAt: now,
    });
  });

  // Cannot escalate scopes
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/oauthGrants/grant_1`).update({
      scopes: ["device:read", "device:sensitive"],
    })
  );

  // Can revoke cleanly
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/oauthGrants/grant_1`).update({
      status: "revoked",
      revokedAt: new Date(Date.now() - 500),
    })
  );
});

test("Pending T2 actions can only transition pending -> approved/denied once before expiry", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 1000);
  const expiresFuture = new Date(Date.now() + 120000);
  const expiresPast = new Date(Date.now() - 5000);

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().doc(`users/${ALICE_UID}/pendingActions/act_1`).set({
      userId: ALICE_UID,
      commandId: "cmd_1",
      deviceId: "dev_pixel_1",
      clientName: "Claude",
      tool: "comms.send_confirmation",
      tier: "T2",
      summary: "Tap Send in Messages",
      argsHash: "0123456789abcdef0123456789abcdef",
      status: "pending",
      createdAt: now,
      expiresAt: expiresFuture,
    });
    await ctx.firestore().doc(`users/${ALICE_UID}/pendingActions/act_expired`).set({
      userId: ALICE_UID,
      commandId: "cmd_2",
      deviceId: "dev_pixel_1",
      clientName: "Claude",
      tool: "comms.send_confirmation",
      tier: "T2",
      summary: "Expired action",
      argsHash: "0123456789abcdef0123456789abcdef",
      status: "pending",
      createdAt: now,
      expiresAt: expiresPast,
    });
  });

  // Expired action rejected
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/pendingActions/act_expired`).update({
      status: "approved",
      decidedAt: new Date(Date.now() - 100),
    })
  );

  // Valid one-time approve succeeds
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/pendingActions/act_1`).update({
      status: "approved",
      decidedAt: new Date(Date.now() - 100),
    })
  );

  // Second transition locked (terminal state)
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/pendingActions/act_1`).update({
      status: "denied",
      decidedAt: new Date(Date.now() - 50),
    })
  );
});

test("Audit log is append-only metadata-only (updates and deletes denied)", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/auditLog/evt_1`).set({
      userId: ALICE_UID,
      deviceId: "dev_pixel_1",
      clientName: "Gemini",
      tool: "device.get_status",
      tier: "T0",
      decision: "auto_run",
      ok: true,
      durationMs: 120,
      createdAt: now,
    })
  );

  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/auditLog`).get());
  await assertFails(aliceDb.doc(`users/${ALICE_UID}/auditLog/evt_1`).update({ ok: false }));
  await assertFails(aliceDb.doc(`users/${ALICE_UID}/auditLog/evt_1`).delete());
});
