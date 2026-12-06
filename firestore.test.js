const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_driver_1";
const BOB_UID = "bob_driver_2";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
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

function buildDeliveryPayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    address: "Via Roma 42, 20121 Milano MI",
    recipientName: "Mario Rossi",
    notes: "Citofono 3B",
    latitude: 45.4642,
    longitude: 9.19,
    status: "PENDING",
    routeOrder: 0,
    distanceFromPrevKm: 2.4,
    dateKey: "2026-12-06",
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function buildDailyStatsPayload(uid, dateKey = "2026-12-06", overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    dateKey,
    workSeconds: 3600,
    totalDistanceKm: 18.5,
    completedCount: 4,
    shiftActive: true,
    shiftStartedEpochMs: Date.now() - 60000,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

test("Unauthenticated users cannot read or write deliveries or daily_stats", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("deliveries").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("deliveries")
      .doc("stop_1")
      .set(buildDeliveryPayload(ALICE_UID))
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("daily_stats").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("daily_stats")
      .doc("2026-12-06")
      .set(buildDailyStatsPayload(ALICE_UID))
  );
});

test("Cross-user access is denied for deliveries and daily_stats", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db
      .collection("users")
      .doc(BOB_UID)
      .collection("deliveries")
      .doc("bob_stop")
      .set(buildDeliveryPayload(BOB_UID));
    await db
      .collection("users")
      .doc(BOB_UID)
      .collection("daily_stats")
      .doc("2026-12-06")
      .set(buildDailyStatsPayload(BOB_UID));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("deliveries")
      .doc("bob_stop")
      .get()
  );
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("deliveries").get()
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("deliveries")
      .doc("bob_stop")
      .update({ address: "Via Hijack 1", updatedAt: new Date(Date.now() - 1000) })
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("daily_stats")
      .doc("2026-12-06")
      .get()
  );
});

test("Owner can create, reorder, edit, complete, and list deliveries; terminal COMPLETED state locks updates", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const col = aliceDb.collection("users").doc(ALICE_UID).collection("deliveries");
  const docRef = col.doc("stop_1");

  // Create PENDING delivery
  await assertSucceeds(docRef.set(buildDeliveryPayload(ALICE_UID)));

  // List own deliveries (including empty/filtered subcollection)
  await assertSucceeds(col.get());

  // Reorder action
  await assertSucceeds(
    docRef.update({
      routeOrder: 1,
      distanceFromPrevKm: 3.1,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Edit details action
  await assertSucceeds(
    docRef.update({
      address: "Via Torino 15, 20123 Milano MI",
      recipientName: "Luigi Verdi",
      notes: "Piano 2",
      latitude: 45.4625,
      longitude: 9.1865,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject ghost field / @DocumentId 'id' injection
  await assertFails(
    col.doc("stop_2").set(buildDeliveryPayload(ALICE_UID, { id: "stop_2" }))
  );

  // Reject future timestamp
  await assertFails(
    col.doc("stop_3").set(
      buildDeliveryPayload(ALICE_UID, {
        createdAt: new Date(Date.now() + 60000),
      })
    )
  );

  // Complete delivery (terminal transition)
  await assertSucceeds(
    docRef.update({
      status: "COMPLETED",
      distanceFromPrevKm: 3.1,
      completedDateKey: "2026-12-06",
      completedAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Terminal state lock: subsequent updates to COMPLETED delivery must fail
  await assertFails(
    docRef.update({
      routeOrder: 5,
      distanceFromPrevKm: 1.0,
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // Owner can delete delivery
  await assertSucceeds(docRef.delete());
});

test("Owner can create, update, and read daily_stats with strict schema checks", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const statsCol = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("daily_stats");
  const statsDoc = statsCol.doc("2026-12-06");

  await assertSucceeds(statsDoc.set(buildDailyStatsPayload(ALICE_UID)));
  await assertSucceeds(statsCol.get());

  // Shift toggle update
  await assertSucceeds(
    statsDoc.update({
      workSeconds: 4200,
      shiftActive: false,
      shiftStartedEpochMs: 0,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Distance & completed count update
  await assertSucceeds(
    statsDoc.update({
      totalDistanceKm: 24.8,
      completedCount: 5,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject immutable createdAt tamper or ghost field
  await assertFails(
    statsDoc.update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    statsDoc.update({
      workSeconds: -10,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});
