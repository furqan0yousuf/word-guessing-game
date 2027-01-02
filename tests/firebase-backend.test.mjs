import test, { before, beforeEach, after } from "node:test";
import assert from "node:assert/strict";


const projectId = "demo-fysi-backend";
process.env.GCLOUD_PROJECT = projectId;
process.env.FIREBASE_DATABASE_EMULATOR_HOST ||= "127.0.0.1:9002";
const {
  createGameHandler, joinGameHandler, getGameSessionHandler, leaveGameHandler, moderateRoomPlayerHandler, startGameHandler, submitLetterGuessHandler, submitWholeWordGuessHandler, missedTurnHandler, chooseNextWordMasterHandler, startNextRoundHandler, cleanupBackendForTests,
  readDatabaseForTests, writeDatabaseForTests, clearDatabaseForTests
} = await import("../functions/index.js");
async function adminRead(path) { return readDatabaseForTests(path); }
async function adminWrite(path, value) { return writeDatabaseForTests(path, value); }
async function clearDatabase() { await clearDatabaseForTests(); }
const baseCreate = {
  playerName: "host1", roomType: "private", maxPlayers: 2, roomCapacity: 4,
  waitingPlayerGuesses: 2, wordSelection: "Random Word", manualWord: "",
  category: "Animals", secondsPerTurn: 20, totalTurns: 10,
  nextWordMaster: "Winner becomes Word Master", password: "correct horse"
};
before(async () => { await clearDatabase(); });
beforeEach(async () => { await clearDatabase(); });
after(async () => { await cleanupBackendForTests(); });
function request(uid, data) {
  return { auth: uid ? { uid, token: { firebase: { sign_in_provider: "anonymous" } } } : null, data };
}

test("unauthenticated create and join calls are rejected", async () => {
  await assert.rejects(createGameHandler(request(null, baseCreate)), e => e.code === "unauthenticated");
  await assert.rejects(joinGameHandler(request(null, { gameCode: "123456", playerName: "guest" })), e => e.code === "unauthenticated");
});

test("create validates names, settings, and family-friendly manual words on the server", async () => {
  await assert.rejects(createGameHandler(request("host-a", { ...baseCreate, playerName: "fuck" })), e => e.code === "invalid-argument");
  await assert.rejects(createGameHandler(request("host-a", { ...baseCreate, maxPlayers: 8 })), e => e.code === "invalid-argument");
  await assert.rejects(createGameHandler(request("host-a", { ...baseCreate, wordSelection: "Manual Word", manualWord: "FUCK" })), e => e.code === "invalid-argument");
  await assert.rejects(createGameHandler(request("host-a", { ...baseCreate, wordSelection: "Manual Word", manualWord: "NOTAREALWORDXYZ" })), e => e.code === "invalid-argument");
});

test("public rooms are forced to random words and expose no password or manual answer", async () => {
  const result = await createGameHandler(request("host-public", {
    ...baseCreate, roomType: "public", wordSelection: "Manual Word",
    manualWord: "ORCHARD", password: "should-not-be-used"
  }));
  assert.equal(result.room.wordSelection, "Random Word");
  assert.equal(result.room.isPublic, true);
  assert.equal("manualWord" in result, false);
  const room = await adminRead("backendGameRooms/" + result.gameCode);
  const view = await adminRead("gameRoomViews/" + result.gameCode);
  const listing = await adminRead("publicGameListings/" + result.gameCode);
  assert.equal(room.manualWord, "");
  assert.equal(room.passwordVerifier ?? null, null);
  assert.equal("manualWord" in view, false);
  assert.equal("passwordVerifier" in view, false);
  assert.equal(listing.wordSelection, "Random Word");
  assert.equal("password" in listing, false);
});

test("private room stores a salted password verifier and keeps its manual word out of shared views", async () => {
  const result = await createGameHandler(request("host-private", { ...baseCreate, wordSelection: "Manual Word", manualWord: "ORCHARD" }));
  assert.equal(result.manualWord, "ORCHARD");
  const room = await adminRead("backendGameRooms/" + result.gameCode);
  const view = await adminRead("gameRoomViews/" + result.gameCode);
  assert.equal(room.manualWord, "ORCHARD");
  assert.equal(room.passwordVerifier.algorithm, "scrypt-16384-8-1");
  assert.notEqual(room.passwordVerifier.hash, "correct horse");
  assert.equal("password" in room, false);
  assert.equal("passwordVerifier" in view, false);
  assert.equal("manualWord" in view, false);
  assert.equal("secretWord" in view, false);
});

