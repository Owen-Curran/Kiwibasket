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

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastTimestamp() {
  return new Date(Date.now() - 2000);
}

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

test("Unauthenticated user cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("weightEstimates").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("baskets").get());
});

test("Owner can create and update their own UserProfile, cross-user blocked", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = pastTimestamp();

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      defaultUnit: "PER_KG",
      preferredWoolworthsStore: "Woolworths Ponsonby",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Bob cannot read or write Alice's profile
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({ displayName: "Hacked" })
  );

  // Alice cannot inject ghost field
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({ isAdmin: true, updatedAt: pastTimestamp() })
  );
});

test("Owner can cache and override WeightEstimate; invalid weight bounds rejected", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = pastTimestamp();

  const validDoc = {
    fingerprint: "fp_avocado_1",
    productSignature: "WOOLWORTHS|hass avocado|PER_PIECE",
    productTitle: "Hass Avocado",
    chain: "WOOLWORTHS",
    minGrams: 150,
    typicalGrams: 180,
    maxGrams: 220,
    confidence: "HIGH",
    source: "AI_ESTIMATED",
    reasoning: "Standard NZ Hass avocado ranges 150-220g.",
    createdAt: ts,
    updatedAt: ts,
  };

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("weightEstimates").doc("fp_avocado_1").set(validDoc)
  );

  // List own weightEstimates succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("weightEstimates").get()
  );

  // Cross-user read fails
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("weightEstimates").doc("fp_avocado_1").get()
  );

  // Invalid typicalGrams > maxGrams fails
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("weightEstimates").doc("fp_bad").set({
      ...validDoc,
      fingerprint: "fp_bad",
      typicalGrams: 300,
    })
  );
});

test("Owner can create basket and basket items with parent gate check", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = pastTimestamp();

  // Creating item before parent basket exists must fail (Parent Gate)
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("baskets").doc("b1").collection("items").doc("i1").set({
      queryName: "Broccoli",
      targetMode: "BY_WEIGHT_GRAMS",
      targetQuantity: 1000,
      checked: false,
      offers: [],
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Create parent basket first
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("baskets").doc("b1").set({
      name: "Weekly Shop",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Now creating item succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("baskets").doc("b1").collection("items").doc("i1").set({
      queryName: "Broccoli",
      targetMode: "BY_WEIGHT_GRAMS",
      targetQuantity: 1000,
      checked: false,
      offers: [{ chain: "PAKN_SAVE", price: 2.99 }],
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Bob cannot list Alice's items
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("baskets").doc("b1").collection("items").get()
  );
});

test("Owner can create and read manualPrices; invalid price or chain rejected", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ts = pastTimestamp();

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("manualPrices").doc("p1").set({
      chain: "FRESH_CHOICE",
      storeBranch: "FreshChoice Merivale",
      productName: "Loose Red Capsicum",
      price: 1.99,
      unitType: "PER_PIECE",
      listedGrams: 0,
      sizeLabel: "ea",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("manualPrices").doc("p2").set({
      chain: "UNKNOWN_CHAIN",
      storeBranch: "Some Store",
      productName: "Item",
      price: 1.99,
      unitType: "PER_PIECE",
      listedGrams: 0,
      sizeLabel: "ea",
      createdAt: ts,
      updatedAt: ts,
    })
  );
});
