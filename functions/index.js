import { initializeApp, getApps, deleteApp } from "firebase-admin/app";
import { getDatabase as getAdminDatabase } from "firebase-admin/database";
import { onCall, HttpsError } from "firebase-functions/v2/https";
import { randomBytes, randomInt, scrypt as scryptCallback, timingSafeEqual } from "node:crypto";
import { promisify } from "node:util";
import { readFile } from "node:fs/promises";

const scrypt = promisify(scryptCallback);
const REGION = "us-central1";
const MAX_CODE_ATTEMPTS = 30;
const PASSWORD_KEY_LENGTH = 64;
const SCRYPT_OPTIONS = { N: 16384, r: 8, p: 1, maxmem: 64 * 1024 * 1024 };
const BLOCKED_WORDS = new Set([
  "SEX", "SEXY", "FUCK", "FUCKS", "FUCKED", "FUCKER", "FUCKERS", "FUCKING",
  "MOTHERFUCKER", "MOTHERFUCKERS", "SHIT", "SHITS", "SHITTY", "SHITHEAD",
  "BULLSHIT", "BITCH", "BITCHES", "ASS", "ASSHOLE", "ASSHOLES", "DUMBASS",
  "JACKASS", "BASTARD", "BASTARDS", "DICK", "DICKS", "COCK", "COCKS",
  "PUSSY", "CUNT", "CUNTS", "WHORE", "WHORES", "SLUT", "SLUTS", "PISS",
  "PISSED", "PISSER", "TITS", "BOOBS", "PENIS", "VAGINA", "BLOWJOB",
  "HANDJOB", "MASTURBATION", "PORNO", "PORN"
]);
const CATEGORIES = new Set(["Random", "Animals", "Food", "Places", "Nature", "Sports", "Movies", "Things"]);
const NEXT_WORD_MASTER_OPTIONS = new Set([
  "Same Word Master", "Winner becomes Word Master",
  "Host chooses Word Master", "Winner chooses Word Master"
]);
let dictionaryPromise;
let approvedWordBankPromise;

function getDatabase() {
  const projectId = process.env.GCLOUD_PROJECT || process.env.GCP_PROJECT || "demo-fysi-backend";
  const emulatorHost = process.env.FIREBASE_DATABASE_EMULATOR_HOST;
  const databaseUrl = process.env.FIREBASE_DATABASE_URL ||
    (emulatorHost ? "http://" + emulatorHost + "?ns=" + projectId : null);
  if (!databaseUrl) throw new Error("FIREBASE_DATABASE_URL must be configured before using the backend.");
  const appName = "fysi-game-backend";
  const app = getApps().find(existing => existing.name === appName) ||
    initializeApp({ projectId, databaseURL: databaseUrl }, appName);
  return getAdminDatabase(app);
}

function fail(code, message) { throw new HttpsError(code, message); }

function requireAuth(request) {
  const uid = request?.auth?.uid;
  if (typeof uid !== "string" || uid.length === 0) {
    fail("unauthenticated", "Please sign in before using online games.");
  }
  return uid;
}

function normalizeBlockedText(value) {
  return value.toUpperCase().normalize("NFD").replace(/[\u0300-\u036f]/g, "")
    .replaceAll("0", "O").replaceAll("1", "I").replaceAll("!", "I")
    .replaceAll("|", "I").replaceAll("2", "Z").replaceAll("3", "E")
    .replaceAll("4", "A").replaceAll("@", "A").replaceAll("5", "S")
    .replaceAll("$", "S").replaceAll("6", "G").replaceAll("7", "T")
    .replaceAll("8", "B");
}

function isAllowedWord(value) {
  const tokens = normalizeBlockedText(value).match(/[A-Z0-9]+/g) || [];
  if (tokens.length === 0) return false;
  const normalized = tokens.map(token => token.replace(/(.)\1+/g, "$1"));
  return !normalized.some(token => BLOCKED_WORDS.has(token)) &&
    !BLOCKED_WORDS.has(normalized.join(""));
}

function isValidPlayerName(value) {
  return typeof value === "string" && /^[a-z0-9]{1,7}$/.test(value) && isAllowedWord(value);
}


async function getApprovedWordBank() {
  if (!approvedWordBankPromise) {
    approvedWordBankPromise = readFile(new URL("./data/word_bank.json", import.meta.url), "utf8")
      .then(contents => JSON.parse(contents));
  }
  return approvedWordBankPromise;
}

async function getDictionary() {
  dictionaryPromise ||= readFile(new URL("./data/english_words.txt", import.meta.url), "utf8")
    .then(text => new Set(text.split(/\r?\n/).map(word =>
      word.trim().toLowerCase().normalize("NFD").replace(/[\u0300-\u036f]/g, "")
    ).filter(Boolean)));
  return dictionaryPromise;
}

async function isValidManualWord(value) {
  if (typeof value !== "string" || !/^[A-Za-z]+$/.test(value) || !isAllowedWord(value)) return false;
  return (await getDictionary()).has(value.toLowerCase());
}

function validateCreateRequest(data) {
  if (!data || typeof data !== "object" || Array.isArray(data)) fail("invalid-argument", "Game settings are missing.");
  if (!isValidPlayerName(data.playerName)) {
    fail("invalid-argument", "Player name must be 1–7 lowercase letters or numbers and family-friendly.");
  }
  if (data.roomType !== "public" && data.roomType !== "private") fail("invalid-argument", "Choose a valid room type.");
  if (!Number.isInteger(data.maxPlayers) || data.maxPlayers < 2 || data.maxPlayers > 4) {
    fail("invalid-argument", "Active player limit must be between 2 and 4.");
  }
  if (!Number.isInteger(data.roomCapacity) || data.roomCapacity < 4 || data.roomCapacity > 10 || data.roomCapacity < data.maxPlayers) {
    fail("invalid-argument", "Room capacity must be between 4 and 10 and at least the active player limit.");
  }
  if (!Number.isInteger(data.waitingPlayerGuesses) || data.waitingPlayerGuesses < 1 || data.waitingPlayerGuesses > 5) {
    fail("invalid-argument", "Waiting-player guesses must be between 1 and 5.");
  }
  if (![0, 20, 30, 45, 60].includes(data.secondsPerTurn)) fail("invalid-argument", "Choose a supported turn time.");
  if (![0, 5, 10, 15, 20, 30].includes(data.totalTurns)) fail("invalid-argument", "Choose a supported turn limit.");
  if (!CATEGORIES.has(data.category)) fail("invalid-argument", "Choose a supported category.");
  if (!NEXT_WORD_MASTER_OPTIONS.has(data.nextWordMaster)) fail("invalid-argument", "Choose a supported next-word-master setting.");

  // Public rooms are forced to the approved random word bank.
  const wordSelection = data.roomType === "public" ? "Random Word" : data.wordSelection;
  if (wordSelection !== "Random Word" && wordSelection !== "Manual Word") {
    fail("invalid-argument", "Choose a supported word-selection setting.");
  }
  const manualWord = wordSelection === "Manual Word" ? String(data.manualWord || "").trim().toUpperCase() : "";
  const password = data.roomType === "private" ? data.password : "";
  if (data.roomType === "private" &&
      (typeof password !== "string" || password.length < 1 || password.length > 128)) {
    fail("invalid-argument", "Private-room password must contain 1–128 characters.");
  }
  return {
    playerName: data.playerName, roomType: data.roomType, isPublic: data.roomType === "public",
    maxPlayers: data.maxPlayers, roomCapacity: data.roomCapacity,
    waitingPlayerGuesses: data.waitingPlayerGuesses, wordSelection, manualWord,
    category: data.category, secondsPerTurn: data.secondsPerTurn,
    totalTurns: data.totalTurns, nextWordMaster: data.nextWordMaster, password
  };
}

async function hashPassword(password) {
  const salt = randomBytes(16);
  const derived = await scrypt(password, salt, PASSWORD_KEY_LENGTH, SCRYPT_OPTIONS);
  return { algorithm: "scrypt-16384-8-1", salt: salt.toString("base64"), hash: Buffer.from(derived).toString("base64") };
}