test("private join verifies password on the server and adds only the caller's membership", async () => {
  const created = await createGameHandler(request("host-a", baseCreate));
  const canonicalBeforeJoin = await adminRead("backendGameRooms/" + created.gameCode);
  assert.equal(canonicalBeforeJoin.status, "waiting");
  assert.equal(canonicalBeforeJoin.roomCapacity, 4);
  assert.equal(canonicalBeforeJoin.players["host-a"].isHost, true);
  await assert.rejects(joinGameHandler(request("player-b", {
    gameCode: created.gameCode, playerName: "guest1", password: "wrong"
  })), e => e.code === "permission-denied");
  const joined = await joinGameHandler(request("player-b", {
    gameCode: created.gameCode, playerName: "guest1", password: "correct horse"
  }));
  assert.equal(joined.membership.name, "guest1");
  assert.equal(joined.membership.isActive, true);
  const member = await adminRead("gameMemberships/" + created.gameCode + "/player-b");
  assert.equal(member.name, "guest1");
  assert.equal(member.isHost, false);
});

test("room capacity is enforced and excess players wait outside the active-player limit", async () => {
  const created = await createGameHandler(request("host-a", baseCreate));
  const join = (uid, name) => joinGameHandler(request(uid, {
    gameCode: created.gameCode, playerName: name, password: "correct horse"
  }));
  const p2 = await join("player-b", "guest2");
  const p3 = await join("player-c", "guest3");
  const p4 = await join("player-d", "guest4");
  assert.equal(p2.membership.isActive, true);
  assert.equal(p3.membership.isActive, false);
  assert.equal(p4.membership.isActive, false);
  await assert.rejects(join("player-e", "guest5"), e => e.code === "resource-exhausted");
});

test("public games cannot be joined after starting; private games may be rejoined mid-game", async () => {
  const publicRoom = await createGameHandler(request("host-public", { ...baseCreate, roomType: "public" }));
  await adminWrite("backendGameRooms/" + publicRoom.gameCode + "/status", "playing");
  await assert.rejects(joinGameHandler(request("player-x", {
    gameCode: publicRoom.gameCode, playerName: "guestx"
  })), e => e.code === "failed-precondition");

  const privateRoom = await createGameHandler(request("host-private", baseCreate));
  await adminWrite("backendGameRooms/" + privateRoom.gameCode + "/status", "playing");
  const joined = await joinGameHandler(request("player-y", {
    gameCode: privateRoom.gameCode, playerName: "guesty", password: "correct horse"
  }));
  assert.equal(joined.room.status, "playing");
});

test("account suspension and room bans are enforced server-side", async () => {
  await adminWrite("playerModeration/suspended-user", { action: "suspended", expiresAt: 0 });
  await assert.rejects(createGameHandler(request("suspended-user", baseCreate)), e => e.code === "permission-denied");

  const created = await createGameHandler(request("host-a", baseCreate));
  await adminWrite("backendGameRooms/" + created.gameCode + "/bannedPlayers/player-b", { bannedAt: 123, name: "guest1" });
  await assert.rejects(joinGameHandler(request("player-b", {
    gameCode: created.gameCode, playerName: "guest1", password: "correct horse"
  })), e => e.code === "permission-denied");
});

test("duplicate join updates the player's name without duplicating the roster entry", async () => {
  const created = await createGameHandler(request("host-a", baseCreate));
  await joinGameHandler(request("player-b", { gameCode: created.gameCode, playerName: "guest1", password: "correct horse" }));
  const rejoined = await joinGameHandler(request("player-b", { gameCode: created.gameCode, playerName: "guest2", password: "correct horse" }));
  assert.equal(rejoined.membership.name, "guest2");
  assert.equal(rejoined.room.currentPlayers, 2);
});

test("warning state is returned for the client acknowledgement flow", async () => {
  await adminWrite("playerModeration/warned-user", { action: "warning", reason: "Please follow the community guidelines." });
  const result = await createGameHandler(request("warned-user", baseCreate));
  assert.equal(result.warning.action, "warning");
  assert.equal(result.warning.reason, "Please follow the community guidelines.");
});



