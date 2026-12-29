import test, { before, beforeEach } from "node:test";
import assert from "node:assert/strict";

const projectId = "demo-fysi-backend";
process.env.GCLOUD_PROJECT = projectId;
process.env.FIREBASE_DATABASE_EMULATOR_HOST ||= "127.0.0.1:9002";
const { createGameHandler, joinGameHandler } = await import("../functions/index.js");

async function clearDatabase() {
  const response = await fetch("http://127.0.0.1:9002/.json?ns=" + projectId, {
    method: "PUT", headers: { "Content-Type": "application/json" }, body: "null"
  });
  assert.equal(response.ok, true, "database emulator reset should succeed");
}
const baseCreate = {
  playerName: "host1", roomType: "private", maxPlayers: 2, roomCapacity: 4,
  waitingPlayerGuesses: 2, wordSelection: "Random Word", manualWord: "",
  category: "Animals", secondsPerTurn: 20, totalTurns: 10,
  nextWordMaster: "Winner becomes Word Master", password: "correct horse"
};
before(async () => { await clearDatabase(); });
beforeEach(async () => { await clearDatabase(); });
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
  const base = "http://127.0.0.1:9002/";
  const room = await (await fetch(base + "backendGameRooms/" + result.gameCode + ".json?ns=" + projectId)).json();
  const view = await (await fetch(base + "gameRoomViews/" + result.gameCode + ".json?ns=" + projectId)).json();
  const listing = await (await fetch(base + "publicGameListings/" + result.gameCode + ".json?ns=" + projectId)).json();
  assert.equal(room.manualWord, "");
  assert.equal(room.passwordVerifier, null);
  assert.equal("manualWord" in view, false);
  assert.equal("passwordVerifier" in view, false);
  assert.equal(listing.wordSelection, "Random Word");
  assert.equal("password" in listing, false);
});

test("private room stores a salted password verifier and keeps its manual word out of shared views", async () => {
  const result = await createGameHandler(request("host-private", { ...baseCreate, wordSelection: "Manual Word", manualWord: "ORCHARD" }));
  assert.equal(result.manualWord, "ORCHARD");
  const base = "http://127.0.0.1:9002/";
  const room = await (await fetch(base + "backendGameRooms/" + result.gameCode + ".json?ns=" + projectId)).json();
  const view = await (await fetch(base + "gameRoomViews/" + result.gameCode + ".json?ns=" + projectId)).json();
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
  const member = await (await fetch("http://127.0.0.1:9002/gameMemberships/" + created.gameCode + "/player-b.json?ns=" + projectId)).json();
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
  const base = "http://127.0.0.1:9002/backendGameRooms/";
  const publicRoom = await createGameHandler(request("host-public", { ...baseCreate, roomType: "public" }));
  await fetch(base + publicRoom.gameCode + "/status.json?ns=" + projectId, {
    method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify("playing")
  });
  await assert.rejects(joinGameHandler(request("player-x", {
    gameCode: publicRoom.gameCode, playerName: "guestx"
  })), e => e.code === "failed-precondition");

  const privateRoom = await createGameHandler(request("host-private", baseCreate));
  await fetch(base + privateRoom.gameCode + "/status.json?ns=" + projectId, {
    method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify("playing")
  });
  const joined = await joinGameHandler(request("player-y", {
    gameCode: privateRoom.gameCode, playerName: "guesty", password: "correct horse"
  }));
  assert.equal(joined.room.status, "playing");
});

test("account suspension and room bans are enforced server-side", async () => {
  await fetch("http://127.0.0.1:9002/playerModeration/suspended-user.json?ns=" + projectId, {
    method: "PUT", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ action: "suspended", expiresAt: 0 })
  });
  await assert.rejects(createGameHandler(request("suspended-user", baseCreate)), e => e.code === "permission-denied");

  const created = await createGameHandler(request("host-a", baseCreate));
  await fetch("http://127.0.0.1:9002/backendGameRooms/" + created.gameCode + "/bannedPlayers/player-b.json?ns=" + projectId, {
    method: "PUT", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ bannedAt: 123, name: "guest1" })
  });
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
  await fetch("http://127.0.0.1:9002/playerModeration/warned-user.json?ns=" + projectId, {
    method: "PUT", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ action: "warning", reason: "Please follow the community guidelines." })
  });
  const result = await createGameHandler(request("warned-user", baseCreate));
  assert.equal(result.warning.action, "warning");
  assert.equal(result.warning.reason, "Please follow the community guidelines.");
});
