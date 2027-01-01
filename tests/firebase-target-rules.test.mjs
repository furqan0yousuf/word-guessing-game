import test, { before, after } from "node:test";
import { readFile } from "node:fs/promises";
import {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds
} from "@firebase/rules-unit-testing";
import { ref, get, set } from "firebase/database";

const projectId = "demo-fysi-target-rules";
let testEnv;

before(async () => {
  const rules = await readFile(
    new URL("../database.rules.target-draft.json", import.meta.url),
    "utf8"
  );
  testEnv = await initializeTestEnvironment({
    projectId,
    database: {
      host: "127.0.0.1",
      port: 9001,
      rules
    }
  });
  await testEnv.withSecurityRulesDisabled(async (context) => {
    const db = context.database();
    await set(ref(db, "gameMemberships/123456/player-a"), {
      name: "playera",
      isHost: true
    });
    await set(ref(db, "gameMemberships/123456/player-b"), {
      name: "playerb",
      isHost: false
    });
    await set(ref(db, "gameRoomViews/123456"), {
      status: "playing",
      roundNumber: 1,
      hostName: "playera",
      wordMasterUid: "player-a",
      settings: { maxPlayers: 2, roomCapacity: 4 },
      players: {
        "player-a": { name: "playera", isHost: true },
        "player-b": { name: "playerb", isHost: false }
      },
      maskedWord: "_ R _ _ _ _ _"
    });
    // Secret keys may be the Word Master UID (initial round) or round number
    // (subsequent rounds). Authorization is stored in the secret payload.
    await set(ref(db, "gameSecrets/123456/1"), {
      word: "ORCHARD",
      roundNumber: 1,
      authorizedWordMasterUid: "player-a"
    });
  });
});

after(async () => {
  await testEnv?.cleanup();
});

test("room view: authenticated room members can read the shared safe view", async () => {
  const member = testEnv.authenticatedContext("player-b").database();
  await assertSucceeds(get(ref(member, "gameRoomViews/123456")));
});

test("room view: authenticated non-members and unauthenticated users cannot read it", async () => {
  const outsider = testEnv.authenticatedContext("outsider").database();
  const anonymous = testEnv.unauthenticatedContext().database();
  await assertFails(get(ref(outsider, "gameRoomViews/123456")));
  await assertFails(get(ref(anonymous, "gameRoomViews/123456")));
});

test("membership: players can read only their own membership record", async () => {
  const playerA = testEnv.authenticatedContext("player-a").database();
  const playerB = testEnv.authenticatedContext("player-b").database();
  await assertSucceeds(get(ref(playerA, "gameMemberships/123456/player-a")));
  await assertFails(get(ref(playerA, "gameMemberships/123456/player-b")));
  await assertFails(get(ref(playerB, "gameMemberships/123456")));
});

test("word secret: only the currently designated word master can read the answer", async () => {
  const master = testEnv.authenticatedContext("player-a").database();
  const otherMember = testEnv.authenticatedContext("player-b").database();
  const outsider = testEnv.authenticatedContext("outsider").database();
  await assertSucceeds(get(ref(master, "gameSecrets/123456/1")));
  await assertFails(get(ref(otherMember, "gameSecrets/123456/1")));
  await assertFails(get(ref(outsider, "gameSecrets/123456/1")));
});

test("clients cannot alter shared room state, membership, or secret answers", async () => {
  const member = testEnv.authenticatedContext("player-a").database();
  await assertFails(set(ref(member, "gameRoomViews/123456/status"), "finished"));
  await assertFails(set(ref(member, "gameMemberships/123456/player-a/isHost"), false));
  await assertFails(set(ref(member, "gameSecrets/123456/1/word"), "CHANGED"));
});

test("presence: a player can update only their own narrow presence record", async () => {
  const playerA = testEnv.authenticatedContext("player-a").database();
  const playerB = testEnv.authenticatedContext("player-b").database();
  await assertSucceeds(set(ref(playerA, "gamePresence/123456/player-a"), {
    connected: true,
    updatedAt: 1766800000000
  }));
  await assertFails(set(ref(playerA, "gamePresence/123456/player-b"), {
    connected: true,
    updatedAt: 1766800000000
  }));
  await assertFails(set(ref(playerA, "gamePresence/123456/player-a"), {
    connected: true,
    updatedAt: "not-a-number"
  }));
  await assertFails(set(ref(playerB, "gamePresence/123456/player-a"), null));
  const outsider = testEnv.authenticatedContext("outsider").database();
  await assertFails(set(ref(outsider, "gamePresence/123456/outsider"), {
    connected: true,
    updatedAt: 1766800000000
  }));
});


test("a designated UID without a room membership cannot read the secret", async () => {
  const outsider = testEnv.authenticatedContext("outsider").database();
  await testEnv.withSecurityRulesDisabled(async context => {
    const db = context.database();
    await set(ref(db, "gameRoomViews/123456/wordMasterUid"), "outsider");
    await set(ref(db, "gameSecrets/123456/1/authorizedWordMasterUid"), "outsider");
  });
  await assertFails(get(ref(outsider, "gameSecrets/123456/1")));
});

test("secret access is revoked when the room advances to another round", async () => {
  const master = testEnv.authenticatedContext("player-a").database();
  await testEnv.withSecurityRulesDisabled(async context => {
    await set(ref(context.database(), "gameRoomViews/123456/roundNumber"), 2);
  });
  await assertFails(get(ref(master, "gameSecrets/123456/1")));
});

test("secret access is revoked when the room view changes its word master", async () => {
  const master = testEnv.authenticatedContext("player-a").database();
  await testEnv.withSecurityRulesDisabled(async context => {
    await set(ref(context.database(), "gameRoomViews/123456/wordMasterUid"), "player-b");
  });
  await assertFails(get(ref(master, "gameSecrets/123456/1")));
});

test("public listings are readable only by signed-in users and are server-write-only", async () => {
  const member = testEnv.authenticatedContext("player-a").database();
  const outsider = testEnv.authenticatedContext("outsider").database();
  const anonymous = testEnv.unauthenticatedContext().database();
  await testEnv.withSecurityRulesDisabled(async context => {
    await set(ref(context.database(), "publicGameListings/654321"), {
      gameCode: "654321", hostName: "playera", currentPlayers: 1
    });
  });
  await assertSucceeds(get(ref(member, "publicGameListings/654321")));
  await assertSucceeds(get(ref(outsider, "publicGameListings/654321")));
  await assertFails(get(ref(anonymous, "publicGameListings/654321")));
  await assertFails(set(ref(member, "publicGameListings/654321/hostName"), "changed"));
});
