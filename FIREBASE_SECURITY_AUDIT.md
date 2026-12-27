# FySi Firebase Security Audit

Branch reviewed: `family-friendly-review`

## Executive summary

The current Realtime Database authorization boundary is too broad for a public release. The current rules grant authenticated users read/write access at `/games`. Realtime Database permissions cascade to descendants, so narrower child rules cannot override that grant. A modified client can therefore attempt writes that the normal app UI does not expose.

This audit is based on the Android client paths in:
- `CreateGameActivity.kt`
- `JoinGameActivity.kt`
- `GameWaitingActivity.kt`
- `OnlineGameRoundActivity.kt`

No Firebase rules were changed or published as part of this audit.

## Confirmed high-risk patterns

1. **Whole-room reads and writes.** The client listens to `games/{gameCode}` and performs transactions at that parent. The public-room browser also listens to the `games` root. These patterns expose more data than each screen needs and make fine-grained authorization difficult.
2. **Sensitive data mixed into room records.** Room creation stores `password`, `manualWord`, room settings, host information, player records, and later active round secrets/state under the same game record.
3. **Client-authorized host actions.** The client checks host identity before kick/ban/unban and host-transfer operations, but client checks are not a security boundary. Firebase rules must independently authorize each write.
4. **Client-managed gameplay state.** Round initialization, guesses, turn progression, scores, host recovery, and disconnect handling use transactions or updates on shared room state. A modified client may attempt to alter any fields permitted by the database rules.
5. **Public discovery scans the game root.** `JoinGameActivity` reads all game records to display public waiting rooms. This should be replaced by a minimal public listing path.

## Existing paths observed

| File | Observed database operations | Migration concern |
|---|---|---|
| `CreateGameActivity.kt` | Creates the complete `games/{code}` object; writes player-name history | Split public listing, room settings, player presence, and private data at creation. |
| `JoinGameActivity.kt` | Reads `games` root; reads room records; transactions on whole room to join; writes name history | Replace root scan with public listings; split join transaction into scoped player/presence paths and validate membership. |
| `GameWaitingActivity.kt` | Listens to whole room; transactions for host recovery, kick/ban, unban, leave; disconnect removal; report and notification writes | Isolate host-controlled moderation and player presence; preserve report and notification rules. |
| `OnlineGameRoundActivity.kt` | Listens to whole room; numerous room-wide transactions and updates for round setup, host repair, guesses, scores, bans, leaving, disconnect | Highest-complexity migration. Divide game state into independently authorized nodes and validate each permitted update. |

## Proposed target layout

- `publicGameListings/{gameCode}`: public discovery only; no password, secret word, private word, private room data, or internal moderation data.
- `games/{gameCode}/settings`: room configuration and host identity, readable only by authorized room participants as needed; host-controlled fields validated.
- `games/{gameCode}/players/{uid}`: player presence and display profile; self-service changes scoped to the authenticated UID, with explicit host-only moderation rules.
- `games/{gameCode}/bannedPlayers/{uid}`: host-authorized room bans and unbans.
- `gameState/{gameCode}`: gameplay state split into scoped nodes for round/turn/guess/score state.
- `privateGameData/{gameCode}`: password and secret-word material, accessible only to the appropriate room participants/word master according to the actual game flow.
- Keep `playerReports`, `playerFeedback`, `playerModeration`, `playerNotifications`, and `playerNameHistory` separate with their existing admin/owner access model unless an independently reviewed change is needed.

The exact fields and rules must be derived from every read/write path. Do not copy the target layout into production rules without that field-level audit.

## Migration plan and release gates

1. **Inventory every database access** across the Android project, including listeners, one-shot reads, transactions, multi-location updates, and onDisconnect handlers. Record the exact paths and fields.
2. **Add public listing writes and reads** while keeping the existing game path operational. Ensure listing records contain only explicitly approved public fields.
3. **Migrate room creation and joining** to the separated nodes. Verify private-room password checks do not expose passwords through public listings.
4. **Migrate waiting-room operations** including player presence, host recovery, kick/ban/unban, leave, and notifications.
5. **Migrate round operations** in small units. Do not retain transactions at `games/{gameCode}` if doing so would require granting broad access to all room data.
6. **Write and test restrictive rules** only after client paths have moved. Test both allowed and denied operations using the Firebase Emulator Suite or Rules Playground.
7. **Publish rules only after the APK passes** public discovery, create/join, private password, waiting room, gameplay, reconnect/disconnect, report, warning, ban, unban, and admin dashboard tests on two devices.

