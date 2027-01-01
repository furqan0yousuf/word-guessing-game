# FySi Firebase Backend Migration Contract (Draft)

Status: design and migration checkpoint. Nothing in this document is deployed to Firebase production.

Implemented in the isolated backend branch and covered by emulator tests (pending the current CI run): `createGame`, `joinGame`, `leaveGame`, and `moderateRoomPlayer`. These callable functions are not yet integrated into the Android app. The remaining operations below are still proposals until implemented and tested.

## Goals
- Prevent an authenticated player from reading or changing another room or another player's private state.
- Preserve current family-friendly multiplayer behavior: public/private rooms, passwords, word selection, turns, timers, guesses, scores, host controls, reports, bans, warnings, and notifications.
- Keep private passwords, manually selected secret words, active secret words, and hidden word-master information out of broadly readable room snapshots.
- Move trust decisions into Firebase server code. A modified client must not grant itself host privileges, change another player's score, bypass a private-room password, or fabricate a public listing.
- Keep costs conservative: validate requests and perform only necessary database reads/writes.

## Proposed callable backend operations
These are draft names, not deployed functions.

| Operation | Caller | Server-side checks | Result |
|---|---|---|---|
| createGame | Authenticated player | Validate settings, player name, room type, capacity and word selection; generate unique code; store room/private fields; create host membership; publish listing only for public rooms | Safe room summary and code |
| joinGame | Authenticated player | Validate room/status, private password, bans/suspensions, capacity, duplicate membership and policy; add player atomically | Authorized player view and membership result |
| leaveGame | Room member | Verify membership; remove caller; safely transfer host or close empty room; remove listing if room closes | Updated room/member summary |
| moderateRoomPlayer | Current room host | Verify host from trusted room state; validate target membership; kick/ban/unban; write room-ban notice server-side | Moderation result |
| submitGameAction | Active room member | Verify membership, active status, turn ownership, phase and action type; validate guess/timeout/round transition; calculate score and state changes on server | Updated public state and caller-visible result |
| submitPlayerReport | Authenticated player | Derive reporter UID from auth token; validate lengths/reason; verify target/game relationship where possible | Report ID |
| publishPublicListing / removePublicListing | Trusted backend only | Verify room state and ownership; derive safe fields from canonical room state | Public listing lifecycle |

Admin dashboard actions remain restricted to the fixed admin UID or trusted admin-only server functions. These include report review/deletion, warning delivery, suspension/ban changes, name-history review/deletion, and moderation record changes.

## Proposed data separation
This is a target design, not a final path schema:
- Public listing: only fields needed to browse public waiting rooms; no password, secret word, private player state, or internal moderation data.
- Room metadata: settings, status, host and capacity; readable only by authorized room members where appropriate.
- Player membership/presence: per-player records. Self-service presence is scoped to the authenticated UID; host-controlled membership changes go through trusted backend operations.
- Private room credentials: password verifier or equivalent server-only representation. Never return the raw password to clients.
- Hidden round state: active secret word, manual word, word-master identity, and answer key; visible only to authorized word master/server.
- Public round state: masked word/progress, turn owner, timer, scores, and fields intentionally visible to room members.
- Moderation: room bans and account-level moderation records, written only by trusted host/admin operations.

The final paths and read scopes must follow the complete UI read inventory. Do not create production rules from this outline alone.

## Android migration map confirmed from current branch
- CreateGameActivity.kt: currently checks a candidate code, creates the full room, writes a public listing, and writes name history. Replace room creation/listing with createGame.
- JoinGameActivity.kt: currently reads the full room, checks password locally, then transacts on the full room to join. Replace with joinGame; public browsing remains limited to safe listing fields.
- GameWaitingActivity.kt: whole-room listener and transactions handle disconnect cleanup, host recovery/transfer, room start, kick/ban/unban, leave/close, and report submission. Move trust-sensitive mutations to backend operations; design presence separately.
- OnlineGameRoundActivity.kt: whole-room listener and transactions handle repair, moderation, guesses, timeouts, scoring, round completion, next-round selection, leave, host transfer, and cleanup. This is the highest-risk migration; server must own outcome-affecting actions.
- PublicGameListings.kt: client currently writes/removes listing and owner metadata separately. Replace with server-owned listing lifecycle.
- AdminDashboardActivity.kt: directly reads/writes admin paths. Keep the UI, but use admin-only backend operations for sensitive actions where practical.
- NotificationCenterActivity.kt: recipient marks own notification as read. This may remain a narrowly validated self-service operation if final rules preserve it.