async function verifyPassword(password, verifier) {
  if (!verifier || verifier.algorithm !== "scrypt-16384-8-1" ||
      typeof verifier.salt !== "string" || typeof verifier.hash !== "string") return false;
  try {
    const salt = Buffer.from(verifier.salt, "base64");
    const expected = Buffer.from(verifier.hash, "base64");
    if (salt.length !== 16 || expected.length !== PASSWORD_KEY_LENGTH) return false;
    const actual = Buffer.from(await scrypt(password, salt, PASSWORD_KEY_LENGTH, SCRYPT_OPTIONS));
    return timingSafeEqual(actual, expected);
  } catch { return false; }
}

async function getAccountModeration(db, uid, now) {
  const snapshot = await db.ref("playerModeration/" + uid).get();
  const moderation = snapshot.val() || {};
  if (moderation.action === "banned") fail("permission-denied", "This account is not allowed to use online games.");
  if (moderation.action === "suspended") {
    const expiresAt = Number(moderation.expiresAt || 0);
    if (expiresAt === 0 || expiresAt > now) {
      fail("permission-denied", "This account is temporarily suspended from online games.");
    }
  }
  if (moderation.action === "warning") {
    return { action: "warning", reason: String(moderation.reason || ""), createdAt: Number(moderation.createdAt || 0) };
  }
  return null;
}

function playerCount(room) { return Object.keys(room.players || {}).length; }

function buildSafeRoomView(room, revealedWord = "") {
  const players = {};
  for (const [uid, player] of Object.entries(room.players || {})) {
    players[uid] = {
      name: player.name, isHost: player.isHost === true,
      isActive: player.isActive === true, joinedAt: player.joinedAt
    };
  }
  // Room hosts need this limited, non-secret roster to offer an unban action.
  // Never copy arbitrary moderation fields from the canonical room.
  const bannedPlayers = {};
  for (const [uid, player] of Object.entries(room.bannedPlayers || {})) {
    if (!player || typeof player !== "object") continue;
    bannedPlayers[uid] = {
      name: String(player.name || "Former player"),
      bannedAt: Number(player.bannedAt || 0)
    };
  }
  return {
    gameCode: room.gameCode, hostUid: room.hostUid, hostName: room.hostName,
    wordMasterUid: room.wordMasterUid || "", currentPlayerUid: room.currentPlayerUid || "",
    roundNumber: Number(room.roundNumber || 0), phase: room.phase || "normal",
    turnEndsAt: Number(room.turnEndsAt || 0), completedTurns: Number(room.completedTurns || 0),
    actualCategory: room.actualCategory || room.category,
    roomType: room.roomType, isPublic: room.isPublic,
    maxPlayers: room.maxPlayers, roomCapacity: room.roomCapacity,
    currentPlayers: playerCount(room), waitingPlayerGuesses: room.waitingPlayerGuesses,
    wordSelection: room.wordSelection, category: room.category,
    secondsPerTurn: room.secondsPerTurn, totalTurns: room.totalTurns,
    nextWordMaster: room.nextWordMaster, status: room.status,
    roundWinnerUid: room.roundWinnerUid || "", roundWinnerName: room.roundWinnerName || "",
    wordPattern: room.wordPattern || "",
    revealedWord: room.status === "roundFinished" ? revealedWord : "",
    pendingNextWordMasterUid: room.pendingNextWordMasterUid || "",
    guessedLetters: room.guessedLetters || {}, scores: room.scores || {},
    missedTurns: room.missedTurns || {}, eliminatedPlayers: room.eliminatedPlayers || {},
    finalChallengePlayers: Array.isArray(room.finalChallengePlayers) ? room.finalChallengePlayers : [],
    finalChallengeIndex: Number(room.finalChallengeIndex || 0),
    createdAt: room.createdAt, revision: room.revision, players, bannedPlayers
  };
}

function buildPublicListing(room) {
  if (!room.isPublic || room.status !== "waiting") return null;
  return {
    gameCode: room.gameCode, hostName: room.hostName, category: room.category,
    wordSelection: "Random Word", secondsPerTurn: room.secondsPerTurn,
    totalTurns: room.totalTurns, currentPlayers: playerCount(room),
    roomCapacity: room.roomCapacity, maxPlayers: room.maxPlayers,
    createdAt: room.createdAt, status: "waiting", isPublic: true,
    revision: room.revision
  };
}

async function writeIfNewer(ref, value) {
  await ref.transaction(current => {
    if (current && Number(current.revision || 0) >= Number(value.revision || 0)) return;
    return value;
  }, undefined, false);
}

async function syncRoomProjections(db, room) {
  const code = room.gameCode;
  let revealedWord = "";
  if (room.status === "roundFinished") {
    const secretSnapshot = await db.ref("gameSecrets/" + code).get();
    const secrets = secretSnapshot.val() || {};
    const secretEntry = Object.values(secrets).find(secret =>
      secret && Number(secret.roundNumber) === Number(room.roundNumber) &&
      String(secret.authorizedWordMasterUid || "") === String(room.wordMasterUid || "")
    );
    if (typeof secretEntry?.word === "string") revealedWord = secretEntry.word.trim().toUpperCase();
  }
  await writeIfNewer(db.ref("gameRoomViews/" + code), buildSafeRoomView(room, revealedWord));
  const listing = buildPublicListing(room);
  if (listing) await writeIfNewer(db.ref("publicGameListings/" + code), listing);
  else await db.ref("publicGameListings/" + code).remove();
}

function buildMembership(room, uid) {
  const player = room.players[uid];
  return {
    gameCode: room.gameCode, name: player.name,
    isHost: player.isHost === true, isActive: player.isActive === true,
    joinedAt: player.joinedAt, roomType: room.roomType
  };
}

async function addNameHistory(db, room, uid, playerName, joinedAt) {
  await db.ref("playerNameHistory").push().set({
    playerUid: uid, playerName, gameCode: room.gameCode,
    gameCreatedAt: room.createdAt, joinedAt, roomType: room.roomType
  });
}

function safeResult(room, uid, warning = null, includeHostWord = false) {
  const result = { gameCode: room.gameCode, room: buildSafeRoomView(room), membership: buildMembership(room, uid) };
  if (warning) result.warning = warning;
  if (includeHostWord && uid === room.hostUid && room.wordSelection === "Manual Word") {
    result.manualWord = room.manualWord;
  }
  return result;
}

export async function createGameHandler(request, dependencies = {}) {
  const uid = requireAuth(request);
  const db = dependencies.database || getDatabase();
  const now = dependencies.now || Date.now;
  const randomCode = dependencies.randomCode || (() => String(randomInt(100000, 1000000)));
  const settings = validateCreateRequest(request.data);
  const createdAt = now();
  const warning = await getAccountModeration(db, uid, createdAt);

  if (settings.wordSelection === "Manual Word" && !(await isValidManualWord(settings.manualWord))) {
    fail("invalid-argument", "That manual word is not an approved, correctly spelled English word.");
  }

  const passwordVerifier = settings.isPublic ? null : await hashPassword(settings.password);
  const roomBase = {
    hostUid: uid, hostName: settings.playerName, roomType: settings.roomType,
    isPublic: settings.isPublic, maxPlayers: settings.maxPlayers,
    roomCapacity: settings.roomCapacity, waitingPlayerGuesses: settings.waitingPlayerGuesses,
    wordSelection: settings.wordSelection, manualWord: settings.manualWord,
    passwordVerifier, category: settings.category, secondsPerTurn: settings.secondsPerTurn,
    totalTurns: settings.totalTurns, nextWordMaster: settings.nextWordMaster,
    status: "waiting", createdAt, lastPlayedAt: createdAt, revision: 1,
    bannedPlayers: {},
    players: { [uid]: { uid, name: settings.playerName, isHost: true, isActive: true, joinedAt: createdAt } }
  };

  let createdRoom = null;
  for (let attempt = 0; attempt < MAX_CODE_ATTEMPTS; attempt++) {
    const code = randomCode();
    if (!/^\d{6}$/.test(code)) continue;
    const room = { ...roomBase, gameCode: code };
    const result = await db.ref("backendGameRooms/" + code).transaction(
      current => current === null ? room : undefined, undefined, false
    );
    if (result.committed) { createdRoom = result.snapshot.val(); break; }
  }
  if (!createdRoom) fail("resource-exhausted", "A game code could not be reserved. Please try again.");

  try {
    await db.ref("gameMemberships/" + createdRoom.gameCode + "/" + uid).set(buildMembership(createdRoom, uid));
    await addNameHistory(db, createdRoom, uid, settings.playerName, createdAt);
    await syncRoomProjections(db, createdRoom);
  } catch (error) {
    console.error("createGame projection failed", error);
    fail("internal", "The game was reserved but could not be prepared. Please try again.");
  }
  return safeResult(createdRoom, uid, warning, true);
}