## Important limitation

Keeping the Firebase project on Spark means we should not introduce Cloud Functions or other paid server infrastructure without explicit approval. Realtime Database rules can enforce path-level and field-level authorization, but they cannot provide fully trusted anti-cheat validation for complex game logic that remains client-controlled. We must not claim complete anti-cheat protection from rules or sign-in alone.

## Identity and App Check

Google sign-in can improve account continuity, but it does not replace database rules. If introduced, link the provider credential to the existing anonymous Firebase account so the Firebase UID and associated game/moderation history are preserved. Do not force sign-out and create a new account as the migration strategy.

Evaluate App Check separately after confirming the current Firebase product support and setup requirements. App Check supplements rules; it does not make broad database permissions safe.

## Current status

- Audit document created.
- No Kotlin source files changed in this step.
- No Firebase rules changed or published.
- Existing live rules remain in place until the client migration and test gates are complete.

## Expanded access inventory (confirmed in source review)

The first source pass also checked the app's dashboard and notification components. The following additional paths are confirmed:

| File | Confirmed database paths / operations | Security implications |
|---|---|---|
| `AdminDashboardActivity.kt` | `playerReports/{id}` (delete/update/listen); `playerModeration/{uid}` (create/listen/delete); `playerNotifications/{uid}/{id}` (create); `playerNameHistory/{id}` (delete/listen) | These are separate admin/moderation paths and should remain separate from room data. Admin-only actions must be enforced by rules, not by hiding dashboard controls. |
| `NotificationBell.kt` | Listens at `playerNotifications/{uid}` | Notification reads should remain scoped to the signed-in player's UID, plus the explicitly authorized admin path. |
| `NotificationCenterActivity.kt` | Listens at `playerNotifications/{uid}`; writes `playerNotifications/{uid}/{id}/read` | A player should only be able to change their own notification's read flag, not notification contents or another player's notifications. |
| `GameWaitingActivity.kt` | In addition to room operations: creates `playerReports/{id}`; creates `playerNotifications/{targetUid}/{id}` for moderation actions | Report creation and host-issued notification writes need independent validation. |
| `OnlineGameRoundActivity.kt` | In addition to room-wide game transactions: creates `playerReports/{id}`; uses room-level ban/unban operations | Active-game moderation has a second implementation and must be migrated consistently with waiting-room moderation. |

The initial directory-level review found the direct game-room operations concentrated in `CreateGameActivity.kt`, `JoinGameActivity.kt`, `GameWaitingActivity.kt`, and `OnlineGameRoundActivity.kt`. The app's dashboard and notification components use the separate moderation/notification roots listed above. A final repository-wide search and a field-by-field transaction review are still required before declaring the inventory complete.

### Confirmed path-level inventory

- `games`: complete room creation, whole-root public-room discovery, whole-room listeners/reads, whole-room transactions, and multi-location disconnect updates.
- `games/{gameCode}/players/{uid}`: player records, presence, disconnect removal, host flags, and player removal.
- `games/{gameCode}/bannedPlayers/{uid}`: room ban and unban state.
- `playerModeration/{uid}`: global player moderation state.
- `playerReports/{reportId}`: player-created reports and admin review/update/delete.
- `playerNotifications/{uid}/{notificationId}`: player notification delivery and owner read state.
- `playerNameHistory`: player name history creation and admin review/delete.

This is a path inventory, not yet a complete authorization specification. In particular, transaction code must be reviewed field by field to determine which fields are read and modified together, and whether the transaction can be safely split without race conditions.

## Implementation progress: safe listing dual-write started