test("game session restoration requires matching membership and returns only a safe room view", async () => {
  const created = await createGameHandler(request("host-a", {
    ...baseCreate, wordSelection: "Manual Word", manualWord: "ORCHARD"
  }));
  await joinGameHandler(request("player-b", {
    gameCode: created.gameCode, playerName: "guest1", password: "correct horse"
  }));

  const restoredHost = await getGameSessionHandler(
    request("host-a", { gameCode: created.gameCode }),
    { now: () => 123456 }
  );
  assert.equal(restoredHost.gameCode, created.gameCode);
  assert.equal(restoredHost.membership.name, "host1");
  assert.equal(restoredHost.manualWord, "ORCHARD");
  assert.equal("passwordVerifier" in restoredHost.room, false);
  assert.equal("manualWord" in restoredHost.room, false);
  assert.equal("secretWord" in restoredHost.room, false);

  const restoredGuest = await getGameSessionHandler(
    request("player-b", { gameCode: created.gameCode })
  );
  assert.equal(restoredGuest.membership.name, "guest1");
  assert.equal("manualWord" in restoredGuest, false);

  await assert.rejects(
    getGameSessionHandler(request("outsider", { gameCode: created.gameCode })),
    error => error.code === "permission-denied"
  );
  await assert.rejects(
    getGameSessionHandler(request("host-a", { gameCode: "bad-code" })),
    error => error.code === "invalid-argument"
  );

  await adminWrite("gameMemberships/" + created.gameCode + "/player-b/name", "tampered");
  await assert.rejects(
    getGameSessionHandler(request("player-b", { gameCode: created.gameCode })),
    error => error.code === "permission-denied"
  );
});

test("leave removes membership, transfers host, and updates the safe room projection", async () => {
  const created = await createGameHandler(request("host-a", baseCreate));
  await joinGameHandler(request("player-b", {
    gameCode: created.gameCode, playerName: "guest1", password: "correct horse"
  }));
  const result = await leaveGameHandler(request("host-a", { gameCode: created.gameCode }));
  assert.equal(result.status, "waiting");
  assert.equal(result.remainingPlayers, 1);
  const room = await adminRead("backendGameRooms/" + created.gameCode);
  const view = await adminRead("gameRoomViews/" + created.gameCode);
  assert.equal(room.hostUid, "player-b");
  assert.equal(room.players["player-b"].isHost, true);
  assert.equal(room.players["host-a"], undefined);
  assert.equal(view.hostUid, "player-b");
  assert.equal(await adminRead("gameMemberships/" + created.gameCode + "/host-a"), null);
});

test("host departure preserves waiting players and transfers host to the earliest remaining active player", async () => {
  const created = await createGameHandler(request("host-a", {
    ...baseCreate, maxPlayers: 2, roomCapacity: 4
  }));
  await joinGameHandler(request("player-b", {
    gameCode: created.gameCode, playerName: "guest1", password: "correct horse"
  }));
  await joinGameHandler(request("player-c", {
    gameCode: created.gameCode, playerName: "guest2", password: "correct horse"
  }));

  const before = await adminRead("backendGameRooms/" + created.gameCode);
  assert.equal(before.players["player-b"].isActive, true);
  assert.equal(before.players["player-c"].isActive, false);

  await leaveGameHandler(request("host-a", { gameCode: created.gameCode }));

  const room = await adminRead("backendGameRooms/" + created.gameCode);
  const view = await adminRead("gameRoomViews/" + created.gameCode);
  assert.equal(room.hostUid, "player-b");
  assert.equal(room.players["player-b"].isHost, true);
  assert.equal(room.players["player-b"].isActive, true);
  assert.equal(room.players["player-c"].isActive, false);
  assert.equal(view.hostUid, "player-b");
  assert.equal(view.players["player-c"].isActive, false);
  assert.equal(await adminRead("gameMemberships/" + created.gameCode + "/host-a"), null);
  assert.ok(await adminRead("gameMemberships/" + created.gameCode + "/player-c"));
});


test("last player leaving closes the room and removes its public listing", async () => {
  const created = await createGameHandler(request("host-public", { ...baseCreate, roomType: "public" }));
  const result = await leaveGameHandler(request("host-public", { gameCode: created.gameCode }));
  assert.equal(result.status, "closed");
  assert.equal(result.remainingPlayers, 0);
  const room = await adminRead("backendGameRooms/" + created.gameCode);
  assert.equal(room.status, "closed");
  assert.deepEqual(room.players ?? {}, {});
  assert.equal(await adminRead("publicGameListings/" + created.gameCode), null);
});