export async function joinGameHandler(request, dependencies = {}) {
  const uid = requireAuth(request);
  const db = dependencies.database || getDatabase();
  const now = dependencies.now || Date.now;
  const data = request.data || {};
  const gameCode = data.gameCode;
  const playerName = data.playerName;
  const enteredPassword = data.password === undefined ? "" : data.password;

  if (typeof gameCode !== "string" || !/^\d{6}$/.test(gameCode)) fail("invalid-argument", "Game code must contain exactly 6 digits.");
  if (!isValidPlayerName(playerName)) fail("invalid-argument", "Player name must be 1–7 lowercase letters or numbers and family-friendly.");
  if (typeof enteredPassword !== "string" || enteredPassword.length > 128) fail("invalid-argument", "Invalid room password.");

  const currentTime = now();
  const warning = await getAccountModeration(db, uid, currentTime);
  const roomRef = db.ref("backendGameRooms/" + gameCode);
  const initialSnapshot = await roomRef.get();
  if (!initialSnapshot.exists()) fail("not-found", "Game not found.");

  const initialRoom = initialSnapshot.val();
  if (initialRoom.roomType === "private" &&
      !(await verifyPassword(enteredPassword, initialRoom.passwordVerifier))) {
    fail("permission-denied", "Incorrect game password.");
  }
  // Reject an existing room ban before entering the RTDB transaction. This
  // also avoids depending on an initially empty local transaction cache.
  if (initialRoom.bannedPlayers && initialRoom.bannedPlayers[uid]) {
    fail("permission-denied", "The host has banned you from this room.");
  }

  let abortReason = "not-committed";
  const transaction = await roomRef.transaction(current => {
    // The first transaction callback may receive the local cache value (null)
    // before the server value is fetched. Use the successful read above as the
    // initial candidate; RTDB will retry with the latest server value if its
    // compare-and-set detects that another operation changed the room.
    const sourceRoom = current ?? initialRoom;
    if (!sourceRoom) { abortReason = "room-missing"; return; }
    const room = JSON.parse(JSON.stringify(sourceRoom));
    const status = room.status || "waiting";
    const canJoin = status === "waiting" ||
      (room.roomType === "private" && (status === "playing" || status === "roundFinished"));
    if (!canJoin) { abortReason = "status-" + status; return; }
    if (room.bannedPlayers && room.bannedPlayers[uid]) { abortReason = "room-banned"; return; }

    const players = room.players || {};
    if (room.isPublic && !players[room.hostUid]) { abortReason = "public-host-missing"; return; }
    const orderedPlayers = Object.entries(players)
      .sort((a, b) => Number(a[1].joinedAt || 0) - Number(b[1].joinedAt || 0));
    const existing = players[uid];

    if (existing) {
      existing.name = playerName;
      existing.isHost = uid === room.hostUid;
      if (typeof existing.isActive !== "boolean") {
        const index = orderedPlayers.findIndex(entry => entry[0] === uid);
        existing.isActive = index >= 0 && index < room.maxPlayers;
      }
    } else {
      if (orderedPlayers.length >= room.roomCapacity) { abortReason = "room-capacity"; return; }
      const activeCount = orderedPlayers.reduce((count, entry) => {
        const player = entry[1];
        const active = typeof player.isActive === "boolean" ? player.isActive : count < room.maxPlayers;
        return count + (active ? 1 : 0);
      }, 0);
      room.players[uid] = {
        uid, name: playerName, isHost: false,
        isActive: activeCount < room.maxPlayers, joinedAt: currentTime
      };
    }
    room.revision = Number(room.revision || 0) + 1;
    return room;
  }, undefined, false);

  if (!transaction.committed) {
    const latest = transaction.snapshot?.val();
    console.warn("joinGame transaction aborted", { gameCode, uid, abortReason, roomStatus: latest?.status, roomType: latest?.roomType, roomIsPublic: latest?.isPublic, roomCapacity: latest?.roomCapacity, playerCount: Object.keys(latest?.players || {}).length });
    // The transaction snapshot can be empty after an intentional abort, so
    // use the callback's validated abort reason rather than relying on it.
    if (abortReason === "room-banned" || latest?.bannedPlayers?.[uid]) {
      fail("permission-denied", "The host has banned you from this room.");
    }
    if (abortReason === "public-host-missing" || (latest?.isPublic && !latest?.players?.[latest?.hostUid])) {
      fail("failed-precondition", "The host is no longer in this public game.");
    }
    if (abortReason.startsWith("status-")) {
      fail("failed-precondition", "This game is no longer accepting players.");
    }
    if (abortReason === "room-capacity") {
      fail("resource-exhausted", "This game has reached its room capacity.");
    }
    fail("failed-precondition", "This game is full or is no longer accepting players.");
  }

  const room = transaction.snapshot.val();
  const player = room.players[uid];
  await db.ref("gameMemberships/" + gameCode + "/" + uid).set(buildMembership(room, uid));
  await addNameHistory(db, room, uid, playerName, player.joinedAt);
  await syncRoomProjections(db, room);
  return safeResult(room, uid, warning, true);
}

/**
 * Restores an existing authenticated room session without rejoining the room.
 * Both the membership record and canonical roster must agree; a room code
 * alone never grants access. The safe response never includes room secrets.
 */
export async function getGameSessionHandler(request, dependencies = {}) {
  const uid = requireAuth(request);
  const db = dependencies.database || getDatabase();
  const now = dependencies.now || Date.now;
  const gameCode = request.data?.gameCode;
  if (typeof gameCode !== "string" || !/^\\d{6}$/.test(gameCode)) {
    fail("invalid-argument", "Game code must contain exactly 6 digits.");
  }

  const [membershipSnapshot, roomSnapshot] = await Promise.all([
    db.ref("gameMemberships/" + gameCode + "/" + uid).get(),
    db.ref("backendGameRooms/" + gameCode).get()
  ]);
  if (!membershipSnapshot.exists() || !roomSnapshot.exists()) {
    fail("permission-denied", "You are no longer a member of this game.");
  }

  const room = roomSnapshot.val();
  const player = room.players?.[uid];
  const storedMembership = membershipSnapshot.val();
  if (!player || !storedMembership ||
      storedMembership.gameCode !== gameCode ||
      storedMembership.name !== player.name ||
      storedMembership.isHost !== (player.isHost === true) ||
      storedMembership.isActive !== (player.isActive === true) ||
      Number(storedMembership.joinedAt) !== Number(player.joinedAt) ||
      storedMembership.roomType !== room.roomType) {
    fail("permission-denied", "Your game membership could not be verified.");
  }

  const warning = await getAccountModeration(db, uid, now());
  return safeResult(room, uid, warning, true);
}

function orderedRoomPlayers(room) {
  return Object.entries(room.players || {})
    .filter(([uid, player]) => Boolean(uid) && player && typeof player === "object")
    .sort((a, b) => Number(a[1].joinedAt || 0) - Number(b[1].joinedAt || 0));
}