- Added `PublicGameListings.kt`, a small helper that writes a deliberately minimal public-room summary to `publicGameListings/{gameCode}`.
- Updated `CreateGameActivity.kt` to attempt this listing write after a public room is successfully created.
- The listing contains only: game code, host display name, category, word-selection label, turn settings, player counts/capacity, creation time, and waiting/public flags.
- It deliberately excludes: password, host/player UID, manual word, secret word, banned-player records, and gameplay state.
- Listing writes are best-effort and do not block room creation if the currently published rules reject the new path.
- The existing public-room browser still reads `/games`. No read-path switch has happened.
- No Firebase rules have been changed or published.

### Next implementation tasks before enabling listing-based discovery

1. Add and verify listing updates when players join and leave, and when a room reaches capacity.
2. Remove listings when a public room starts, is abandoned/deleted, or otherwise stops accepting public players.
3. Confirm every room-start and room-deletion path, including host recovery and active-game exit paths.
4. Add narrowly scoped rules for the listing path, test allowed and denied writes, then publish only with the user's approval.
5. Only after those steps, migrate the public-room browser from `/games` to `/publicGameListings`.

### Additional listing lifecycle hooks implemented

- After a successful join, the client refreshes the public listing's player count and removes the listing if the room has reached capacity.
- Both first-round initialization and subsequent-round start paths remove the public listing after the room's status update succeeds.
- These operations are best-effort until the dedicated path is authorized by Firebase rules.
- The old `/games` public browser remains enabled. The new listing path is not yet used for discovery.
- Room-leave, host-transfer, abandoned-room cleanup, and all deletion edge cases still need lifecycle coverage before switching discovery.

### Waiting-room listing lifecycle coverage added

- Added `PublicGameListings.syncWaitingRoom(...)`, which derives the public summary from the current room snapshot and publishes only when the room is public, still waiting, below capacity, and the signed-in client is the current host.
- The helper removes listings for missing, private, non-waiting, or full rooms.
- The waiting-room listener now asks the helper to keep the listing synchronized. Non-host clients do not publish listings.
- Host-recovery transaction completion now synchronizes or removes the listing from the committed room state.
- Leaving the waiting room removes the listing when the departing player was the last player. If the host transfers to another player, the new host's waiting-room listener republishes the updated host and player count.
- Abandoned public-room deletion now removes its listing after the deletion transaction commits.
- These are still best-effort writes under the existing rules. The public browser has not been switched, and no Firebase rules have been changed or published.
- A build and two-device lifecycle test are required before proceeding to the dedicated listing rules.

### Public listing ownership field

- Added `hostUid` to each public listing as the sole user identifier needed for Firebase ownership checks. No other player UIDs or private room fields are copied into the listing.
- Public listing creation includes the authenticated creator's UID.
- Waiting-room synchronization verifies the signed-in user is the current host before publishing or refreshing.
- Join clients no longer write the listing after joining. The host's waiting-room listener observes the updated room and refreshes the player count; Firebase rules will reject non-host writes.
- Intended dedicated rules must allow authenticated reads and restrict create/update/delete to the UID stored as `hostUid`. Deletion of abandoned listings when the host is no longer present needs explicit handling before final rules are approved.
- Do not publish rules until stale-listing cleanup behavior and two-device tests are reviewed.

## Implementation progress: public discovery moved off the game root

- Updated `JoinGameActivity.kt` to listen to `publicGameListings` instead of scanning the full `games` root.
- The public-room cards now use the summary fields `gameCode`, `hostName`, `category`, `wordSelection`, `secondsPerTurn`, `totalTurns`, `currentPlayers`, `roomCapacity`, `maxPlayers`, and `createdAt`.
- Removed the discovery screen's dependency on reading each room's player list and host presence. Abandoned-room cleanup still needs a separate, authorized lifecycle design; the listing browser must not mutate private room state.
- This change is committed on `family-friendly-review`; it has not been built or tested yet.
- The currently published rules do not grant access to `publicGameListings`, so public discovery will not work with this code until the dedicated listing rules are reviewed, tested, and published.
- This is a migration step, not a security completion. The broad `games` read/write grant remains live, and the listing currently contains `hostUid` for ownership. We must review whether to move that ownership metadata to a non-public path before finalizing listing rules.
- Do not publish the earlier proposed listing rules as-is. In particular, checking the listing's `hostUid` against `games/{gameCode}/hostUid` is not a trustworthy ownership check while all authenticated clients can write the entire `games` subtree.
## Follow-up review: room transactions and sensitive fields

