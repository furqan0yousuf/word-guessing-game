import test, { before, after } from "node:test";
import { readFile } from "node:fs/promises";
import {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds
} from "@firebase/rules-unit-testing";
import { ref, get, set } from "firebase/database";

const projectId = "demo-fysi-rules";
const adminUid = "pav6JsW342N51OzklpYAHHJ6D3R2";
let testEnv;

before(async () => {
  const rules = await readFile(
    new URL("../database.rules.emulator.json", import.meta.url),
    "utf8"
  );
  testEnv = await initializeTestEnvironment({
    projectId,
    database: {
      host: "127.0.0.1",
      port: 9000,
      rules
    }
  });
});

after(async () => {
  await testEnv?.cleanup();
});

test("baseline: unauthenticated users cannot read or write the database", async () => {
  const db = testEnv.unauthenticatedContext().database();
  await assertFails(get(ref(db, "games")));
  await assertFails(set(ref(db, "games/room1"), { status: "waiting" }));
});

test("baseline security gap: any authenticated player can read and overwrite game-room data", async () => {
  const playerA = testEnv.authenticatedContext("player-a").database();
  const playerB = testEnv.authenticatedContext("player-b").database();

  await testEnv.withSecurityRulesDisabled(async (context) => {
    await set(ref(context.database(), "games/room1"), {
      hostUid: "player-a",
      secretWord: "ORCHARD",
      players: { "player-a": { name: "Host" } }
    });
  });

  await assertSucceeds(get(ref(playerB, "games/room1")));
  await assertSucceeds(
    set(ref(playerB, "games/room1/secretWord"), "CHANGED-BY-PLAYER-B")
  );

  // This test intentionally documents the currently published weakness.
  // Replace it with assertFails after the client/data migration and new rules.
  await assertSucceeds(get(ref(playerA, "games/room1/secretWord")));
});

test("reports: players can submit their own report but cannot read reports or forge reporterUid", async () => {
  const player = testEnv.authenticatedContext("reporter-a").database();
  const report = {
    reporterUid: "reporter-a",
    reporterName: "PlayerA",
    targetUid: "player-b",
    targetName: "PlayerB",
    reason: "Inappropriate name",
    reportedAt: 1766800000000,
    status: "pending",
    gameCode: "123456"
  };

  await assertSucceeds(set(ref(player, "playerReports/report-a"), report));
  await assertFails(get(ref(player, "playerReports/report-a")));
  await assertFails(set(ref(player, "playerReports/report-forged"), {
    ...report,
    reporterUid: "someone-else"
  }));

  const admin = testEnv.authenticatedContext(adminUid).database();
  await assertSucceeds(get(ref(admin, "playerReports/report-a")));
});

test("feedback: players can submit valid feedback but cannot read the admin inbox", async () => {
  const player = testEnv.authenticatedContext("feedback-a").database();
  const feedback = {
    senderUid: "feedback-a",
    category: "Suggestion",
    message: "Please add more word categories.",
    submittedAt: 1766800000000,
    status: "new"
  };

  await assertSucceeds(set(ref(player, "playerFeedback/feedback-a"), feedback));
  await assertFails(get(ref(player, "playerFeedback/feedback-a")));
  await assertFails(set(ref(player, "playerFeedback/feedback-too-long"), {
    ...feedback,
    message: "x".repeat(2001)
  }));

  const admin = testEnv.authenticatedContext(adminUid).database();
  await assertSucceeds(get(ref(admin, "playerFeedback/feedback-a")));
});

test("moderation: a player can read only their own record and cannot write it", async () => {
  const playerA = testEnv.authenticatedContext("player-a").database();
  const playerB = testEnv.authenticatedContext("player-b").database();

  await testEnv.withSecurityRulesDisabled(async (context) => {
    await set(ref(context.database(), "playerModeration/player-a"), {
      action: "warning"
    });
  });

  await assertSucceeds(get(ref(playerA, "playerModeration/player-a")));
  await assertFails(get(ref(playerB, "playerModeration/player-a")));
  await assertFails(set(ref(playerA, "playerModeration/player-a/action"), "ban"));

  const admin = testEnv.authenticatedContext(adminUid).database();
  await assertSucceeds(set(ref(admin, "playerModeration/player-a"), {
    action: "warning"
  }));
});

test("notifications: a player can read their own inbox but not another player's inbox", async () => {
  const playerA = testEnv.authenticatedContext("player-a").database();
  const playerB = testEnv.authenticatedContext("player-b").database();

  await testEnv.withSecurityRulesDisabled(async (context) => {
    await set(ref(context.database(), "playerNotifications/player-a/n1"), {
      title: "Notice",
      message: "Test notice",
      type: "warning",
      createdAt: 1766800000000,
      read: false
    });
  });

  await assertSucceeds(get(ref(playerA, "playerNotifications/player-a")));
  await assertFails(get(ref(playerB, "playerNotifications/player-a")));
});