async function transactCanonicalRoom(db, gameCode, mutate) {
  const ref = db.ref("backendGameRooms/" + gameCode);
  const initialSnapshot = await ref.get();
  if (!initialSnapshot.exists()) fail("not-found", "Game not found.");
  const initialRoom = initialSnapshot.val();
  let abortReason = "not-committed";
  const result = await ref.transaction(current => {
    const source = current ?? initialRoom;
    if (!source) { abortReason = "room-missing"; return; }
    const room = JSON.parse(JSON.stringify(source));
    const accepted = mutate(room, reason => { abortReason = reason; });
    if (!accepted) return;
    room.revision = Number(room.revision || 0) + 1;
    return room;
  }, undefined, false);
  if (!result.committed) {
    if (abortReason === "not-committed") fail("failed-precondition", "The room changed. Please refresh and try again.");
    if (abortReason === "not-found") fail("not-found", "Game not found.");
    if (abortReason === "not-member") fail("permission-denied", "You are no longer a member of this room.");
    if (abortReason === "not-host") fail("permission-denied", "Only the current host can manage players.");
    if (abortReason === "target-missing") fail("not-found", "That player is no longer in this room.");
    if (abortReason === "not-playing") fail("failed-precondition", "This game is not accepting letter guesses.");
    if (abortReason === "not-turn") fail("permission-denied", "It is not your turn.");
    if (abortReason === "deadline") fail("deadline-exceeded", "Your turn has expired.");
    if (abortReason === "already-guessed") fail("already-exists", "That letter was already guessed.");
    if (abortReason === "round-changed") fail("aborted", "The round changed. Please try again.");
    if (abortReason === "invalid-guess") fail("invalid-argument", "Enter a whole-word guess.");
    if (abortReason === "invalid-action") fail("invalid-argument", "Unsupported moderation action.");
    fail("failed-precondition", "This room cannot be updated right now.");
  }
  return result.snapshot.val();
}

export async function leaveGameHandler(request, dependencies = {}) {
  const uid = requireAuth(request);
  const db = dependencies.database || getDatabase();
  const data = request.data || {};
  const gameCode = data.gameCode;
  if (typeof gameCode !== "string" || !/^\d{6}$/.test(gameCode)) {
    fail("invalid-argument", "Game code must contain exactly 6 digits.");
  }

  const room = await transactCanonicalRoom(db, gameCode, (draft, reject) => {
    if (!draft.players?.[uid]) { reject("not-member"); return false; }
    const originalOrder = orderedRoomPlayers(draft).map(([playerUid]) => playerUid);
    const oldHostUid = draft.hostUid || "";
    const oldMasterUid = draft.wordMasterUid || "";
    const oldCurrentUid = draft.currentPlayerUid || "";
    delete draft.players[uid];

    const remaining = orderedRoomPlayers(draft).map(([playerUid]) => playerUid);
    if (!remaining.length) {
      draft.status = "closed";
      draft.closedAt = Date.now();
      draft.hostUid = "";
      draft.hostName = "";
      draft.wordMasterUid = "";
      draft.currentPlayerUid = "";
      draft.turnEndsAt = 0;
      draft.players = {};
      return true;
    }

    const activeRemaining = remaining.filter(playerUid => draft.players[playerUid].isActive === true);
    if (oldHostUid === uid || !draft.players[oldHostUid]) {
      const nextHost = activeRemaining[0] || remaining[0];
      draft.hostUid = nextHost;
      draft.hostName = draft.players[nextHost].name || "Player";
      for (const playerUid of remaining) draft.players[playerUid].isHost = playerUid === nextHost;
      draft.hostDisconnectedAt = null;
    }

    if (oldMasterUid === uid) {
      draft.wordMasterUid = activeRemaining[0] || "";
    }

    if (oldCurrentUid === uid) {
      const eligible = activeRemaining.filter(playerUid =>
        playerUid !== draft.wordMasterUid && draft.eliminatedPlayers?.[playerUid] !== true
      );
      let next = eligible[0] || activeRemaining[0] || "";
      const oldIndex = originalOrder.indexOf(uid);
      if (oldIndex >= 0) {
        for (let step = 1; step <= originalOrder.length; step++) {
          const candidate = originalOrder[(oldIndex + step) % originalOrder.length];
          if (eligible.includes(candidate)) { next = candidate; break; }
        }
      }
      draft.currentPlayerUid = next;
      draft.turnEndsAt = next && Number(draft.secondsPerTurn || 0) > 0
        ? Date.now() + Number(draft.secondsPerTurn) * 1000 : 0;
    }

    if (activeRemaining.length === 1) {
      draft.currentPlayerUid = activeRemaining[0];
      draft.wordMasterUid = "";
      draft.phase = "normal";
      draft.turnEndsAt = Number(draft.secondsPerTurn || 0) > 0
        ? Date.now() + Number(draft.secondsPerTurn) * 1000 : 0;
    } else if (!activeRemaining.length) {
      draft.currentPlayerUid = "";
      draft.turnEndsAt = 0;
    }
    return true;
  });

  await db.ref("gameMemberships/" + gameCode + "/" + uid).remove();
  await syncRoomProjections(db, room);
  return { gameCode, status: room.status, remainingPlayers: playerCount(room) };
}

export async function moderateRoomPlayerHandler(request, dependencies = {}) {
  const uid = requireAuth(request);
  const db = dependencies.database || getDatabase();
  const data = request.data || {};
  const gameCode = data.gameCode;
  const targetUid = data.targetUid;
  const action = data.action;
  if (typeof gameCode !== "string" || !/^\d{6}$/.test(gameCode)) fail("invalid-argument", "Game code must contain exactly 6 digits.");
  if (typeof targetUid !== "string" || !targetUid || targetUid.length > 128 || targetUid === uid) {
    fail("invalid-argument", "Choose another player to manage.");
  }
  if (!["kick", "ban", "unban"].includes(action)) fail("invalid-argument", "Unsupported moderation action.");

  let targetName = "Player";
  const room = await transactCanonicalRoom(db, gameCode, (draft, reject) => {
    if (draft.hostUid !== uid || !draft.players?.[uid]?.isHost) {
      reject("not-host"); return false;
    }
    if (action === "unban") {
      if (!draft.bannedPlayers?.[targetUid]) { reject("target-missing"); return false; }
      targetName = String(draft.bannedPlayers[targetUid].name || "Player");
      delete draft.bannedPlayers[targetUid];
      return true;
    }
    const target = draft.players?.[targetUid];
    if (!target) { reject("target-missing"); return false; }
    targetName = String(target.name || "Player");
    const originalOrder = orderedRoomPlayers(draft).map(([playerUid]) => playerUid);
    const wasWordMaster = draft.wordMasterUid === targetUid;
    const wasCurrentPlayer = draft.currentPlayerUid === targetUid;
    if (action === "ban") {
      draft.bannedPlayers ||= {};
      draft.bannedPlayers[targetUid] = {
        bannedAt: Date.now(), name: targetName
      };
    }
    delete draft.players[targetUid];

    const remaining = orderedRoomPlayers(draft).map(([playerUid]) => playerUid);
    const activeRemaining = remaining.filter(playerUid => draft.players[playerUid].isActive === true);
    if (wasWordMaster) draft.wordMasterUid = activeRemaining[0] || "";
    if (wasCurrentPlayer) {
      const eligible = activeRemaining.filter(playerUid =>
        playerUid !== draft.wordMasterUid && draft.eliminatedPlayers?.[playerUid] !== true
      );
      let next = eligible[0] || activeRemaining[0] || "";
      const oldIndex = originalOrder.indexOf(targetUid);
      if (oldIndex >= 0) {
        for (let step = 1; step <= originalOrder.length; step++) {
          const candidate = originalOrder[(oldIndex + step) % originalOrder.length];
          if (eligible.includes(candidate)) { next = candidate; break; }
        }
      }
      draft.currentPlayerUid = next;
      draft.turnEndsAt = next && Number(draft.secondsPerTurn || 0) > 0
        ? Date.now() + Number(draft.secondsPerTurn) * 1000 : 0;
    }
    if (activeRemaining.length === 1) {
      draft.currentPlayerUid = activeRemaining[0];
      draft.wordMasterUid = "";
      draft.phase = "normal";
      draft.turnEndsAt = Number(draft.secondsPerTurn || 0) > 0
        ? Date.now() + Number(draft.secondsPerTurn) * 1000 : 0;
    } else if (!activeRemaining.length) {
      draft.currentPlayerUid = "";
      draft.turnEndsAt = 0;
    }
    return true;
  });

  if (action === "unban") {
    await syncRoomProjections(db, room);
    return { gameCode, action, targetUid, targetName };
  }

  await db.ref("gameMemberships/" + gameCode + "/" + targetUid).remove();
  if (action === "ban") {
    const notificationRef = db.ref("playerNotifications/" + targetUid).push();
    await notificationRef.set({
      title: "Banned from a game room",
      message: "The host banned you from room " + gameCode + ". You can still view this notice in your FySi notifications.",
      type: "room_ban", gameCode, createdAt: Date.now(), read: false
    });
  }
  await syncRoomProjections(db, room);
  return { gameCode, action, targetUid, targetName };
}


