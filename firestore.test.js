const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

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

test("Unauthenticated user cannot read or write personal dictionary", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const path = `users/${ALICE_UID}/personal_dictionary`;
  await assertFails(unauthDb.collection(path).get());
  await assertFails(
    unauthDb.collection(path).doc("entry_1").set({
      userId: ALICE_UID,
      word: "বাংলা",
      shortcut: "bn",
      language: "bn",
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Owner can create, read, list, update, and delete valid Kotlin-aligned entries", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const col = aliceDb.collection(`users/${ALICE_UID}/personal_dictionary`);
  const created = new Date(Date.now() - 5000);

  // List works even when empty
  await assertSucceeds(col.get());

  // Create with shortcut
  await assertSucceeds(
    col.doc("entry-1").set({
      userId: ALICE_UID,
      word: "আসসালামু আলাইকুম",
      shortcut: "asm",
      language: "bn",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Create without optional shortcut (null omitted by Kotlin filterValues)
  await assertSucceeds(
    col.doc("entry-2").set({
      userId: ALICE_UID,
      word: "Kiebord",
      language: "all",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(col.doc("entry-1").get());
  await assertSucceeds(col.get());

  // Partial update preserves userId and createdAt
  await assertSucceeds(
    col.doc("entry-1").update({
      word: "আসসালামু আলাইকুম ওয়া রাহমাতুল্লাহ",
      shortcut: "asm",
      language: "bn",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Delete succeeds
  await assertSucceeds(col.doc("entry-2").delete());
});

test("Cross-user access is denied", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context
      .firestore()
      .collection(`users/${BOB_UID}/personal_dictionary`)
      .doc("bob-1")
      .set({
        userId: BOB_UID,
        word: "Secret",
        language: "en",
        createdAt: new Date(Date.now() - 5000),
        updatedAt: new Date(Date.now() - 5000),
      });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobCol = aliceDb.collection(`users/${BOB_UID}/personal_dictionary`);

  await assertFails(bobCol.get());
  await assertFails(bobCol.doc("bob-1").get());
  await assertFails(bobCol.doc("bob-1").update({ word: "Hacked" }));
  await assertFails(bobCol.doc("bob-1").delete());
});

test("Invalid payloads, shadow fields, future timestamps, and immutable mutations are rejected", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const col = aliceDb.collection(`users/${ALICE_UID}/personal_dictionary`);
  const now = new Date(Date.now() - 1000);

  // Shadow/unexpected @DocumentId field rejected
  await assertFails(
    col.doc("bad-id-field").set({
      id: "bad-id-field",
      userId: ALICE_UID,
      word: "hello",
      language: "en",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Ghost field rejected
  await assertFails(
    col.doc("ghost").set({
      userId: ALICE_UID,
      word: "hello",
      language: "en",
      isAdmin: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Invalid language enum rejected
  await assertFails(
    col.doc("bad-lang").set({
      userId: ALICE_UID,
      word: "hello",
      language: "de",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Spoofed userId rejected
  await assertFails(
    col.doc("spoof-uid").set({
      userId: BOB_UID,
      word: "hello",
      language: "en",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Explicit null shortcut rejected (Kotlin omits nulls)
  await assertFails(
    col.doc("null-shortcut").set({
      userId: ALICE_UID,
      word: "hello",
      shortcut: null,
      language: "en",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Oversized word rejected
  await assertFails(
    col.doc("oversized").set({
      userId: ALICE_UID,
      word: "a".repeat(501),
      language: "en",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Future timestamp rejected
  await assertFails(
    col.doc("future-ts").set({
      userId: ALICE_UID,
      word: "hello",
      language: "en",
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Immutable createdAt change on update rejected
  await assertSucceeds(
    col.doc("valid-1").set({
      userId: ALICE_UID,
      word: "hello",
      language: "en",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertFails(
    col.doc("valid-1").update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );
});
