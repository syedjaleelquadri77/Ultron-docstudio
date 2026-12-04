const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_director_1";
const BOB_UID = "bob_director_2";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validProjectPayload(uid, ts) {
  return {
    userId: uid,
    title: "The House of Wisdom: Baghdad's Golden Age",
    topic: "History of Bayt al-Hikma in Abbasid Baghdad",
    category: "ISLAMIC_HISTORY",
    narrationPreset: "DEEP_MALE",
    durationMinutes: 15,
    outputFormat: "YOUTUBE_16_9",
    ultraHdEnabled: true,
    colorGrade: "ARCHIVAL_AMBER",
    soundscape: "HISTORICAL_ORCHESTRAL",
    status: "READY",
    logline: "Inside the 9th-century scholarly nexus that preserved and transformed human knowledge.",
    historicalPeriod: "8th–13th Century CE, Abbasid Caliphate",
    chapters: ["Cinematic Opening", "Historical Background", "Chronological Events", "Sources & Credits"],
    researchSummary: "Founded in Abbasid Baghdad, the House of Wisdom fostered translation and scientific discovery.",
    establishedFacts: ["Al-Khwarizmi authored foundational algebra treatises in Baghdad."],
    disputedAccounts: ["Historians debate the exact physical scale of the original library complex."],
    pronunciationGuide: ["Bayt al-Hikma (BITE al-HIK-mah)"],
    sources: [{ title: "The House of Wisdom", authorOrOrigin: "Jonathan Lyons", year: "2009", reliability: "Academic" }],
    timelineEvents: [{ dateLabel: "830 CE", title: "Peak Translation Movement", location: "Baghdad", summary: "Caliph al-Ma'mun expands scholarly patronage." }],
    qcScore: 94,
    qcSummary: "All factual claims cited; reconstruction badges verified.",
    qcChecks: [{ category: "Citations", status: "PASS", detail: "Claims matched to scholarly sources." }],
    sceneCount: 1,
    createdAt: ts,
    updatedAt: ts,
  };
}

function validScenePayload(uid, docId, ts) {
  return {
    userId: uid,
    docId: docId,
    orderIndex: 0,
    chapterTitle: "Cinematic Opening",
    sceneTitle: "Dawn Over the Round City of Baghdad",
    visualStyle: "HISTORICAL_CITY_RECONSTRUCTION",
    narrationText: "Along the banks of the Tigris rose a circular metropolis designed as a monument to scholarship.",
    visualPrompt: "Historical reconstruction of 9th-century Abbasid Round City of Baghdad at golden dawn.",
    durationSeconds: 18,
    reconstructionLabeled: true,
    factStatus: "RECONSTRUCTION",
    dateLabel: "c. 830 CE",
    locationLabel: "Baghdad, Abbasid Caliphate",
    keyFigures: "Caliph al-Ma'mun, Al-Khwarizmi",
    subtitleCue: "Along the banks of the Tigris rose a circular metropolis.",
    soundCue: "Warm oud drone fading into soft orchestral strings",
    transitionStyle: "CROSSFADE",
    citationRef: "Jonathan Lyons (2009), Ch. 2",
    createdAt: ts,
    updatedAt: ts,
  };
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

test("Unauthenticated users cannot read or write documentaries or scenes", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const ts = new Date(Date.now() - 2000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("documentaries").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("documentaries").doc("doc_1").set(
      validProjectPayload(ALICE_UID, ts)
    )
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("documentaries").doc("doc_1")
      .collection("scenes").doc("scene_1").set(validScenePayload(ALICE_UID, "doc_1", ts))
  );
});

test("Authenticated owner can create, list, update, and delete documentary and scenes", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const createdTs = new Date(Date.now() - 10000);
  const updatedTs = new Date(Date.now() - 1000);

  const docRef = aliceDb.collection("users").doc(ALICE_UID).collection("documentaries").doc("doc_baghdad");
  await assertSucceeds(docRef.set(validProjectPayload(ALICE_UID, createdTs)));

  // List subcollection (mirrors Kotlin observeProjects)
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("documentaries").get());

  // Partial update preserves immutable userId & createdAt
  await assertSucceeds(docRef.update({
    colorGrade: "SEPIA_CHRONICLE",
    qcScore: 98,
    updatedAt: updatedTs,
  }));

  // Create child scene (parent exists check passes)
  const sceneRef = docRef.collection("scenes").doc("scene_0");
  await assertSucceeds(sceneRef.set(validScenePayload(ALICE_UID, "doc_baghdad", createdTs)));

  // List scenes subcollection (mirrors Kotlin observeScenes)
  await assertSucceeds(docRef.collection("scenes").orderBy("orderIndex").get());

  // Scene-level revision update
  await assertSucceeds(sceneRef.update({
    narrationText: "Revised narration with verified archival quotation.",
    localImagePath: "/data/user/0/app/files/documentaries/doc_baghdad/scene_0.png",
    updatedAt: updatedTs,
  }));

  // Delete scene & project
  await assertSucceeds(sceneRef.delete());
  await assertSucceeds(docRef.delete());
});

test("Cross-user isolation blocks Bob from reading or modifying Alice's documentary and scenes", async () => {
  const ts = new Date(Date.now() - 5000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(ALICE_UID).collection("documentaries").doc("doc_1")
      .set(validProjectPayload(ALICE_UID, ts));
    await db.collection("users").doc(ALICE_UID).collection("documentaries").doc("doc_1")
      .collection("scenes").doc("scene_0").set(validScenePayload(ALICE_UID, "doc_1", ts));
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("documentaries").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("documentaries").doc("doc_1").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("documentaries").doc("doc_1").update({
    title: "Hijacked Documentary",
    updatedAt: new Date(Date.now() - 1000),
  }));
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("documentaries").doc("doc_1")
      .collection("scenes").doc("scene_0").get()
  );
});

test("Rejects shadow fields, @DocumentId id injection, future timestamps, orphaned scenes, and immutable edits", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ts = new Date(Date.now() - 5000);
  const futureTs = new Date(Date.now() + 60000);

  // Reject ghost/shadow field
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("documentaries").doc("doc_ghost").set({
      ...validProjectPayload(ALICE_UID, ts),
      isAdminOverride: true,
    })
  );

  // Reject @DocumentId 'id' inside body
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("documentaries").doc("doc_id_leak").set({
      ...validProjectPayload(ALICE_UID, ts),
      id: "doc_id_leak",
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("documentaries").doc("doc_future").set(
      validProjectPayload(ALICE_UID, futureTs)
    )
  );

  // Reject orphaned scene whose parent doc doesn't exist
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("documentaries").doc("missing_parent")
      .collection("scenes").doc("scene_orphan").set(validScenePayload(ALICE_UID, "missing_parent", ts))
  );

  // Reject immutable createdAt mutation on update
  const docRef = aliceDb.collection("users").doc(ALICE_UID).collection("documentaries").doc("doc_immut");
  await assertSucceeds(docRef.set(validProjectPayload(ALICE_UID, ts)));
  await assertFails(docRef.update({
    createdAt: new Date(Date.now() - 1000),
    updatedAt: new Date(Date.now() - 1000),
  }));
});