export async function startGameHandler(request, dependencies = {}) {
  const uid = requireAuth(request);
  const db = dependencies.database || getDatabase();
  const now = dependencies.now || Date.now;
  const data = request.data || {};
  const gameCode = data.gameCode;
  if (typeof gameCode !== "string" || !/^\d{6}$/.test(gameCode)) {
    fail("invalid-argument", "Game code must contain exactly 6 digits.");
  }

  const initial = await db.ref("backendGameRooms/" + gameCode).get();
  if (!initial.exists()) fail("not-found", "Game not found.");
  const initialRoom = initial.val();
  if (initialRoom.hostUid !== uid || initialRoom.players?.[uid]?.isHost !== true) {
    fail("permission-denied", "Only the current host can start this game.");
  }
  if (initialRoom.status !== "waiting") fail("failed-precondition", "This game has already started or is closed.");

  const activePlayers = orderedRoomPlayers(initialRoom)
    .filter(([playerUid, player]) => player.isActive === true)
    .map(([playerUid]) => playerUid);
  if (activePlayers.length < 2) fail("failed-precondition", "At least 2 active players are required to start.");

  let secretWord = "";
  let actualCategory = initialRoom.category || "Random";
  let wordMasterUid = "";
  let currentPlayerUid = activePlayers[0];

  if (initialRoom.wordSelection === "Manual Word") {
    if (initialRoom.roomType !== "private" || typeof initialRoom.manualWord !== "string" ||
        !(await isValidManualWord(initialRoom.manualWord))) {
      fail("failed-precondition", "The manual word is no longer valid. Please recreate the room.");
    }
    secretWord = initialRoom.manualWord.trim().toUpperCase();
    wordMasterUid = uid;
    currentPlayerUid = activePlayers.find(playerUid => playerUid !== uid) || "";
    if (!currentPlayerUid) fail("failed-precondition", "At least 2 active players are required.");
  } else {
    const bank = await getApprovedWordBank();
    let categories = Object.keys(bank);
    if (actualCategory !== "Random") categories = categories.filter(category => category === actualCategory);
    const pool = categories.flatMap(category =>
      (bank[category] || []).filter(word => isAllowedWord(word)).map(word => ({ word, category }))
    );
    if (!pool.length) fail("failed-precondition", "No approved words are available for this category.");
    const selected = pool[randomInt(pool.length)];
    secretWord = selected.word;
    actualCategory = selected.category;
  }

  const timestamp = now();
  const scores = Object.fromEntries(activePlayers.map(playerUid => [playerUid, 0]));
  const missedTurns = Object.fromEntries(activePlayers.map(playerUid => [playerUid, 0]));
  const secretRef = db.ref("gameSecrets/" + gameCode + "/" + (wordMasterUid || uid));
  await secretRef.set({
    word: secretWord, category: actualCategory, roundNumber: 1,
    authorizedWordMasterUid: wordMasterUid, createdAt: timestamp
  });

  let abortReason = "";
  const transaction = await db.ref("backendGameRooms/" + gameCode).transaction(current => {
    const room = current || initialRoom;
    if (!room || room.status !== "waiting") { abortReason = "already-started"; return; }
    if (room.hostUid !== uid || room.players?.[uid]?.isHost !== true) { abortReason = "not-host"; return; }
    const currentActive = orderedRoomPlayers(room)
      .filter(([playerUid, player]) => player.isActive === true).map(([playerUid]) => playerUid);
    if (currentActive.length < 2) { abortReason = "too-few-players"; return; }
    // Membership may have changed since the preflight read. Recompute all initial state
    // from the transaction's latest roster to avoid starting with departed players.
    const latestWordMaster = room.wordSelection === "Manual Word" ? uid : "";
    const latestCurrent = room.wordSelection === "Manual Word"
      ? currentActive.find(playerUid => playerUid !== uid) || ""
      : currentActive[0];
    if (!latestCurrent) { abortReason = "too-few-players"; return; }
    return {
      ...room, status: "playing", roundNumber: 1, phase: "normal",
      wordMasterUid: latestWordMaster, currentPlayerUid: latestCurrent,
      wordPattern: secretWord.replace(/[A-Z]/g, "_"), pendingNextWordMasterUid: "",
      turnEndsAt: Number(room.secondsPerTurn || 0) > 0 ? timestamp + Number(room.secondsPerTurn) * 1000 : 0,
      completedTurns: 0, roundWinnerUid: "", roundWinnerName: "",
      actualCategory, guessedLetters: {}, scores: Object.fromEntries(currentActive.map(id => [id, 0])),
      missedTurns: Object.fromEntries(currentActive.map(id => [id, 0])),
      eliminatedPlayers: {}, finalChallengePlayers: [], finalChallengeIndex: 0,
      revision: Number(room.revision || 0) + 1
    };
  }, undefined, false);

  if (!transaction.committed) {
    await secretRef.remove();
    if (abortReason === "not-host") fail("permission-denied", "Only the current host can start this game.");
    if (abortReason === "too-few-players") fail("failed-precondition", "At least 2 active players are required to start.");
    fail("failed-precondition", "This game has already started or is closed.");
  }

  const room = transaction.snapshot.val();
  // Keep the answer in a separate server-only node, never in the shared room view.
  await syncRoomProjections(db, room);
  await db.ref("publicGameListings/" + gameCode).remove();
  return { gameCode, status: room.status, roundNumber: room.roundNumber, currentPlayerUid: room.currentPlayerUid, wordMasterUid: room.wordMasterUid || "", actualCategory: room.actualCategory };
}