## Required migration order
1. Finish field-level read/write inventory and map each transaction to an explicit operation.
2. Finalize public/member/private/word-master/admin read visibility and request/response shapes.
3. Implement and emulator-test backend functions. Do not deploy.
4. Migrate one flow at a time: create; listing; join/password; waiting/presence; moderation; game actions; admin moderation/notifications.
5. Add emulator tests for allowed and denied actions, including modified-client attempts.
6. Only then author and test complete replacement RTDB rules.
7. Add App Check and verify enforcement with Android builds/devices.
8. Deploy functions and rules together only after explicit approval, then complete two-device regression.

## Release blockers
- Do not publish narrower /games rules while whole-room listeners/transactions remain.
- Do not grant public read/write access to publicGameListings or publicGameListingOwners as a shortcut.
- Do not trust client-supplied host flags, room ownership, password checks, score changes, word answers, or moderation decisions.
- Do not store raw private passwords or hidden answers in a room node readable by all members.
- Do not deploy functions, publish rules, or upgrade billing solely because this draft exists.
- A green emulator baseline run proves the harness works; it does not prove existing rules are safe.

## Detailed first-phase contracts: create and join

These contracts are the next implementation target. They are still design-only; no callable function with these names exists yet.

### `createGame`

**Caller:** authenticated Firebase user. The server always derives the host UID from the verified callable auth context; it never accepts a UID as authority from the request.

**Request fields (proposed):**
- `playerName`: 1–7 lowercase letters/numbers, validated again on the server.
- `roomType`: `public` or `private`.
- `maxPlayers`: integer 2–4.
- `roomCapacity`: integer 4–10 and at least `maxPlayers`.
- `waitingPlayerGuesses`: integer 1–5.
- `wordSelection`: `Random Word` or `Manual Word`; public rooms are forced to `Random Word`.
- `manualWord`: optional; accepted only for private manual-word rooms, checked server-side against the supported word policy, and never included in public listing data.
- `category`: one of the app's supported categories: Random, Animals, Food, Places, Sports, Movies, Things.
- `secondsPerTurn`: one of 0, 20, 30, 45, 60.
- `totalTurns`: one of 0, 5, 10, 15, 20, 30.
- `nextWordMaster`: one of the four values currently offered by the Android screen.
- `password`: required for private rooms; must not be stored or returned as plaintext. Server stores a salted password verifier using an appropriate password-hashing scheme.

**Server responsibilities:**
1. Check authenticated caller and account moderation state; a warning remains an acknowledgement flow, while active suspension/permanent ban blocks creation.
2. Validate every field and reject unsupported values, oversized strings, malformed words, or public manual-word requests.
3. Generate the six-digit room code on the server and reserve it atomically; a client-side read-then-write code check is not collision-safe.
4. Create canonical room state and host membership in one trusted operation. Host UID, host flags, timestamps, and initial membership are server-derived.
5. Create the initial player-name-history entry from trusted values.
6. For public rooms, create the safe discovery listing from the canonical room state in the same logical operation. The listing contains only fields needed by the current browser: gameCode, hostName, category, wordSelection, secondsPerTurn, totalTurns, currentPlayers, roomCapacity, maxPlayers, createdAt, status, isPublic. Never include password/verifier, manualWord, host UID, moderation data, or hidden round state.
7. Return only the newly authorized host's initial room view and the game code. Any secret word is returned only if the host is the currently authorized word master; do not put it in a general room snapshot.

**Success result (proposed):** `gameCode`, safe room settings, host membership/status, and any host-only secret data required immediately by the existing waiting-room flow. The Android migration must explicitly map each current Intent extra to this response and avoid relying on client-supplied values after creation.

**Expected errors:** unauthenticated, invalid argument/settings/name/word, missing or weak private password, account suspended/banned, resource exhausted/code allocation failure, and internal/unavailable. UI should restore the Create button and show a clear friendly message; retry must not create duplicate rooms.

### `joinGame`

**Caller:** authenticated Firebase user. The server derives the joining UID from callable auth context.

**Request fields (proposed):**
- `gameCode`: exactly six digits.
- `playerName`: 1–7 lowercase letters/numbers, validated server-side.
- `password`: optional for public rooms; required and verified server-side for private rooms. Never return the stored verifier or compare a plaintext password on the client.