test("only the current host can kick, ban, and unban room players", async () => {
  const created = await createGameHandler(request("host-a", baseCreate));
  await joinGameHandler(request("player-b", {
    gameCode: created.gameCode, playerName: "guest1", password: "correct horse"
  }));
  await adminWrite("backendGameRooms/" + created.gameCode + "/currentPlayerUid", "player-b");
  await adminWrite("backendGameRooms/" + created.gameCode + "/wordMasterUid", "host-a");
  await assert.rejects(moderateRoomPlayerHandler(request("player-b", {
    gameCode: created.gameCode, targetUid: "host-a", action: "kick"
  })), e => e.code === "permission-denied");

  const banned = await moderateRoomPlayerHandler(request("host-a", {
    gameCode: created.gameCode, targetUid: "player-b", action: "ban"
  }));
  assert.equal(banned.action, "ban");
  assert.equal(banned.targetName, "guest1");
  const room = await adminRead("backendGameRooms/" + created.gameCode);
  const roomView = await adminRead("gameRoomViews/" + created.gameCode);
  assert.equal(room.players["player-b"], undefined);
  assert.equal(room.bannedPlayers["player-b"].name, "guest1");
  assert.equal(roomView.bannedPlayers["player-b"].name, "guest1");
  assert.equal(roomView.bannedPlayers["player-b"].bannedAt, room.bannedPlayers["player-b"].bannedAt);
  assert.equal("passwordVerifier" in roomView, false);
  assert.equal("manualWord" in roomView, false);
  assert.equal("secretWord" in roomView, false);
  assert.equal(room.currentPlayerUid, "host-a");
  assert.equal(room.wordMasterUid, "");
  assert.equal(room.phase, "normal");
  assert.equal(await adminRead("gameMemberships/" + created.gameCode + "/player-b"), null);
  const notifications = await adminRead("playerNotifications/player-b");
  assert.equal(Object.values(notifications).some(item => item.type === "room_ban"), true);
  await assert.rejects(joinGameHandler(request("player-b", {
    gameCode: created.gameCode, playerName: "guest1", password: "correct horse"
  })), e => e.code === "permission-denied");

  const unbanned = await moderateRoomPlayerHandler(request("host-a", {
    gameCode: created.gameCode, targetUid: "player-b", action: "unban"
  }));
  assert.equal(unbanned.targetName, "guest1");
  assert.equal(await adminRead("backendGameRooms/" + created.gameCode + "/bannedPlayers/player-b"), null);
  assert.equal(await adminRead("gameRoomViews/" + created.gameCode + "/bannedPlayers/player-b"), null);

  await joinGameHandler(request("player-b", {
    gameCode: created.gameCode, playerName: "guest1", password: "correct horse"
  }));
  const kicked = await moderateRoomPlayerHandler(request("host-a", {
    gameCode: created.gameCode, targetUid: "player-b", action: "kick"
  }));
  assert.equal(kicked.action, "kick");
  assert.equal(kicked.targetName, "guest1");
  assert.equal(await adminRead("backendGameRooms/" + created.gameCode + "/players/player-b"), null);
  assert.equal(await adminRead("gameMemberships/" + created.gameCode + "/player-b"), null);
  assert.equal(await adminRead("backendGameRooms/" + created.gameCode + "/bannedPlayers/player-b"), null);
});


test("only the host can start a room and at least two active players are required", async () => {
  const created = await createGameHandler(request("host-a", baseCreate));
  await assert.rejects(startGameHandler(request("player-b", { gameCode: created.gameCode })), e => e.code === "permission-denied");
  await assert.rejects(startGameHandler(request("host-a", { gameCode: created.gameCode })), e => e.code === "failed-precondition");
  await joinGameHandler(request("player-b", { gameCode: created.gameCode, playerName: "guest1", password: "correct horse" }));
  const started = await startGameHandler(request("host-a", { gameCode: created.gameCode }), { now: () => 5000 });
  assert.equal(started.status, "playing");
  assert.equal(started.roundNumber, 1);
  const room = await adminRead("backendGameRooms/" + created.gameCode);
  const view = await adminRead("gameRoomViews/" + created.gameCode);
  assert.equal(room.currentPlayerUid, "host-a");
  assert.equal(room.wordMasterUid, "");
  assert.equal(typeof room.actualCategory, "string");
  assert.equal("secretWord" in room, false);
  assert.equal("word" in view, false);
  const secret = await adminRead("gameSecrets/" + created.gameCode + "/host-a");
  assert.ok(secret.word.length > 0);
  assert.equal(secret.category, room.actualCategory);
  assert.equal(await adminRead("publicGameListings/" + created.gameCode), null);
});

test("manual-word start assigns the host as word master and stores the answer separately", async () => {
  const created = await createGameHandler(request("host-a", {
    ...baseCreate, wordSelection: "Manual Word", manualWord: "ORCHARD"
  }));
  await joinGameHandler(request("player-b", { gameCode: created.gameCode, playerName: "guest1", password: "correct horse" }));
  const started = await startGameHandler(request("host-a", { gameCode: created.gameCode }));
  assert.equal(started.wordMasterUid, "host-a");
  assert.equal(started.currentPlayerUid, "player-b");
  const room = await adminRead("backendGameRooms/" + created.gameCode);
  const secret = await adminRead("gameSecrets/" + created.gameCode + "/host-a");
  assert.equal(room.wordMasterUid, "host-a");
  assert.equal(secret.word, "ORCHARD");
  assert.equal("manualWord" in (await adminRead("gameRoomViews/" + created.gameCode)), false);
});


