# FySi Firebase Backend Migration Contract (Draft)

Status: design checkpoint only. Nothing in this document is deployed. Function names and payloads are proposals to guide the Android migration; they are not implemented APIs.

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