export async function submitLetterGuessHandler(request, dependencies = {}) {
  const uid = requireAuth(request);
  const db = dependencies.database || getDatabase();
  const now = dependencies.now || Date.now;
  const data = request.data || {};
  const gameCode = data.gameCode;
  const letter = typeof data.letter === "string" ? data.letter.toUpperCase() : "";
  if (typeof gameCode !== "string" || !/^\d{6}$/.test(gameCode)) {
    fail("invalid-argument", "Game code must contain exactly 6 digits.");
  }
  if (!/^[A-Z]$/.test(letter)) fail("invalid-argument", "Choose one English letter.");

  const before = await db.ref("backendGameRooms/" + gameCode).get();
  if (!before.exists()) fail("not-found", "Game not found.");
  const initialRoom = before.val();
  const secretSnapshot = await db.ref("gameSecrets/" + gameCode).get();
  const secrets = secretSnapshot.val() || {};
  const secretEntry = Object.values(secrets).find(secret =>
    secret && Number(secret.roundNumber) === Number(initialRoom.roundNumber) &&
    String(secret.authorizedWordMasterUid || "") === String(initialRoom.wordMasterUid || "")
  );
  const answer = typeof secretEntry?.word === "string" ? secretEntry.word.toUpperCase() : "";
  if (!answer) fail("failed-precondition", "The protected answer for this round is unavailable.");

  const timestamp = now();
  let outcome = "";
  let points = 0;
  const room = await transactCanonicalRoom(db, gameCode, (draft, reject) => {
    if (!draft.players?.[uid] || draft.players[uid].isActive !== true) {
      reject("not-member"); return false;
    }
    if (draft.status !== "playing" || draft.phase !== "normal") {
      reject("not-playing"); return false;
    }
    if (draft.currentPlayerUid !== uid) { reject("not-turn"); return false; }
    const deadline = Number(draft.turnEndsAt || 0);
    if (Number(draft.secondsPerTurn || 0) > 0 && deadline > 0 && deadline <= timestamp) {
      reject("deadline"); return false;
    }
    if (Number(draft.roundNumber || 0) !== Number(secretEntry.roundNumber)) {
      reject("round-changed"); return false;
    }
    if (draft.guessedLetters?.[letter]) { reject("already-guessed"); return false; }

    draft.guessedLetters ||= {};
    draft.guessedLetters[letter] = true;
    // Publish only the masked answer pattern with letters already guessed.
    // The full answer remains in the protected gameSecrets node.
    draft.wordPattern = [...answer].map(character => {
      if (character === " " || !/[A-Z]/.test(character) ||
          draft.guessedLetters[character] === true) return character;
      return "_";
    }).join("");
    const occurrences = [...answer].filter(character => character === letter).length;
    if (occurrences > 0) {
      points = occurrences;
      draft.scores ||= {};
      draft.scores[uid] = Number(draft.scores[uid] || 0) + occurrences;
      const complete = [...answer].every(character =>
        character === " " || draft.guessedLetters[character] === true
      );
      if (complete) {
        draft.status = "roundFinished";
        draft.roundWinnerUid = uid;
        draft.roundWinnerName = draft.players[uid].name || "Player";
        draft.turnEndsAt = 0;
        outcome = "round-finished";
      } else {
        draft.turnEndsAt = Number(draft.secondsPerTurn || 0) > 0
          ? timestamp + Number(draft.secondsPerTurn) * 1000 : 0;
        outcome = "correct";
      }
      return true;
    }

    const active = orderedRoomPlayers(draft)
      .filter(([, player]) => player.isActive === true)
      .map(([playerUid]) => playerUid);
    const eliminated = draft.eliminatedPlayers || {};
    const masterUid = String(draft.wordMasterUid || "");
    const currentIndex = active.indexOf(uid);
    let nextUid = "";
    for (let step = 1; step <= active.length; step++) {
      const candidate = active[(Math.max(currentIndex, 0) + step) % active.length];
      if (eliminated[candidate] !== true && candidate !== masterUid) {
        nextUid = candidate;
        break;
      }
    }
    if (!nextUid) {
      draft.status = "roundFinished";
      draft.turnEndsAt = 0;
      outcome = "round-finished";
      return true;
    }

    draft.currentPlayerUid = nextUid;
    draft.completedTurns = Number(draft.completedTurns || 0) + 1;
    const totalTurns = Number(draft.totalTurns || 0);
    if (totalTurns > 0 && draft.completedTurns >= totalTurns) {
      const finalPlayers = active.filter(playerUid =>
        eliminated[playerUid] !== true && playerUid !== masterUid
      );
      draft.phase = "final";
      draft.finalChallengePlayers = finalPlayers;
      draft.finalChallengeIndex = 0;
      if (finalPlayers.length === 0) {
        draft.status = "roundFinished";
        draft.turnEndsAt = 0;
      } else {
        draft.currentPlayerUid = finalPlayers[0];
        draft.turnEndsAt = timestamp + 20000;
      }
      outcome = "incorrect";
      return true;
    }
    draft.turnEndsAt = Number(draft.secondsPerTurn || 0) > 0
      ? timestamp + Number(draft.secondsPerTurn) * 1000 : 0;
    outcome = "incorrect";
    return true;
  });

  await syncRoomProjections(db, room);
  return { gameCode, outcome, points, room: buildSafeRoomView(room) };
}


export async function submitWholeWordGuessHandler(request, dependencies = {}) {
  const uid = requireAuth(request);
  const db = dependencies.database || getDatabase();
  const now = dependencies.now || Date.now;
  const data = request.data || {};
  const gameCode = data.gameCode;
  const guess = typeof data.guess === "string" ? data.guess.trim().toUpperCase() : "";
  if (typeof gameCode !== "string" || !/^\d{6}$/.test(gameCode)) {
    fail("invalid-argument", "Game code must contain exactly 6 digits.");
  }
  if (guess.length > 64 || (guess && !/^[A-Z ]+$/.test(guess))) {
    fail("invalid-argument", "Enter a valid whole-word guess.");
  }

  const before = await db.ref("backendGameRooms/" + gameCode).get();
  if (!before.exists()) fail("not-found", "Game not found.");
  const initialRoom = before.val();
  const secretSnapshot = await db.ref("gameSecrets/" + gameCode).get();
  const secrets = secretSnapshot.val() || {};
  const secretEntry = Object.values(secrets).find(secret =>
    secret && Number(secret.roundNumber) === Number(initialRoom.roundNumber) &&
    String(secret.authorizedWordMasterUid || "") === String(initialRoom.wordMasterUid || "")
  );
  const answer = typeof secretEntry?.word === "string" ? secretEntry.word.trim().toUpperCase() : "";
  if (!answer) fail("failed-precondition", "The protected answer for this round is unavailable.");

  const timestamp = now();
  let outcome = "";
  const room = await transactCanonicalRoom(db, gameCode, (draft, reject) => {
    if (!draft.players?.[uid] || draft.players[uid].isActive !== true) {
      reject("not-member"); return false;
    }
    if (draft.status !== "playing") {
      reject("not-playing"); return false;
    }
    if (draft.currentPlayerUid !== uid) {
      reject("not-turn"); return false;
    }
    if (Number(draft.roundNumber || 0) !== Number(secretEntry.roundNumber)) {
      reject("round-changed"); return false;
    }
    const deadline = Number(draft.turnEndsAt || 0);
    if (deadline > 0 && deadline <= timestamp) {
      reject("deadline"); return false;
    }

    if (draft.phase === "normal") {
      if (!guess) { reject("invalid-guess"); return false; }
      if (guess === answer) {
        draft.status = "roundFinished";
        draft.roundWinnerUid = uid;
        draft.roundWinnerName = draft.players[uid].name || "Player";
        draft.turnEndsAt = 0;
        outcome = "correct";
        return true;
      }
      const active = orderedRoomPlayers(draft)
        .filter(([, player]) => player.isActive === true)
        .map(([playerUid]) => playerUid);
      const eliminated = draft.eliminatedPlayers || {};
      const masterUid = String(draft.wordMasterUid || "");
      const currentIndex = active.indexOf(uid);
      let nextUid = "";
      for (let step = 1; step <= active.length; step++) {
        const candidate = active[(Math.max(currentIndex, 0) + step) % active.length];
        if (eliminated[candidate] !== true && candidate !== masterUid) {
          nextUid = candidate; break;
        }
      }
      if (!nextUid) {
        draft.status = "roundFinished";
        draft.turnEndsAt = 0;
      } else {
        draft.currentPlayerUid = nextUid;
        draft.completedTurns = Number(draft.completedTurns || 0) + 1;
        const totalTurns = Number(draft.totalTurns || 0);
        if (totalTurns > 0 && draft.completedTurns >= totalTurns) {
          const finalPlayers = active.filter(playerUid =>
            eliminated[playerUid] !== true && playerUid !== masterUid
          );
          draft.phase = "final";
          draft.finalChallengePlayers = finalPlayers;
          draft.finalChallengeIndex = 0;
          if (finalPlayers.length === 0) {
            draft.status = "roundFinished";
            draft.turnEndsAt = 0;
          } else {
            draft.currentPlayerUid = finalPlayers[0];
            draft.turnEndsAt = timestamp + 20000;
          }
        } else {
          draft.turnEndsAt = Number(draft.secondsPerTurn || 0) > 0
            ? timestamp + Number(draft.secondsPerTurn) * 1000 : 0;
        }
      }
      outcome = "incorrect";
      return true;
    }

    if (draft.phase === "final") {
      const finalPlayers = Array.isArray(draft.finalChallengePlayers)
        ? draft.finalChallengePlayers : [];
      const index = Number(draft.finalChallengeIndex || 0);
      if (finalPlayers[index] !== uid) {
        reject("not-turn"); return false;
      }
      if (guess && guess === answer) {
        draft.status = "roundFinished";
        draft.roundWinnerUid = uid;
        draft.roundWinnerName = draft.players[uid].name || "Player";
        draft.turnEndsAt = 0;
        outcome = "correct";
        return true;
      }
      const nextIndex = index + 1;
      if (nextIndex >= finalPlayers.length) {
        draft.status = "roundFinished";
        draft.roundWinnerUid = "";
        draft.roundWinnerName = "";
        draft.turnEndsAt = 0;
      } else {
        draft.finalChallengeIndex = nextIndex;
        draft.currentPlayerUid = finalPlayers[nextIndex];
        draft.turnEndsAt = timestamp + 20000;
      }
      outcome = "incorrect";
      return true;
    }

    reject("not-playing"); return false;
  });

  await syncRoomProjections(db, room);
  return { gameCode, outcome, room: buildSafeRoomView(room) };
}


