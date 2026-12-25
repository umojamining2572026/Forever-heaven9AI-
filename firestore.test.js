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
const CHARLIE_UID = "charlie_789";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastDate(offsetMs = 2000) {
  return new Date(Date.now() - offsetMs);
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

test("Unauthenticated users cannot read or write any collection", async () => {
  const db = testEnv.unauthenticatedContext().firestore();
  const ts = pastDate();

  await assertFails(db.collection("users").doc(ALICE_UID).get());
  await assertFails(
    db.collection("users").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "Alice",
      createdAt: ts,
      updatedAt: ts,
      lastSeen: ts,
    })
  );
  await assertFails(db.collection("phoneDirectory").doc("25779000001").get());
  await assertFails(db.collection("directChats").get());
});

test("User profile: owner CRUD works, cross-user read and list are blocked", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = pastDate(10000);
  const updated = pastDate(1000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "Alice Architect",
      email: "alice@example.com",
      phoneNumber: "+25779000001",
      createdAt: created,
      updatedAt: created,
      lastSeen: created,
    })
  );

  // Owner read & partial update
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).get());
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Alice Pro",
      updatedAt: updated,
      lastSeen: updated,
    })
  );

  // Cross-user read & listing denied (PII isolation)
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").get());
  await assertFails(aliceDb.collection("users").get());

  // Ghost field & future timestamp denied
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: updated,
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Future Alice",
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

test("Phone directory: exact GET allowed for signed-in users, LIST denied, owner-only write", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = pastDate();

  await assertSucceeds(
    aliceDb.collection("phoneDirectory").doc("25779000001").set({
      userId: ALICE_UID,
      displayName: "Alice Architect",
      phoneNumber: "+25779000001",
      updatedAt: ts,
    })
  );

  // Exact lookup succeeds
  await assertSucceeds(bobDb.collection("phoneDirectory").doc("25779000001").get());
  // Enumeration denied
  await assertFails(bobDb.collection("phoneDirectory").get());
  // Hijack denied
  await assertFails(
    bobDb.collection("phoneDirectory").doc("25779000001").set({
      userId: BOB_UID,
      displayName: "Fake",
      phoneNumber: "+25779000001",
      updatedAt: ts,
    })
  );
  await assertFails(
    bobDb.collection("phoneDirectory").doc("25779000001").update({
      displayName: "Hijacked",
      updatedAt: ts,
    })
  );
});

test("AI workspace: conversations, messages, modules, and tasks are strictly owner-scoped", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = pastDate(10000);
  const updated = pastDate(1000);

  // Conversation
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("conversations")
      .doc("conv_1")
      .set({
        title: "Build Payment Pipeline",
        lastMessage: "Ready",
        createdAt: created,
        updatedAt: created,
      })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("conversations").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("conversations").get()
  );

  // Message
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("conversations")
      .doc("conv_1")
      .collection("messages")
      .doc("msg_1")
      .set({
        role: "assistant",
        text: "Module saved cleanly.",
        model: "gemini-4-hydrogen",
        status: "delivered",
        toolCalls: ["save_dynamic_module(invoice-parser)"],
        codeBlocks: [{ language: "kotlin", code: "fun parse() = Unit" }],
        createdAt: created,
        updatedAt: created,
      })
  );
  // Reject invalid @DocumentId `id` field
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("conversations")
      .doc("conv_1")
      .collection("messages")
      .doc("msg_2")
      .set({
        id: "msg_2",
        role: "user",
        text: "Hello",
        status: "sent",
        createdAt: created,
        updatedAt: created,
      })
  );

  // Dynamic Module
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("modules")
      .doc("invoice-parser")
      .set({
        moduleId: "invoice-parser",
        filename: "src/utils/InvoiceParser.kt",
        language: "kotlin",
        summary: "Parses invoice payloads",
        code: "object InvoiceParser {}",
        version: 1,
        createdAt: created,
        updatedAt: created,
      })
  );
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("modules")
      .doc("invoice-parser")
      .update({
        version: 2,
        code: "object InvoiceParser { val ready = true }",
        updatedAt: updated,
      })
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("modules")
      .doc("invoice-parser")
      .get()
  );

  // Automation Task
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("tasks")
      .doc("task_1")
      .set({
        title: "Validate Schema",
        status: "running",
        details: "Checking field constraints",
        createdAt: created,
        updatedAt: created,
      })
  );
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("tasks")
      .doc("task_1")
      .update({
        status: "completed",
        details: "All checks passed",
        updatedAt: updated,
      })
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("tasks")
      .doc("task_1")
      .update({
        status: "unknown_status",
        updatedAt: updated,
      })
  );
});

test("Direct chats: only participants can read, query, and send messages", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const created = pastDate(5000);
  const participants = [ALICE_UID, BOB_UID].sort();
  const chatId = `${participants[0]}_${participants[1]}`;

  await assertSucceeds(
    aliceDb.collection("directChats").doc(chatId).set({
      participants,
      participantNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      participantPhones: { [ALICE_UID]: "+25779000001", [BOB_UID]: "+25779000002" },
      lastMessage: "Hey Bob!",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Filtered participant queries succeed; unfiltered list fails
  await assertSucceeds(
    aliceDb
      .collection("directChats")
      .where("participants", "array-contains", ALICE_UID)
      .get()
  );
  await assertSucceeds(
    bobDb
      .collection("directChats")
      .where("participants", "array-contains", BOB_UID)
      .get()
  );
  await assertFails(aliceDb.collection("directChats").get());
  await assertFails(charlieDb.collection("directChats").doc(chatId).get());

  // Direct message create & filtered query
  await assertSucceeds(
    aliceDb
      .collection("directChats")
      .doc(chatId)
      .collection("messages")
      .doc("dm_1")
      .set({
        senderId: ALICE_UID,
        senderName: "Alice",
        participants,
        text: "Offline-ready message!",
        createdAt: created,
      })
  );
  await assertSucceeds(
    bobDb
      .collection("directChats")
      .doc(chatId)
      .collection("messages")
      .where("participants", "array-contains", BOB_UID)
      .get()
  );
  await assertFails(
    charlieDb
      .collection("directChats")
      .doc(chatId)
      .collection("messages")
      .doc("dm_1")
      .get()
  );
  await assertFails(
    charlieDb
      .collection("directChats")
      .doc(chatId)
      .collection("messages")
      .get()
  );
  await assertFails(
    charlieDb
      .collection("directChats")
      .doc(chatId)
      .collection("messages")
      .where("participants", "array-contains", ALICE_UID)
      .get()
  );
  const charlieSnap = await assertSucceeds(
    charlieDb
      .collection("directChats")
      .doc(chatId)
      .collection("messages")
      .where("participants", "array-contains", CHARLIE_UID)
      .get()
  );
  if (!charlieSnap.empty) {
    throw new Error("Expected empty snapshot for non-participant query");
  }
  await assertFails(
    bobDb
      .collection("directChats")
      .doc(chatId)
      .collection("messages")
      .doc("dm_spoof")
      .set({
        senderId: ALICE_UID, // spoofed sender
        senderName: "Alice",
        participants,
        text: "Spoof",
        createdAt: created,
      })
  );
});
