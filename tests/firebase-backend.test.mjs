import test, { before, beforeEach, after } from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import { initializeTestEnvironment } from "@firebase/rules-unit-testing";
import { ref, get, set } from "firebase/database";

const projectId = "demo-fysi-backend";
process.env.GCLOUD_PROJECT = projectId;
process.env.FIREBASE_DATABASE_EMULATOR_HOST ||= "127.0.0.1:9002";
const { createGameHandler, joinGameHandler, cleanupBackendForTests } = await import("../functions/index.js");
const rules = await readFile(new URL("../database.rules.target-draft.json", import.meta.url), "utf8");
const testEnv = await initializeTestEnvironment({
  projectId,
  database: { host: "127.0.0.1", port: 9002, rules }
});

async function adminRead(path) {
  return testEnv.withSecurityRulesDisabled(async context => {
    const snapshot = await get(ref(context.database(), path));
    return snapshot.val();
  });
}
async function adminWrite(path, value) {
  return testEnv.withSecurityRulesDisabled(async context => {
    await set(ref(context.database(), path), value);
  });
}
async function clearDatabase() {
  await adminWrite("/", null);
}
const baseCreate = {
  playerName: "host1", roomType: "private", maxPlayers: 2, roomCapacity: 4,
  waitingPlayerGuesses: 2, wordSelection: "Random Word", manualWord: "",
  category: "Animals", secondsPerTurn: 20, totalTurns: 10,
  nextWordMaster: "Winner becomes Word Master", password: "correct horse"
};
before(async () => { await clearDatabase(); });
beforeEach(async () => { await clearDatabase(); });
after(async () => { await cleanupBackendForTests(); await testEnv.cleanup(); });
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
  await assert.rejects(join("player-e", "guest5"), e => e.code === "failed-precondition");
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