export async function missedTurnHandler(request, dependencies = {}) {
  const uid = requireAuth(request);
  const db = dependencies.database || getDatabase();
  const now = dependencies.now || Date.now;
  const gameCode = request.data?.gameCode;
  if (typeof gameCode !== "string" || !/^\d{6}$/.test(gameCode)) {
    fail("invalid-argument", "Game code must contain exactly 6 digits.");
  }

  const timestamp = now();
  const room = await transactCanonicalRoom(db, gameCode, (draft, reject) => {
    if (!draft.players?.[uid] || draft.players[uid].isActive !== true) {
      reject("not-member"); return false;
    }
    if (draft.status !== "playing" || draft.phase !== "normal") {
      reject("not-playing"); return false;
    }
    if (draft.currentPlayerUid !== uid) {
      reject("not-turn"); return false;
    }

    const secondsPerTurn = Number(draft.secondsPerTurn || 0);
    const deadline = Number(draft.turnEndsAt || 0);
    if (secondsPerTurn <= 0 || deadline <= 0 || deadline > timestamp) {
      reject("deadline"); return false;
    }

    draft.missedTurns ||= {};
    const newMisses = Number(draft.missedTurns[uid] || 0) + 1;
    draft.missedTurns[uid] = newMisses;

    const active = orderedRoomPlayers(draft)
      .filter(([, player]) => player.isActive === true)
      .map(([playerUid]) => playerUid);
    draft.eliminatedPlayers ||= {};
    if (active.length >= 3 && newMisses >= 3) {
      draft.eliminatedPlayers[uid] = true;
    }

    const masterUid = String(draft.wordMasterUid || "");
    const currentIndex = active.indexOf(uid);
    let nextUid = "";
    for (let step = 1; step <= active.length; step++) {
      const candidate = active[(Math.max(currentIndex, 0) + step) % active.length];
      if (draft.eliminatedPlayers[candidate] !== true && candidate !== masterUid) {
        nextUid = candidate;
        break;
      }
    }

    if (!nextUid) {
      draft.status = "roundFinished";
      draft.roundWinnerUid = "";
      draft.roundWinnerName = "";
      draft.turnEndsAt = 0;
      return true;
    }

    draft.currentPlayerUid = nextUid;
    draft.completedTurns = Number(draft.completedTurns || 0) + 1;
    const totalTurns = Number(draft.totalTurns || 0);
    if (totalTurns > 0 && draft.completedTurns >= totalTurns) {
      const finalPlayers = active.filter(playerUid =>
        draft.eliminatedPlayers[playerUid] !== true && playerUid !== masterUid
      );
      draft.phase = "final";
      draft.finalChallengePlayers = finalPlayers;
      draft.finalChallengeIndex = 0;
      if (finalPlayers.length === 0) {
        draft.status = "roundFinished";
        draft.roundWinnerUid = "";
        draft.roundWinnerName = "";
        draft.turnEndsAt = 0;
      } else {
        draft.currentPlayerUid = finalPlayers[0];
        draft.turnEndsAt = timestamp + 20000;
      }
    } else {
      draft.turnEndsAt = secondsPerTurn > 0
        ? timestamp + secondsPerTurn * 1000 : 0;
    }
    return true;
  });

  await syncRoomProjections(db, room);
  return {
    gameCode, outcome: "missed", missedTurns: Number(room.missedTurns?.[uid] || 0),
    eliminated: room.eliminatedPlayers?.[uid] === true,
    room: buildSafeRoomView(room)
  };
}


export async function chooseNextWordMasterHandler(request, dependencies = {}) {
  const uid = requireAuth(request);
  const db = dependencies.database || getDatabase();
  const data = request.data || {};
  const gameCode = data.gameCode;
  const targetUid = data.targetUid;
  if (typeof gameCode !== "string" || !/^\d{6}$/.test(gameCode)) {
    fail("invalid-argument", "Game code must contain exactly 6 digits.");
  }
  if (typeof targetUid !== "string" || !targetUid || targetUid.length > 128) {
    fail("invalid-argument", "Choose a valid next Word Master.");
  }

  const room = await transactCanonicalRoom(db, gameCode, (draft, reject) => {
    if (draft.status !== "roundFinished" || draft.nextWordMaster !== "Winner chooses Word Master") {
      reject("not-playing"); return false;
    }
    if (draft.roundWinnerUid !== uid || !draft.players?.[uid]?.isActive) {
      reject("not-turn"); return false;
    }
    const target = draft.players?.[targetUid];
    if (!target || target.isActive !== true || draft.eliminatedPlayers?.[targetUid] === true) {
      reject("target-missing"); return false;
    }
    draft.pendingNextWordMasterUid = targetUid;
    return true;
  });
  await syncRoomProjections(db, room);
  return { gameCode, targetUid, room: buildSafeRoomView(room) };
}