A further source review confirmed that the broad `/games/{gameCode}` transaction pattern is still used by the app:

- `JoinGameActivity.kt`: whole-room transactions for joining and abandoned-room deletion.
- `GameWaitingActivity.kt`: whole-room transactions for host recovery, kick/ban, unban, and leaving/host transfer.
- `OnlineGameRoundActivity.kt`: whole-room transactions for host repair, moderation, turn/round progression, gameplay state, and leaving/host transfer.
- Room listeners in waiting/gameplay screens still consume the room snapshot as a whole.

This is why we must not replace the broad `games` permission with a guessed rule. The app currently performs legitimate multi-field updates at the room parent. A safe migration needs to move those operations to narrower paths or introduce carefully validated parent transactions, then test each operation.

Sensitive fields confirmed in the room object include:
- `password` (read by the joining client before and during the join transaction),
- `manualWord`,
- `secretWord`,
- `actualCategory`,
- `wordMasterUid`,
- player and moderation state.

The active-game screen reads `secretWord` from the room snapshot, while other gameplay logic reads/writes it at the room path. Therefore, simply denying reads to selected child nodes while leaving whole-room listeners in place will break gameplay. The data model and listeners must be changed together.

### Important security boundary

With a client-only Android app and Realtime Database rules, rules can restrict which authenticated users can read/write paths and can validate field transitions. They cannot make client-calculated game logic fully authoritative. In particular, a private-room password check performed by the Android client is not a trusted server-side check. A modified client can bypass UI checks unless the admission flow is redesigned around a trusted server or a rules-enforceable capability. Any server-side option that requires Blaze/Cloud Functions must be separately approved; do not add paid infrastructure by default.

### Public listing migration status correction

The public listing helper currently includes `hostUid` in the listing record, despite an earlier audit note saying no UID was included. The browser does not display it, but any authenticated reader of `publicGameListings` could read it. Before enabling listing reads, move ownership metadata to a separate non-public owner path or otherwise ensure the public record contains no UID. The previous proposed listing rules must remain unpublished because their ownership comparison depends on the still-broadly-writable `games` record.

### Verified latest branch status

- `JoinGameActivity.kt` now listens to `publicGameListings` instead of scanning `games`.
- This code change is committed but not yet built or tested.
- Existing published Firebase rules remain unchanged.
- No Firebase rules should be published until the owner metadata and `/games` authorization migration are complete.

## Follow-up implementation: public listing UID separation

Commit: `16953abf6b9ab13da6e396dd4eb7cfb86c81c862`

- Removed `hostUid` from the public `publicGameListings/{gameCode}` summary.
- Added a separate `publicGameListingOwners/{gameCode}` record containing the host UID.
- Updated the shared listing helper so host ownership metadata is written separately and removed alongside the public listing during cleanup.
- The public listing continues to contain only display/configuration/count fields needed by the room browser.
- This is a data-separation improvement only. The new owner path is not yet protected by production rules, and the app's existing broad `/games` permissions remain unchanged.
- Do not publish listing rules or switch on public listing access yet. The next security work must define and test who may create, update, transfer, and delete both listing records, including stale-room cleanup, without trusting client-writable ownership data.
- No Firebase rules were changed or published. No build or device test has been performed for this commit.


## Follow-up implementation: transaction-level access inventory

This pass reviewed the current transaction call sites in the four room activities. It confirms that the migration cannot safely be performed by changing rules alone.

### Room creation

`CreateGameActivity.kt` creates the entire `games/{gameCode}` object in one write. The initial object includes:
- Room identity and host identity: `gameCode`, `hostUid`, `hostName`.
- Visibility and capacity: `roomType`, `isPublic`, `maxPlayers`, `roomCapacity`.
- Game settings: `waitingPlayerGuesses`, `wordSelection`, `category`, `secondsPerTurn`, `totalTurns`, `nextWordMaster`.
- Sensitive values: `manualWord`, `password`.
- Lifecycle: `status`, `createdAt`, `lastPlayedAt`.
- Initial `players/{uid}` profile and host state.

