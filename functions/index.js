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
const CATEGORIES = new Set(["Random", "Animals", "Food", "Places", "Sports", "Movies", "Things"]);
const NEXT_WORD_MASTER_OPTIONS = new Set([
  "Same Word Master", "Winner becomes Word Master",
  "Host chooses Word Master", "Winner chooses Word Master"
]);
let dictionaryPromise;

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

function buildSafeRoomView(room) {
  const players = {};
  for (const [uid, player] of Object.entries(room.players || {})) {
    players[uid] = {
      name: player.name, isHost: player.isHost === true,
      isActive: player.isActive === true, joinedAt: player.joinedAt
    };
  }
  return {
    gameCode: room.gameCode, hostUid: room.hostUid, hostName: room.hostName,
    roomType: room.roomType, isPublic: room.isPublic,
    maxPlayers: room.maxPlayers, roomCapacity: room.roomCapacity,
    currentPlayers: playerCount(room), waitingPlayerGuesses: room.waitingPlayerGuesses,
    wordSelection: room.wordSelection, category: room.category,
    secondsPerTurn: room.secondsPerTurn, totalTurns: room.totalTurns,
    nextWordMaster: room.nextWordMaster, status: room.status,
    createdAt: room.createdAt, revision: room.revision, players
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
  await writeIfNewer(db.ref("gameRoomViews/" + code), buildSafeRoomView(room));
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

export const createGame = onCall(
  { region: REGION, maxInstances: 5, timeoutSeconds: 30, memory: "256MiB" },
  createGameHandler
);
export const joinGame = onCall(
  { region: REGION, maxInstances: 5, timeoutSeconds: 30, memory: "256MiB" },
  joinGameHandler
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
