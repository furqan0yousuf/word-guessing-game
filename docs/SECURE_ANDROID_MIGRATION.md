# Secure Android Multiplayer Migration

## Purpose

Move Android multiplayer traffic from the legacy client-writable `/games/{gameCode}`
tree to the trusted callable backend and its member-scoped read projection. Keep
the existing two-phone experience intact during development. Production Realtime
Database rules and Firebase deployments are outside this migration until an
explicitly approved cutover.

## Current verified architecture

- Canonical server-owned room: `/backendGameRooms/{gameCode}`
- Member-visible projection: `/gameRoomViews/{gameCode}`
- Per-user membership: `/gameMemberships/{gameCode}/{uid}`
- Server-only answer material: `/gameSecrets/{gameCode}/{key}`
- Server-maintained public discovery: `/publicGameListings/{gameCode}`
- Callable operations exposed by `GameBackend`: create, join, leave, start,
  letter guess, whole-word guess, missed turn, choose next Word Master,
  start next round, and host moderation.
- `GameRoomView` parses the safe projection. It deliberately has no
  `secretWord`, manual answer, password, or password verifier.

## Why the screen migration must be coordinated

The current Android activities still depend on the legacy `/games` shape:

| Screen | Legacy dependency still present | Target integration |
|---|---|---|
| CreateGameActivity | Reserves a code and writes room/player data to `/games`; writes name history | `createGameResult`, then open waiting room with returned membership and room |
| JoinGameActivity | Uses public listing discovery, but joins through a `/games` transaction and writes name history | `joinGameResult`; public discovery remains read-only |
| GameWaitingActivity | Listens to `/games`; repairs host, starts, moderates, and leaves with direct database operations | Observe `gameRoomViews`; use start/moderation/leave callables |
| OnlineGameRoundActivity | Listens to `/games`; gameplay, timers, missed turns, and leaving include client transactions or writes | Observe safe room projection; submit all state changes through callables |

Switching only CreateGameActivity or JoinGameActivity would create rooms in
`/backendGameRooms` while the waiting/gameplay screens still look in `/games`.
Switching only the waiting screen would likewise leave create/join and gameplay
on an incompatible schema. Do not enable a partial live cutover.

## Migration sequence

### 1. Define and verify the Android session contract

- Treat the callable response's `gameCode`, `room`, and `membership` as the
  authoritative initial session result.
- Keep the password and manual answer out of waiting/gameplay intent extras.
  The manual answer must only be supplied to the server by the authorized
  Word Master when the server requests a manual round.
- Use the authenticated UID plus returned membership to establish the current
  player's role; do not trust `isHost` intent extras.
- Map the safe `GameRoomView` fields into screen state, rather than rebuilding
  legacy database snapshots.

### 2. Migrate create, join, and waiting-room flow as one integration slice

- Create and join with the typed callable wrappers.
- Attach and detach a listener to `/gameRoomViews/{gameCode}`.
- Render roster, active/waiting players, settings, and host identity from the
  projection.
- Start through `startGame`; never write room state or publish listings from
  Android.
- Route leave and host kick/ban/unban through their callables.
- Preserve warning acknowledgement and room-ban messaging.
- Verify create -> join on a second phone -> waiting roster -> start -> game
  navigation before proceeding.

### 3. Migrate gameplay state as a single slice

- Replace direct room transactions and updates with the matching callable:
  `submitLetterGuess`, `submitWholeWordGuess`, `missedTurn`,
  `chooseNextWordMaster`, and `startNextRound`.
- Render all gameplay state from `GameRoomView`.
- Keep the answer hidden until the projection exposes `revealedWord` after
  `roundFinished`. The client must never read `gameSecrets`.
- Handle callable errors (not your turn, expired turn, duplicate guess,
  membership removed, room closed) without optimistic permanent state changes.
- Verify normal turns, final challenge, manual/random next rounds, winner
  selection, and two-phone synchronization.

### 4. Migrate disconnect and presence handling

- Remove legacy `onDisconnect().removeValue()` and client-side host repair.
- Use the target presence path only after a server-authorized membership exists.
  Decide and test the server-side stale-presence/host-transfer policy before
  enabling it; do not let a client repair canonical room state.
- Verify reconnect, force-close, network loss, host departure, and last-player
  departure.

### 5. Remove legacy multiplayer access and run the cutover gate

- Search the entire Android app for remaining reads/writes/transactions against
  `/games`, client writes to `/publicGameListings`, and client writes to
  name-history or moderation-owned data.
- Confirm the only remaining access to those paths is explicitly approved
  non-multiplayer functionality, if any.
- Run backend emulator tests and the Android build.
- Complete a two-phone regression pass covering public/private create/join,
  waiting, start, normal/final gameplay, next round, leave, moderation, warning,
  ban/unban, and reconnect.
- Only after that evidence exists should the proposed target rules be reviewed
  for production deployment. Deployment and production rule changes require
  explicit approval and are not part of this document's implementation steps.

## Acceptance criteria

- Android multiplayer clients do not write canonical room, answer, listing,
  membership, or moderation state directly.
- Every mutation is authenticated and authorized by a callable handler.
- Room reads are limited to the member-visible projection.
- The secret answer is never present in a shared projection or Android intent.
- Existing family-friendly validation and two-phone gameplay remain functional.
- Production Firebase rules and deployed functions remain unchanged until the
  separately approved cutover.