test("letter guesses are validated by the server and update score and turns without exposing the answer", async () => {
  const created = await createGameHandler(request("host-a", {
    ...baseCreate, maxPlayers: 3, wordSelection: "Manual Word", manualWord: "ORCHARD"
  }));
  await joinGameHandler(request("player-b", { gameCode: created.gameCode, playerName: "guest1", password: "correct horse" }));
  await joinGameHandler(request("player-c", { gameCode: created.gameCode, playerName: "guest2", password: "correct horse" }));
  await startGameHandler(request("host-a", { gameCode: created.gameCode }), { now: () => 1000 });

  await assert.rejects(
    submitLetterGuessHandler(request("host-a", { gameCode: created.gameCode, letter: "O" }), { now: () => 2000 }),
    error => error.code === "permission-denied"
  );
  const correct = await submitLetterGuessHandler(
    request("player-b", { gameCode: created.gameCode, letter: "O" }),
    { now: () => 2000 }
  );
  assert.equal(correct.outcome, "correct");
  assert.equal(correct.points, 1);
  assert.equal(correct.room.currentPlayerUid, "player-b");
  assert.equal(correct.room.players["player-b"].name, "guest1");
  assert.equal(correct.room.wordPattern, "O______");
  const roomAfterCorrect = await adminRead("backendGameRooms/" + created.gameCode);
  assert.equal(roomAfterCorrect.scores["player-b"], 1);
  assert.equal(roomAfterCorrect.guessedLetters.O, true);
  assert.equal(roomAfterCorrect.wordPattern, "O______");
  assert.equal("secretWord" in roomAfterCorrect, false);
  assert.equal("word" in correct.room, false);

  await assert.rejects(
    submitLetterGuessHandler(request("player-b", { gameCode: created.gameCode, letter: "O" }), { now: () => 3000 }),
    error => error.code === "already-exists"
  );
  const incorrect = await submitLetterGuessHandler(
    request("player-b", { gameCode: created.gameCode, letter: "Z" }),
    { now: () => 4000 }
  );
  assert.equal(incorrect.outcome, "incorrect");
  assert.equal(incorrect.room.currentPlayerUid, "player-c");
  assert.equal(incorrect.room.completedTurns, 1);
});

test("letter guess rejects invalid letters, non-members, and expired turns", async () => {
  const created = await createGameHandler(request("host-a", {
    ...baseCreate, maxPlayers: 3, wordSelection: "Manual Word", manualWord: "ORCHARD"
  }));
  await joinGameHandler(request("player-b", { gameCode: created.gameCode, playerName: "guest1", password: "correct horse" }));
  await joinGameHandler(request("player-c", { gameCode: created.gameCode, playerName: "guest2", password: "correct horse" }));
  await startGameHandler(request("host-a", { gameCode: created.gameCode }), { now: () => 1000 });
  await assert.rejects(
    submitLetterGuessHandler(request("player-b", { gameCode: created.gameCode, letter: "AB" }), { now: () => 2000 }),
    error => error.code === "invalid-argument"
  );
  await assert.rejects(
    submitLetterGuessHandler(request("outsider", { gameCode: created.gameCode, letter: "O" }), { now: () => 2000 }),
    error => error.code === "permission-denied"
  );
  await assert.rejects(
    submitLetterGuessHandler(request("player-b", { gameCode: created.gameCode, letter: "O" }), { now: () => 22000 }),
    error => error.code === "deadline-exceeded"
  );
});


test("whole-word guesses are checked against the protected answer on the server", async () => {
  const created = await createGameHandler(request("host-a", {
    ...baseCreate, maxPlayers: 3, wordSelection: "Manual Word", manualWord: "ORCHARD"
  }));
  await joinGameHandler(request("player-b", { gameCode: created.gameCode, playerName: "guest1", password: "correct horse" }));
  await joinGameHandler(request("player-c", { gameCode: created.gameCode, playerName: "guest2", password: "correct horse" }));
  await startGameHandler(request("host-a", { gameCode: created.gameCode }), { now: () => 1000 });

  const wrong = await submitWholeWordGuessHandler(
    request("player-b", { gameCode: created.gameCode, guess: "ORANGES" }),
    { now: () => 2000 }
  );
  assert.equal(wrong.outcome, "incorrect");
  assert.equal(wrong.room.currentPlayerUid, "player-c");
  assert.equal("word" in wrong.room, false);

  const correct = await submitWholeWordGuessHandler(
    request("player-c", { gameCode: created.gameCode, guess: "orchard" }),
    { now: () => 3000 }
  );
  assert.equal(correct.outcome, "correct");
  assert.equal(correct.room.status, "roundFinished");
  const canonicalWinner = await adminRead("backendGameRooms/" + created.gameCode);
  assert.equal(canonicalWinner.roundWinnerUid, "player-c");
  assert.equal(correct.room.roundWinnerUid, "player-c");
});