**Server responsibilities:**
1. Check account-level warning/suspension/ban state. Warnings return a result that preserves the current acknowledgement experience; active suspension/permanent ban blocks joining.
2. Load the canonical room and check that it exists, is in an allowed state, and has not expired/closed.
3. Verify private-room password server-side. Public rooms do not require a password.
4. Check room ban for this UID.
5. Preserve existing status policy: public rooms can be joined only while waiting; private rooms may be rejoined while waiting, playing, or roundFinished, subject to the existing gameplay rules.
6. Check public-room host availability where the current client does so. Do not trust a client-supplied host flag.
7. Atomically handle existing membership/rejoin, room capacity, active-player limit, join order, and new membership. Preserve the current behavior where a player can be an inactive waiting player after the active-player limit is reached, up to total room capacity.
8. Write player-name history from server-derived UID and authoritative room timestamps/settings as part of the trusted operation.
9. Update public listing counts/state from canonical room state; remove listings when the room is no longer eligible or becomes full.
10. Return only the joining player's authorized room view. Do not return the private password/verifier, another player's private moderation data, or hidden answer/word-master data unless this caller is explicitly authorized to see that secret.

**Success result (proposed):** game code, safe room settings, current status, caller membership (including server-derived isHost/isActive/joinedAt), and the caller's permitted room/game view. The Android screen currently routes to GameWaitingActivity when status is waiting and OnlineGameRoundActivity otherwise; preserve that routing. The migration must also preserve the current rejoin behavior and player-name-history semantics.

**Expected errors:** game not found, incorrect password (use a generic private-room denial if avoiding room enumeration is preferred), room closed/already started, room full, banned from room, account suspended/banned, invalid name/code, unauthenticated, and transient/internal failure. The UI should restore the Join button and keep the public join dialog open on recoverable failures.

### First-phase Android compatibility checklist

Before replacing the current Firebase calls, implementation must account for all of the following observed behavior:
- Create screen defaults: public room, 2 active players, capacity 4, 2 waiting-player whole-word guesses, random word, Random category, 20 seconds, unlimited turns, and Winner becomes Word Master.
- Private room password is mandatory. Manual word selection is private-room only; the word is uppercased before persistence and checked by the current client for appropriateness and English dictionary membership.
- The current create flow navigates to GameWaitingActivity with settings, room code, host name, and host status.
- Join-by-code and public-listing join both share the same membership flow. The public browser reads only `publicGameListings`; retain that separation.
- Current join transaction rechecks ban, status, public host availability, password, capacity, active-player limit, and duplicate membership atomically. These checks must not be split into a client pre-check followed by an unprotected write.
- Private-room rejoin is allowed during playing/roundFinished; public-room join is waiting-only.
- The current join success path writes name history and passes the returned room state to the appropriate activity. Move history creation server-side and return only the view needed by that activity.
- The current Android client reads `playerModeration/{uid}` before joining. This policy check must move into the trusted operation; do not keep a client-readable moderation record as the authorization gate.
- Public listing currently displays host name, player count/capacity, category, word-selection label, time limit, and turn limit. Preserve these display fields while keeping the listing non-sensitive.
- The current client performs abandoned-public-room cleanup and writes `hostDisconnectedAt`. This is not safe to preserve as client authority; handle expiry/cleanup through trusted backend logic or a separately designed, narrowly scoped presence mechanism.


## Downstream screen dependencies discovered during first-phase audit

The create/join callable response cannot be designed in isolation because the waiting and round screens continue to consume the room state.

- `GameWaitingActivity.readIntentData()` consumes gameCode, max/active-player limit, room capacity, waiting guesses, word selection, manualWord, category, turn time, total turns, next-word-master setting, player name, password, and isHost.
- The waiting-room listener refreshes maxPlayers, roomCapacity, and waitingPlayerGuesses from the room. When the room starts, `openOnlineGame()` copies the room's settings and manualWord into the round Activity Intent.
- `OnlineGameRoundActivity` initializes its UI from those Intent extras, then `readGameState()` refreshes settings and reads secretWord/actualCategory from the room snapshot. The current round-start logic also uses the local manualWord when choosing a manual word.
- Therefore, simply removing manualWord/password from the create/join response would break current behavior. The migration must replace these dependencies with purpose-specific authorized data: room settings in the member view, private credentials never returned, and manual/active secret words available only to the authenticated word master (or trusted server logic). The round-start/word-master handoff must be migrated before hidden-word access can be narrowed.
- The `password` Intent extra is currently propagated from JoinGameActivity through GameWaitingActivity into OnlineGameRoundActivity. It must be removed as part of the migration; no later activity should need the plaintext password after the server accepts the join.
- Both activities currently rely on a whole-room listener. This means the first callable create/join migration alone will not make room contents private. The listener/read-model redesign and the game-action migration are separate required work before tightening production `/games` reads.


## Proposed authorized room read model (design; not deployed)