This initial write must be redesigned together with any new path-level rules. The client must not be allowed to choose arbitrary host identity or write a complete room object without validation.

### Joining and abandoned-room cleanup

`JoinGameActivity.kt` currently runs a transaction at the entire room path. The join transaction reads room status, visibility, player list, room bans, host presence, password, and capacity; it then adds or updates the joining player's record and related room lifecycle state. The password comparison is repeated inside the transaction, but it is still client-side logic and is not a trusted server-side password check.

The abandoned-public-room cleanup is also a whole-room transaction. It checks public visibility, waiting status, host absence, and the host-disconnect timestamp before deleting the entire room. It must not be replaced with a broad client delete permission.

### Waiting-room operations

`GameWaitingActivity.kt` uses whole-room transactions for:
- Host recovery and transfer, including `hostUid`, `hostName`, player `isHost` flags, and `hostDisconnectedAt`.
- Host moderation, which removes a player and may add `bannedPlayers/{uid}`.
- Unban, which removes `bannedPlayers/{uid}`.
- Leaving, which removes `players/{uid}`, may transfer host ownership, and deletes the room when empty.

The same activity separately writes reports and player notifications. Those paths must retain their own rules and must not become writable merely because a player is a room participant.

### Active-game operations

`OnlineGameRoundActivity.kt` has multiple whole-room transactions for:
- Host and player-state repair, host transfer, word-master repair, active-player state, and turn-state recovery.
- In-game kick/ban and unban.
- Letter guesses and phase/turn transitions, including reads and changes involving `secretWord`, scores, phase, status, and turn timers.
- Additional guess/turn/round transitions and player departure, including host/word-master/current-player reassignment and room deletion when empty.

There are also room-wide listeners and multi-location disconnect writes. A narrow child-read rule would break these clients while they continue to consume whole-room snapshots.

### Migration decision

The next implementation step should be a coordinated client data-model migration, not a Firebase rules-only change. Before splitting the room into separate paths, each transaction must be rewritten so that its atomicity is preserved. In particular, joining, leaving, host transfer, bans, and turn progression currently depend on multiple fields being read and changed together.

No rules should be published based on this inventory alone. The current broad `/games` grant remains a release blocker until these client operations have been migrated and tested.


## Latest branch review: pre-Blaze preparation checkpoint (2026-12-25)

This review inspected the current `PublicGameListings.kt`, `CreateGameActivity.kt`, and `JoinGameActivity.kt` on `family-friendly-review`. It did not change application code or Firebase production configuration.

### Confirmed current behavior

- `JoinGameActivity.kt` now listens to `publicGameListings` for public discovery instead of scanning the `games` root. This is the correct direction for reducing public discovery exposure.
- `PublicGameListings.kt` stores the public summary separately from `publicGameListingOwners/{gameCode}`; the public summary no longer contains the host UID.
- Listing publication currently uses two separate client writes: owner metadata first, then the public listing. Removal also uses two separate client writes. These operations are not atomic and can leave an orphaned owner record or stale listing if one write succeeds and the other fails.
- The ownership record is still written by the Android client. Until a trusted server validates room ownership and listing lifecycle, this metadata must not be treated as a secure authority for destructive actions.
- `syncWaitingRoom()` derives the listing from a client-readable room snapshot and checks the host UID in client code. That is useful for UI synchronization, but client-side checks are not an authorization boundary.
- `CreateGameActivity.kt` still creates the full room record at `games/{gameCode}`, including private-room password and manual-word data. This remains incompatible with a final least-privilege data model.
- `JoinGameActivity.kt` now reads the listing path, but the production rules have not been changed to authorize that path. Therefore this branch is not ready for a production build/test of public discovery against the currently published rules. Do not publish ad-hoc listing rules to work around this.

### Repository setup status

