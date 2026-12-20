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