export async function startNextRoundHandler(request, dependencies = {}) {
  const uid = requireAuth(request);
  const db = dependencies.database || getDatabase();
  const now = dependencies.now || Date.now;
  const data = request.data || {};
  const gameCode = data.gameCode;
  if (typeof gameCode !== "string" || !/^\d{6}$/.test(gameCode)) {
    fail("invalid-argument", "Game code must contain exactly 6 digits.");
  }

  const initialSnapshot = await db.ref("backendGameRooms/" + gameCode).get();
  if (!initialSnapshot.exists()) fail("not-found", "Game not found.");
  const initial = initialSnapshot.val();
  if (initial.status !== "roundFinished") {
    fail("failed-precondition", "The current round has not finished.");
  }

  const activePlayers = orderedRoomPlayers(initial)
    .filter(([, player]) => player.isActive === true)
    .map(([playerUid]) => playerUid);
  const eligiblePlayers = activePlayers.filter(playerUid =>
    initial.eliminatedPlayers?.[playerUid] !== true
  );
  const eligible = eligiblePlayers.length ? eligiblePlayers : activePlayers;
  if (!eligible.length) fail("failed-precondition", "No active players are available for the next round.");

  let secretWord = "";
  let actualCategory = initial.category || "Random";
  let wordMasterUid = "";
  let currentPlayerUid = "";

  if (initial.wordSelection === "Random Word") {
    if (!activePlayers.includes(uid)) fail("permission-denied", "Only a current room player can start the next round.");
    const bank = await getApprovedWordBank();
    let categories = Object.keys(bank);
    if (actualCategory !== "Random") categories = categories.filter(category => category === actualCategory);
    const pool = categories.flatMap(category =>
      (bank[category] || []).filter(word => isAllowedWord(word)).map(word => ({ word, category }))
    );
    if (!pool.length) fail("failed-precondition", "No approved words are available for this category.");
    const selected = pool[randomInt(pool.length)];
    secretWord = selected.word;
    actualCategory = selected.category;
    currentPlayerUid = eligible[0];
  } else if (initial.wordSelection === "Manual Word") {
    if (eligible.length < 2) fail("failed-precondition", "At least two eligible players are required for a manual-word round.");
    const mode = String(initial.nextWordMaster || "");
    if (mode === "Same Word Master") {
      wordMasterUid = eligible.includes(initial.wordMasterUid) ? initial.wordMasterUid : eligible[0];
    } else if (mode === "Winner becomes Word Master") {
      wordMasterUid = eligible.includes(initial.roundWinnerUid) ? initial.roundWinnerUid : eligible[0];
    } else if (mode === "Host chooses Word Master") {
      wordMasterUid = eligible.includes(initial.hostUid) ? initial.hostUid : eligible[0];
    } else if (mode === "Winner chooses Word Master") {
      wordMasterUid = String(initial.pendingNextWordMasterUid || "");
      if (!eligible.includes(wordMasterUid)) {
        fail("failed-precondition", "The round winner must choose the next Word Master first.");
      }
    } else {
      fail("failed-precondition", "This room has an unsupported next Word Master setting.");
    }
    if (uid !== wordMasterUid) {
      fail("permission-denied", "Only the selected next Word Master can submit the new word.");
    }
    const manualWord = typeof data.manualWord === "string" ? data.manualWord.trim().toUpperCase() : "";
    if (!(await isValidManualWord(manualWord))) {
      fail("invalid-argument", "Choose an appropriate, correctly spelled English word.");
    }
    secretWord = manualWord;
    currentPlayerUid = eligible.find(playerUid => playerUid !== wordMasterUid) || "";
    if (!currentPlayerUid) fail("failed-precondition", "No active player is available to guess the new word.");
  } else {
    fail("failed-precondition", "This room has an unsupported word-selection setting.");
  }

  const oldRoundNumber = Number(initial.roundNumber || 0);
  const nextRoundNumber = oldRoundNumber + 1;
  const timestamp = now();
  const secretRef = db.ref("gameSecrets/" + gameCode + "/" + nextRoundNumber);
  const secretTransaction = await secretRef.transaction(current => current === null ? {
    word: secretWord, category: actualCategory, roundNumber: nextRoundNumber,
    authorizedWordMasterUid: wordMasterUid, createdAt: timestamp
  } : undefined, undefined, false);
  if (!secretTransaction.committed) {
    fail("already-exists", "The next round has already been prepared. Please refresh the game.");
  }

  let room;
  try {
    room = await transactCanonicalRoom(db, gameCode, (draft, reject) => {
      if (draft.status !== "roundFinished") { reject("not-playing"); return false; }
      if (Number(draft.roundNumber || 0) !== oldRoundNumber) { reject("round-changed"); return false; }
      if (!draft.players?.[uid] || draft.players[uid].isActive !== true) {
        reject("not-member"); return false;
      }

      const currentActive = orderedRoomPlayers(draft)
        .filter(([, player]) => player.isActive === true)
        .map(([playerUid]) => playerUid);
      const currentEligible = currentActive.filter(playerUid =>
        draft.eliminatedPlayers?.[playerUid] !== true
      );
      const latestEligible = currentEligible.length ? currentEligible : currentActive;
      if (draft.wordSelection === "Random Word") {
        if (!currentActive.includes(uid)) { reject("not-member"); return false; }
        if (!latestEligible.includes(currentPlayerUid)) { reject("round-changed"); return false; }
      } else {
        let expectedMaster = "";
        const mode = String(draft.nextWordMaster || "");
        if (mode === "Same Word Master") {
          expectedMaster = latestEligible.includes(draft.wordMasterUid) ? draft.wordMasterUid : latestEligible[0];
        } else if (mode === "Winner becomes Word Master") {
          expectedMaster = latestEligible.includes(draft.roundWinnerUid) ? draft.roundWinnerUid : latestEligible[0];
        } else if (mode === "Host chooses Word Master") {
          expectedMaster = latestEligible.includes(draft.hostUid) ? draft.hostUid : latestEligible[0];
        } else if (mode === "Winner chooses Word Master") {
          expectedMaster = String(draft.pendingNextWordMasterUid || "");
        }
        if (expectedMaster !== wordMasterUid || uid !== expectedMaster) {
          reject("not-turn"); return false;
        }
        if (!latestEligible.includes(currentPlayerUid)) { reject("round-changed"); return false; }
      }

      draft.status = "playing";
      draft.roundNumber = nextRoundNumber;
      draft.phase = "normal";
      draft.wordMasterUid = wordMasterUid;
      draft.currentPlayerUid = currentPlayerUid;
      draft.wordPattern = secretWord.replace(/[A-Z]/g, "_");
      draft.pendingNextWordMasterUid = "";
      draft.actualCategory = actualCategory;
      draft.completedTurns = 0;
      draft.roundWinnerUid = "";
      draft.roundWinnerName = "";
      draft.turnEndsAt = Number(draft.secondsPerTurn || 0) > 0
        ? timestamp + Number(draft.secondsPerTurn) * 1000 : 0;
      draft.guessedLetters = {};
      draft.missedTurns = Object.fromEntries(currentActive.map(playerUid => [playerUid, 0]));
      draft.eliminatedPlayers = {};
      draft.finalChallengePlayers = [];
      draft.finalChallengeIndex = 0;
      return true;
    });
  } catch (error) {
    await secretRef.remove();
    throw error;
  }

  await syncRoomProjections(db, room);
  await db.ref("publicGameListings/" + gameCode).remove();
  return {
    gameCode, status: room.status, roundNumber: room.roundNumber,
    wordMasterUid: room.wordMasterUid || "", currentPlayerUid: room.currentPlayerUid,
    actualCategory: room.actualCategory, room: buildSafeRoomView(room)
  };
}

export const createGame = onCall(
  { region: REGION, maxInstances: 5, timeoutSeconds: 30, memory: "256MiB" },
  createGameHandler
);
export const getGameSession = onCall(
  { region: REGION, maxInstances: 5, timeoutSeconds: 30, memory: "256MiB" },
  getGameSessionHandler
);
export const joinGame = onCall(
  { region: REGION, maxInstances: 5, timeoutSeconds: 30, memory: "256MiB" },
  joinGameHandler
);
export const leaveGame = onCall(
  { region: REGION, maxInstances: 5, timeoutSeconds: 30, memory: "256MiB" },
  leaveGameHandler
);
export const startGame = onCall(
  { region: REGION, maxInstances: 5, timeoutSeconds: 30, memory: "256MiB" },
  startGameHandler
);
export const submitWholeWordGuess = onCall(
  { region: REGION, maxInstances: 5, timeoutSeconds: 30, memory: "256MiB" },
  submitWholeWordGuessHandler
);
export const missedTurn = onCall(
  { region: REGION, maxInstances: 5, timeoutSeconds: 30, memory: "256MiB" },
  missedTurnHandler
);
export const chooseNextWordMaster = onCall(
  { region: REGION, maxInstances: 5, timeoutSeconds: 30, memory: "256MiB" },
  chooseNextWordMasterHandler
);
export const startNextRound = onCall(
  { region: REGION, maxInstances: 5, timeoutSeconds: 30, memory: "256MiB" },
  startNextRoundHandler
);
export const submitLetterGuess = onCall(
  { region: REGION, maxInstances: 5, timeoutSeconds: 30, memory: "256MiB" },
  submitLetterGuessHandler
);
export const moderateRoomPlayer = onCall(
  { region: REGION, maxInstances: 5, timeoutSeconds: 30, memory: "256MiB" },
  moderateRoomPlayerHandler
);

export async function cleanupBackendForTests() {
  const app = getApps().find(existing => existing.name === "fysi-game-backend");
  if (app) await deleteApp(app);
}

export async function readDatabaseForTests(path) {
  const snapshot = await getDatabase().ref(path || "/").get();
  return snapshot.val();
}
export async function writeDatabaseForTests(path, value) {
  await getDatabase().ref(path || "/").set(value);
}
export async function clearDatabaseForTests() {
  await getDatabase().ref("/").set(null);
}