The current single `/games/{gameCode}` record mixes public room data, membership, moderation, and answer secrets. A single member-readable snapshot would still disclose too much. The target design separates these concerns. Exact names can be finalized against the remaining game-action migration before implementation.

### 1. Member-visible room state

Proposed path: `/gameRoomViews/{gameCode}`

Read: authenticated UID only when a corresponding membership record exists at `/gameMemberships/{gameCode}/{auth.uid}`. No direct client writes to shared room state.

Contains only data all current room members are meant to see:
- Game settings: status, category, word-selection mode (not the manual answer), maxPlayers, roomCapacity, waitingPlayerGuesses, secondsPerTurn, totalTurns, nextWordMaster.
- Safe room metadata: gameCode, hostName (not host UID unless the UI truly requires it), createdAt, roomType/isPublic.
- Public player roster: UID as the stable key, display name, joinedAt, isActive, host display flag.
- Public game progress: currentPlayerUid, turnEndsAt, completedTurns, roundNumber, phase, round winner display data, guessed letters, missed turns, eliminated players, scores, and masked-word/progress representation as required by the existing UI.
- No password, password verifier, manualWord, secretWord, answer key, hidden word-master answer data, account moderation record, or private ban metadata.

A room member may need to know that they were removed. Membership deletion/denial can be surfaced as a permission-denied or explicit membership-status result; do not grant broad access just to preserve the current client-side existence check.

### 2. Membership and presence

Proposed paths:
- `/gameMemberships/{gameCode}/{uid}`: server-owned membership fields such as name, joinedAt, isHost, isActive, and join order. A player may read their own membership; other players' safe roster fields are mirrored into the member-visible room view.
- `/gamePresence/{gameCode}/{uid}`: only that UID may set/remove its own presence using a narrow schema and onDisconnect. Presence is a signal, not proof of host authority. Server logic handles expiry and host recovery.

The server validates membership for every callable action. Client-provided `isHost`, `isActive`, or target UID never establishes authority.

### 3. Private answer / word-master state

Proposed path: `/gameSecrets/{gameCode}/{wordMasterUid}`

Read: only the UID matching that path segment, and only while it is the currently authorized word master. Writes: trusted backend only.

Contains the current answer and any word-master-only manual-word information. The server selects/validates random words and initializes the answer; it does not trust a client to publish a secret answer. When the word master changes, the backend moves or rewrites the authorized secret record and revokes the previous word master's access. The public room view exposes only masked letters/progress.

Private room password verifier belongs in a separate server-only record and is never returned to any Android client.

### 4. Moderation and admin-only state

- Account moderation remains at `/playerModeration/{uid}`, readable by that player only and the admin; writes only through admin/trusted backend.
- Room bans remain server-owned and are not copied into the general room view. The host sees a safe list of banned display names through an authorized host-only response or host-only path.
- Notifications remain recipient-readable; a recipient may only mark their own notification as read. Warning/ban creation is trusted backend/admin-only.
- Reports, feedback, and name history keep their existing admin-only read policy; creation should move to trusted operations so reporter UID and game membership are derived/verified server-side.

### 5. Existing UI fields mapped to visibility

| Existing field / UI use | Target visibility |
|---|---|
| status, room settings, category, limits | All room members |
| player names, join order, active state, host badge | All room members |
| scores, guessed letters, masked progress, turn/timer, round result | All room members |
| host UID / authoritative host role | Server-only authority; safe host badge in member view |
| manualWord / secretWord / answer | Current word master only |
| password / password verifier | Server only |
| bannedPlayers / account moderation | Server and authorized host/admin views only |
| playerNameHistory | Admin only; append by trusted backend |
| publicGameListings | Anyone may read safe summaries; only backend may write |

### 6. Migration compatibility and order

1. Introduce the new view/secret/membership schema in emulator fixtures and rules tests only.
2. Implement server-side create and join, initially returning the exact safe data needed to start the waiting screen.
3. Migrate the waiting screen to a member-view listener and separate own-presence listener. Move host repair, leave, moderation, and listing changes to trusted operations.
4. Migrate round initialization and word-master handoff so only the current word master receives the answer. The server, not a client, chooses and stores the answer.
5. Migrate every guess, timeout, score, turn, round, and departure transition to trusted operations.
6. Only after all whole-room reads/writes are gone, replace production rules and deploy the backend/read model in a coordinated, approved release.

Important: the above is a target architecture, not a claim that Realtime Database can safely filter fields within a broad parent read. Security rules authorize entire read locations; they do not redact selected child fields. Therefore the old mixed `/games/{code}` record must not remain broadly readable once the migration is complete.