- The repository currently has the Android Gradle project and security audit documents.
- No Firebase CLI configuration (`firebase.json`), Functions source directory, Node package manifest, Realtime Database rules file, or Emulator Suite test setup was found on this branch at this checkpoint.
- The existing production rules are not present in the repository. The current full production rules must be obtained and preserved before creating a replacement rules file or emulator test fixture.
- The Android app uses Firebase Authentication and Realtime Database dependencies. No App Check dependency or Android App Check initialization was found in the reviewed Gradle configuration.

### Safe work order before enabling Blaze

1. Preserve the exact live Realtime Database rules and export/backup the current database before any production change.
2. Finish the read/write inventory across every Android source file, including all transactions, listeners, multi-location updates, and disconnect handlers.
3. Define callable backend contracts for room creation, join admission, leave/presence, moderation, and authoritative game actions. Keep public listing publication/removal server-owned so its lifecycle is atomic and ownership is verified.
4. Decide which room fields are public to all room members, which are private to a single player/word master, and which are admin-only. Move passwords and hidden words out of broadly readable room snapshots.
5. Add Functions source and local emulator tests without deploying or changing production rules. Use the emulator to test both allowed and denied requests.
6. Migrate Android call sites in small groups to the new backend/data paths. Keep the existing live rules unchanged during this preparation.
7. Write a complete replacement rules file only after the data contract is settled; test it in the Emulator Suite against the real app access patterns.
8. Add App Check after selecting and testing the appropriate Android attestation provider and Firebase enforcement mode. App Check supplements, but does not replace, Authentication, Security Rules, and server-side authorization.
9. Upgrade to Blaze only when the backend and tests are ready for deployment. Configure billing alerts and the strongest available spend controls before deploying.
10. Publish rules and deploy functions in a coordinated release, then run the complete two-device regression checklist before public release.

### Explicit release blockers

- Do not publish new database rules yet.
- Do not enable public reads/writes on `publicGameListings` or `publicGameListingOwners` yet.
- Do not deploy functions yet.
- Do not treat a successful Android build alone as proof of security.
- Do not remove the current broad `games` permission until the whole-room transaction/listener migration is complete and tested; doing so prematurely will break legitimate game flows.
- Do not claim that App Check alone prevents modified clients or that client-side ownership checks are secure.

## Review of the currently published rules supplied on 2026-12-27

The user supplied the complete Realtime Database rules JSON for review. This section records findings only; it does not authorize or perform a Firebase Console change.

### Confirmed permissions and gaps

- The top-level defaults deny access, but `games` grants both read and write to every authenticated user. Because Realtime Database permissions cascade downward, this grant overrides any attempt to restrict individual game fields or child paths. It remains the primary release blocker.
- `playerReports` and `playerFeedback` are readable only by the admin UID. A signed-in player may create a new record whose `reporterUid` / `senderUid` matches their own UID; the admin may update or delete records. The report rule currently does not constrain the length of names/reason or validate that the target UID is a member of the referenced game. Feedback message length is capped at 2,000 characters.
- `playerModeration/{uid}` is readable by the affected player and admin, and writable only by admin. This separation is appropriate in principle, but its record schema currently has no field-level validation.
- `playerNameHistory` is admin-readable. A player can create, but not edit or delete, an entry for their own UID, with checks against the referenced game's player record, display name, timestamps where present, and room type. Admin can manage entries. These checks depend on the still-broadly-writable `games` data and therefore are not a trusted proof of genuine membership while that broad grant remains.
- `playerNotifications/{uid}` is readable by its owner and admin. Admin can write notifications; a room host can create a `room_ban` notification when the referenced room says that UID is host and the target appears in `bannedPlayers`. Those host checks are not trustworthy while any authenticated user can modify all of `games`. The owner has a child-level permission to change `read` from false to true; this exact update must be included in emulator tests alongside admin delivery and host room-ban delivery.
- Notification schema currently permits only the listed fields and types, but it does not bind notification text or type to a server-verified moderation action for host-generated room-ban notices.

### Proposed rules file comparison

At this checkpoint, `firebase-database-rules-proposed.json` still contains the same broad `games` read/write grant and the same overall authorization structure as the supplied live rules. It is not a hardened replacement and must not be published as one.