test("final challenge whole-word guesses advance securely and finish without a winner when all skip", async () => {
  const created = await createGameHandler(request("host-a", {
    ...baseCreate, maxPlayers: 3, wordSelection: "Manual Word", manualWord: "ORCHARD"
  }));
  await joinGameHandler(request("player-b", { gameCode: created.gameCode, playerName: "guest1", password: "correct horse" }));
  await joinGameHandler(request("player-c", { gameCode: created.gameCode, playerName: "guest2", password: "correct horse" }));
  await startGameHandler(request("host-a", { gameCode: created.gameCode }), { now: () => 1000 });
  await adminWrite("backendGameRooms/" + created.gameCode, {
    ...(await adminRead("backendGameRooms/" + created.gameCode)),
    phase: "final", currentPlayerUid: "player-b",
    finalChallengePlayers: ["player-b", "player-c"], finalChallengeIndex: 0,
    turnEndsAt: 21000
  });

  const skipped = await submitWholeWordGuessHandler(
    request("player-b", { gameCode: created.gameCode, guess: "" }),
    { now: () => 5000 }
  );
  assert.equal(skipped.room.currentPlayerUid, "player-c");
  assert.equal((await adminRead("backendGameRooms/" + created.gameCode + "/finalChallengeIndex")), 1);

  const finished = await submitWholeWordGuessHandler(
    request("player-c", { gameCode: created.gameCode, guess: "" }),
    { now: () => 6000 }
  );
  assert.equal(finished.room.status, "roundFinished");
  const finishedCanonical = await adminRead("backendGameRooms/" + created.gameCode);
  assert.equal(finishedCanonical.roundWinnerUid, "");
});



test("random next round is selected by the server and publishes only a masked word pattern", async () => {
  const created = await createGameHandler(request("host-a", baseCreate));
  await joinGameHandler(request("player-b", { gameCode: created.gameCode, playerName: "guest1", password: "correct horse" }));
  await startGameHandler(request("host-a", { gameCode: created.gameCode }), { now: () => 1000 });
  await adminWrite("backendGameRooms/" + created.gameCode + "/status", "roundFinished");
  await adminWrite("backendGameRooms/" + created.gameCode + "/roundWinnerUid", "player-b");
  await adminWrite("backendGameRooms/" + created.gameCode + "/turnEndsAt", 0);

  const result = await startNextRoundHandler(
    request("player-b", { gameCode: created.gameCode }), { now: () => 5000 }
  );
  assert.equal(result.status, "playing");
  assert.equal(result.roundNumber, 2);
  assert.equal(result.room.wordMasterUid, "");
  assert.match(result.room.wordPattern, /^[_ ]+$/);
  assert.equal("secretWord" in result.room, false);
  const secret = await adminRead("gameSecrets/" + created.gameCode + "/2");
  assert.equal(secret.roundNumber, 2);
  assert.equal(secret.authorizedWordMasterUid, "");
});

test("manual next round enforces the configured Word Master and protects the new answer", async () => {
  const created = await createGameHandler(request("host-a", {
    ...baseCreate, wordSelection: "Manual Word", manualWord: "ORCHARD",
    nextWordMaster: "Same Word Master"
  }));
  await joinGameHandler(request("player-b", { gameCode: created.gameCode, playerName: "guest1", password: "correct horse" }));
  await startGameHandler(request("host-a", { gameCode: created.gameCode }), { now: () => 1000 });
  await adminWrite("backendGameRooms/" + created.gameCode + "/status", "roundFinished");
  await adminWrite("backendGameRooms/" + created.gameCode + "/roundWinnerUid", "player-b");
  await adminWrite("backendGameRooms/" + created.gameCode + "/turnEndsAt", 0);

  await assert.rejects(
    startNextRoundHandler(request("player-b", { gameCode: created.gameCode, manualWord: "GARDEN" }), { now: () => 5000 }),
    error => error.code === "permission-denied"
  );
  const result = await startNextRoundHandler(
    request("host-a", { gameCode: created.gameCode, manualWord: "GARDEN" }), { now: () => 5000 }
  );
  assert.equal(result.roundNumber, 2);
  assert.equal(result.room.wordMasterUid, "host-a");
  assert.equal(result.room.currentPlayerUid, "player-b");
  assert.equal(result.room.wordPattern, "______");
  assert.equal("secretWord" in result.room, false);
  const secret = await adminRead("gameSecrets/" + created.gameCode + "/2");
  assert.equal(secret.word, "GARDEN");
  assert.equal(secret.authorizedWordMasterUid, "host-a");
});

