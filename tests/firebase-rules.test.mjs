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


test("name history: a player can create a matching entry but cannot forge another UID or read the history", async () => {
  const player = testEnv.authenticatedContext("history-a").database();

  await testEnv.withSecurityRulesDisabled(async (context) => {
    await set(ref(context.database(), "games/654321"), {
      roomType: "public",
      isPublic: true,
      createdAt: 1766800000000,
      players: {
        "history-a": {
          uid: "history-a",
          name: "player1",
          joinedAt: 1766800000100
        }
      }
    });
  });

  const validEntry = {
    playerUid: "history-a",
    playerName: "player1",
    gameCode: "654321",
    gameCreatedAt: 1766800000000,
    joinedAt: 1766800000100,
    roomType: "public"
  };

  await assertSucceeds(set(ref(player, "playerNameHistory/entry-a"), validEntry));
  await assertFails(get(ref(player, "playerNameHistory")));
  await assertFails(set(ref(player, "playerNameHistory/entry-forged"), {
    ...validEntry,
    playerUid: "history-b"
  }));

  const admin = testEnv.authenticatedContext(adminUid).database();
  await assertSucceeds(get(ref(admin, "playerNameHistory")));
  await assertSucceeds(set(ref(admin, "playerNameHistory/entry-a"), null));
});

test("name history: a player cannot create an entry without a matching game membership", async () => {
  const player = testEnv.authenticatedContext("history-outsider").database();
  await assertFails(set(ref(player, "playerNameHistory/entry-outsider"), {
    playerUid: "history-outsider",
    playerName: "outsider",
    gameCode: "111111",
    gameCreatedAt: 1766800000000,
    joinedAt: 1766800000100,
    roomType: "public"
  }));
});

test("notifications: only a host of the referenced room can create a room-ban notice for a banned UID", async () => {
  const host = testEnv.authenticatedContext("room-host").database();
  const ordinaryPlayer = testEnv.authenticatedContext("ordinary-player").database();

  await testEnv.withSecurityRulesDisabled(async (context) => {
    await set(ref(context.database(), "games/222222"), {
      hostUid: "room-host",
      bannedPlayers: {
        "banned-user": { bannedAt: 1766800000000 }
      }
    });
  });

  const notice = {
    title: "Removed from room",
    message: "You were banned from this room.",
    type: "room_ban",
    createdAt: 1766800000100,
    read: false,
    gameCode: "222222"
  };

  await assertSucceeds(set(
    ref(host, "playerNotifications/banned-user/room-ban-1"),
    notice
  ));
  await assertFails(set(
    ref(ordinaryPlayer, "playerNotifications/banned-user/room-ban-2"),
    notice
  ));
  await assertFails(set(
    ref(host, "playerNotifications/someone-else/room-ban-3"),
    notice
  ));
});

test("notifications: owners may mark an unread notice as read but cannot edit its message", async () => {
  const owner = testEnv.authenticatedContext("notice-owner").database();

  await testEnv.withSecurityRulesDisabled(async (context) => {
    await set(ref(context.database(), "playerNotifications/notice-owner/n1"), {
      title: "Warning",
      message: "Please follow the community guidelines.",
      type: "warning",
      createdAt: 1766800000000,
      read: false
    });
  });

  await assertSucceeds(set(
    ref(owner, "playerNotifications/notice-owner/n1/read"),
    true
  ));
  await assertFails(set(
    ref(owner, "playerNotifications/notice-owner/n1/message"),
    "Edited by recipient"
  ));
});