### Required tests before any production rules change

Use the Firebase Emulator Suite with separate admin, player A, player B, and unauthenticated contexts. Cover at minimum:
- unauthenticated denial across every root;
- cross-room and whole-root game reads/writes denied after the future migration;
- report creation by self, forged reporter UID denied, player read denied, admin review/delete allowed;
- feedback creation with valid/invalid category, oversized/empty message, forged sender UID, player read denied, admin read/update/delete;
- moderation read by owner/admin and write denied to non-admin;
- name-history self-create with matching/mismatching membership, name, timestamp, room type, unknown fields, and duplicate update/delete;
- notification admin delivery, valid/invalid host room-ban delivery, cross-user read denial, owner read-flag update, and attempts to alter notification content or another player's read flag.

Do not narrow the production `games` grant until the whole-room listeners, transactions, and disconnect handlers have been migrated. Emulator test results must be reviewed against the exact client version before a coordinated release.


## Emulator test foundation added (2026-12-27)

The branch now includes an isolated Realtime Database Emulator test harness:

- `database.rules.emulator.json` is a copy of the complete rules supplied by the user on 2026-12-27.
- `firebase.emulator.json` configures only the local Realtime Database emulator on port 9000.
- Root `package.json` adds the test dependencies and `npm run test:rules` command.
- `tests/firebase-rules.test.mjs` covers unauthenticated denial, the known cross-player game read/write exposure, report submission/read permissions, feedback validation, moderation access, and notification inbox privacy.
- `.github/workflows/firebase-rules-emulator.yml` runs the rules tests on pushes to this branch when relevant test files change, and supports manual dispatch.
- `README.md` documents local test instructions and explicitly distinguishes the baseline security-gap test from a security pass.

The cross-player game test is intentionally written to pass only when the currently known weakness is present. It must be changed to expect denial when the replacement rules are introduced. A green baseline test run therefore confirms that the harness can reproduce the current exposure; it does not approve the current rules for public launch.

No Android gameplay code, production Firebase rules, production database data, Firebase billing plan, or live Firebase configuration was changed. The emulator tests have been authored but have not yet been executed in this environment. The next gate is to run the emulator workflow, fix any test harness/rules parsing issues, then use the passing harness as the regression foundation for the data-model and Android migration.

## Detailed Android access inventory and backend contract checkpoint (2026-12-27)

A further source pass confirmed:
- CreateGameActivity.kt: reads candidate room IDs, writes a complete games/{code} record containing room password/manual-word fields, publishes listing/owner metadata, and writes name history.
- JoinGameActivity.kt: reads the full room to inspect status, host, players and password; checks password in the client; uses a whole-room transaction to join; and has a client-side abandoned-public-room deletion transaction.
- GameWaitingActivity.kt: registers player removal with onDisconnect; listens to the whole room; uses room-wide transactions for host repair/transfer, room start, moderation, leave and cleanup; submits reports and writes room-ban notifications.
- OnlineGameRoundActivity.kt: registers disconnect updates; listens to the whole room; uses numerous room-wide transactions for state repair, moderation, letter/word/final guesses, missed turns, scoring, round completion, next-round selection, leave and host transfer.
- PublicGameListings.kt: client writes public listing and owner metadata separately and removes them separately.
- AdminDashboardActivity.kt: directly reads/writes admin paths for reports, moderation, notifications and name-history review.
- NotificationCenterActivity.kt: reads the signed-in player's notifications and marks a notification as read.

Added FIREBASE_BACKEND_CONTRACT.md as a draft design artifact. It proposes trusted backend operations and target data separation; function names and payloads are not implemented APIs.

The emulator suite was expanded with tests for valid self-created name-history entries checked against room membership, forged/non-member name-history attempts, host-only room-ban notification creation, and recipient read-flag updates without message edits. The workflow triggered by this branch update must be checked before treating the expanded suite as stable.

No Android gameplay source or production Firebase configuration was changed. The next implementation phase is to complete a field-level contract for the highest-risk OnlineGameRoundActivity state transitions before changing app code. This design-first approach avoids breaking multiplayer edge cases when replacing whole-room transactions.