test("winner-selected Word Master is authorized through a separate server-side choice", async () => {
  const created = await createGameHandler(request("host-a", {
    ...baseCreate, maxPlayers: 3, wordSelection: "Manual Word", manualWord: "ORCHARD",
    nextWordMaster: "Winner chooses Word Master"
  }));
  await joinGameHandler(request("player-b", { gameCode: created.gameCode, playerName: "guest1", password: "correct horse" }));
  await joinGameHandler(request("player-c", { gameCode: created.gameCode, playerName: "guest2", password: "correct horse" }));
  await startGameHandler(request("host-a", { gameCode: created.gameCode }), { now: () => 1000 });
  await adminWrite("backendGameRooms/" + created.gameCode + "/status", "roundFinished");
  await adminWrite("backendGameRooms/" + created.gameCode + "/roundWinnerUid", "player-b");
  await adminWrite("backendGameRooms/" + created.gameCode + "/turnEndsAt", 0);

  await assert.rejects(
    chooseNextWordMasterHandler(request("host-a", { gameCode: created.gameCode, targetUid: "player-c" })),
    error => error.code === "permission-denied"
  );
  const choice = await chooseNextWordMasterHandler(
    request("player-b", { gameCode: created.gameCode, targetUid: "player-c" })
  );
  assert.equal(choice.room.pendingNextWordMasterUid, "player-c");

  const result = await startNextRoundHandler(
    request("player-c", { gameCode: created.gameCode, manualWord: "GARDEN" }),
    { now: () => 5000 }
  );
  assert.equal(result.roundNumber, 2);
  assert.equal(result.room.wordMasterUid, "player-c");
  assert.equal(result.room.currentPlayerUid, "host-a");
  assert.equal(result.room.pendingNextWordMasterUid, "");
  const secret = await adminRead("gameSecrets/" + created.gameCode + "/2");
  assert.equal(secret.authorizedWordMasterUid, "player-c");
});

test("missed turns require the active current player and an expired server deadline", async () => {
  const created = await createGameHandler(request("host-a", {
    ...baseCreate, maxPlayers: 3, totalTurns: 10, wordSelection: "Manual Word", manualWord: "ORCHARD"
  }));
  await joinGameHandler(request("player-b", { gameCode: created.gameCode, playerName: "guest1", password: "correct horse" }));
  await joinGameHandler(request("player-c", { gameCode: created.gameCode, playerName: "guest2", password: "correct horse" }));
  await startGameHandler(request("host-a", { gameCode: created.gameCode }), { now: () => 1000 });

  await assert.rejects(
    missedTurnHandler(request("player-c", { gameCode: created.gameCode }), { now: () => 30000 }),
    error => error.code === "permission-denied"
  );
  await assert.rejects(
    missedTurnHandler(request("player-b", { gameCode: created.gameCode }), { now: () => 5000 }),
    error => error.code === "deadline-exceeded"
  );
  const missed = await missedTurnHandler(
    request("player-b", { gameCode: created.gameCode }), { now: () => 22000 }
  );
  assert.equal(missed.missedTurns, 1);
  assert.equal(missed.eliminated, false);
  assert.equal(missed.room.currentPlayerUid, "player-c");
  assert.equal(missed.room.completedTurns, 1);
});

test("third missed turn eliminates a player in a three-player game and advances the round", async () => {
  const created = await createGameHandler(request("host-a", {
    ...baseCreate, maxPlayers: 3, totalTurns: 10
  }));
  await joinGameHandler(request("player-b", { gameCode: created.gameCode, playerName: "guest1", password: "correct horse" }));
  await joinGameHandler(request("player-c", { gameCode: created.gameCode, playerName: "guest2", password: "correct horse" }));
  await startGameHandler(request("host-a", { gameCode: created.gameCode }), { now: () => 1000 });
  await adminWrite("backendGameRooms/" + created.gameCode + "/missedTurns/host-a", 2);
  await adminWrite("backendGameRooms/" + created.gameCode + "/turnEndsAt", 2000);

  const result = await missedTurnHandler(
    request("host-a", { gameCode: created.gameCode }), { now: () => 3000 }
  );
  assert.equal(result.missedTurns, 3);
  assert.equal(result.eliminated, true);
  const canonical = await adminRead("backendGameRooms/" + created.gameCode);
  assert.equal(canonical.eliminatedPlayers["host-a"], true);
  assert.equal(result.room.eliminatedPlayers["host-a"], true);
  assert.equal(result.room.currentPlayerUid, "player-b");
  assert.equal(result.room.completedTurns, 1);
});

test("missed turn can move the game into the final challenge", async () => {
  const created = await createGameHandler(request("host-a", {
    ...baseCreate, maxPlayers: 2, totalTurns: 5
  }));
  await joinGameHandler(request("player-b", { gameCode: created.gameCode, playerName: "guest1", password: "correct horse" }));
  await startGameHandler(request("host-a", { gameCode: created.gameCode }), { now: () => 1000 });
  await adminWrite("backendGameRooms/" + created.gameCode + "/totalTurns", 1);
  await adminWrite("backendGameRooms/" + created.gameCode + "/turnEndsAt", 2000);

  const result = await missedTurnHandler(
    request("host-a", { gameCode: created.gameCode }), { now: () => 3000 }
  );
  assert.equal(result.room.phase, "final");
  assert.equal(result.room.currentPlayerUid, "host-a");
  assert.equal(result.room.finalChallengePlayers[0], "host-a");
  assert.equal(result.room.finalChallengeIndex, 0);
  assert.equal(result.room.turnEndsAt, 23000);
});


test("the safe room view reveals the answer only after the round finishes", async () => {
  const created = await createGameHandler(request("host-a", baseCreate));
  await joinGameHandler(request("player-b", { gameCode: created.gameCode, playerName: "guest1", password: "correct horse" }));
  await startGameHandler(request("host-a", { gameCode: created.gameCode }), { now: () => 1000 });

  const playingView = await adminRead("gameRoomViews/" + created.gameCode);
  assert.equal(playingView.revealedWord, "");
  assert.match(playingView.wordPattern, /^[_ ]+$/);

  const secret = await adminRead("gameSecrets/" + created.gameCode + "/host-a");
  assert.ok(secret.word);
  const finished = await submitWholeWordGuessHandler(
    request("host-a", { gameCode: created.gameCode, guess: secret.word }),
    { now: () => 5000 }
  );
  assert.equal(finished.room.status, "roundFinished");

  const finishedView = await adminRead("gameRoomViews/" + created.gameCode);
  assert.equal(finishedView.revealedWord, secret.word.toUpperCase());
  assert.equal("secretWord" in finishedView, false);
  assert.equal("manualWord" in finishedView, false);
});

test("session restoration rejects roster tampering and stale membership state", async () => {
  const created = await createGameHandler(request("host-a", baseCreate));
  await joinGameHandler(request("player-b", {
    gameCode: created.gameCode, playerName: "guest1", password: "correct horse"
  }));

  const guestPath = "gameMemberships/" + created.gameCode + "/player-b";
  const roomPath = "backendGameRooms/" + created.gameCode;

  const originalRoom = await adminRead(roomPath);
  const originalMembership = await adminRead(guestPath);
  await adminWrite(roomPath, {
    ...originalRoom,
    players: {
      ...originalRoom.players,
      "player-b": { ...originalRoom.players["player-b"], isActive: false }
    }
  });
  await assert.rejects(
    getGameSessionHandler(request("player-b", { gameCode: created.gameCode })),
    error => error.code === "permission-denied"
  );

  await adminWrite(roomPath, originalRoom);
  await adminWrite(guestPath + "/isActive", false);
  await assert.rejects(
    getGameSessionHandler(request("player-b", { gameCode: created.gameCode })),
    error => error.code === "permission-denied"
  );

  await adminWrite(guestPath, originalMembership);
  await adminWrite(roomPath + "/players/player-b/isHost", true);
  await assert.rejects(
    getGameSessionHandler(request("player-b", { gameCode: created.gameCode })),
    error => error.code === "permission-denied"
  );
  await assert.rejects(
    getGameSessionHandler(request("player-b", { gameCode: created.gameCode })),
    error => error.code === "permission-denied"
  );
});

test("a player who has left cannot restore the former room session", async () => {
  const created = await createGameHandler(request("host-a", baseCreate));
  await joinGameHandler(request("player-b", {
    gameCode: created.gameCode, playerName: "guest1", password: "correct horse"
  }));

  await leaveGameHandler(request("player-b", { gameCode: created.gameCode }));

  await assert.rejects(
    getGameSessionHandler(request("player-b", { gameCode: created.gameCode })),
    error => error.code === "permission-denied"
  );
});

