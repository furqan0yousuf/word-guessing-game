# Firebase Realtime Database Security Refactor

Branch: `family-friendly-review`

## Current risk

The current rules grant every authenticated user read/write access at `/games`. This parent permission applies to every descendant. The Android client also performs transactions at `/games/{gameCode}` for joining, leaving, round progression, guesses, scoring, host moderation, and recovery. Tight child rules cannot protect data while a broad parent permission remains, and a transaction at a parent path requires read and write permission at that transaction path.

## Safety constraints

- Keep Firebase on the Spark plan. Do not add Cloud Functions, paid extensions, or billing requirements.
- Do not publish stricter rules until the matching client migration is complete and tested.
- Keep the current `playerReports`, `playerFeedback`, and `playerModeration` paths and their admin UID controls intact while migrating game data.
- Do not put passwords, manually selected secret words, or active secret words in a broadly readable public listing.
- Do not claim full anti-cheat protection: without trusted server-side game logic, a modified client may still attempt to manipulate any shared state that rules permit it to update.

## Privacy requirements

- Do not collect or store email addresses, phone numbers, home/street addresses, precise location, contacts, or other personal contact details for ordinary gameplay.
- Do not place personally identifying information in public game listings, player-visible room data, analytics labels, or public error/log messages.
- Use a player-chosen display name for gameplay. Treat Firebase UIDs as internal identifiers only; do not expose them in public listings or to other players unless a specific moderation/report workflow requires them.
- Keep reports and moderation records private to the authorized admin. Do not expose reporter contact details or private moderation notes to other players.
- Allow only explicitly approved fields at each database path. Use field-level validation and reject unknown fields (for example, a `$other` validation rule) wherever the data shape is fixed.
- Database rules cannot identify every possible personal detail typed into a free-text display name or feedback message. The app must validate display names, provide clear guidance not to submit personal details, and keep free-text feedback private to the admin.

## Admin player-name review history

Add a separate, admin-readable `playerNameHistory/{entryId}` audit log so the administrator can review player-chosen display names across games, including after a room has been deleted.

Each entry should contain only the minimum needed for moderation:
- `playerUid`: Firebase anonymous UID, used internally to apply moderation.
- `playerName`: the exact in-game display name chosen by the player.
- `gameCode`: room reference for investigating context.
- `gameCreatedAt`: timestamp when the room was created.
- `joinedAt`: timestamp when that player joined.
- `roomType`: public/private, if useful for context.

Privacy and access requirements:
- Only the administrator UID may read the history.
- A signed-in player may create an entry only for their own authenticated UID and only when the matching player record exists in the referenced game with the same display name. For newer rooms, stored timestamps and room type must also match. For legacy rooms where one of those metadata fields is absent, the rule uses the available `isPublic` flag for room type and permits the app's documented timestamp fallback.
- Players must not update or delete existing history entries. The membership and name checks reduce fabricated entries, but legacy records with missing timestamps necessarily provide weaker timestamp verification. These checks are not a substitute for trusted server-side validation; the current broad `/games` permissions remain a separate security limitation.
- Reject unapproved fields and validate required field types and reasonable display-name length.
- Do not store email addresses, phone numbers, real-world addresses, precise location, or other contact information.
- The dashboard should show player name, game date/time, join time, game code, and public/private context; expand for the internal UID and moderation history.
- Provide admin actions to warn, suspend, or permanently ban the player, with confirmation and visible success/failure feedback.
- Consider a documented retention period and disclose this pseudonymous moderation history in the app's privacy policy. A display name can still identify someone if they choose to use their real name, so the app should encourage game-only nicknames.

The exact write locations in room creation and joining must be added only after auditing those success paths. The log must be written after a successful room creation/join, not before, to avoid recording failed attempts.

## Player-name history Realtime Database rules

Add this node to the top-level `rules` object when the application migration is ready to publish. It is intentionally separate from `games`: players can create history entries only for their own authenticated UID, cannot read the history, and cannot edit or delete an existing entry. The administrator can read and manage the history.

```json{
  ".read": "auth != null && auth.uid == 'pav6JsW342N51OzklpYAHHJ6D3R2'",
  "$entryId": {
    ".write": "auth != null && (auth.uid == 'pav6JsW342N51OzklpYAHHJ6D3R2' || (!data.exists() && newData.hasChildren(['playerUid', 'playerName', 'gameCode', 'gameCreatedAt', 'joinedAt', 'roomType']) && newData.child('playerUid').isString() && newData.child('playerUid').val() == auth.uid && newData.child('playerName').isString() && newData.child('playerName').val().matches(/^[a-z0-9]{1,7}$/) && newData.child('gameCode').isString() && newData.child('gameCode').val().matches(/^[0-9]{6}$/) && newData.child('gameCreatedAt').isNumber() && newData.child('joinedAt').isNumber() && (newData.child('roomType').val() == 'public' || newData.child('roomType').val() == 'private') && root.child('games').child(newData.child('gameCode').val()).exists() && root.child('games').child(newData.child('gameCode').val()).child('players').child(auth.uid).exists() && root.child('games').child(newData.child('gameCode').val()).child('players').child(auth.uid).child('name').val() == newData.child('playerName').val() && (!root.child('games').child(newData.child('gameCode').val()).child('createdAt').exists() || root.child('games').child(newData.child('gameCode').val()).child('createdAt').val() == newData.child('gameCreatedAt').val()) && (!root.child('games').child(newData.child('gameCode').val()).child('players').child(auth.uid).child('joinedAt').exists() || root.child('games').child(newData.child('gameCode').val()).child('players').child(auth.uid).child('joinedAt').val() == newData.child('joinedAt').val()) && ((root.child('games').child(newData.child('gameCode').val()).child('roomType').exists() && root.child('games').child(newData.child('gameCode').val()).child('roomType').val() == newData.child('roomType').val()) || (!root.child('games').child(newData.child('gameCode').val()).child('roomType').exists() && root.child('games').child(newData.child('gameCode').val()).child('isPublic').isBoolean() && root.child('games').child(newData.child('gameCode').val()).child('isPublic').val() == (newData.child('roomType').val() == 'public')))))",
    ".validate": "newData.hasChildren(['playerUid', 'playerName', 'gameCode', 'gameCreatedAt', 'joinedAt', 'roomType'])",
    "playerUid": {
      ".validate": "newData.isString() && newData.val().length > 0"
    },
    "playerName": {
      ".validate": "newData.isString() && newData.val().length >= 1 && newData.val().length <= 7"
    },
    "gameCode": {
      ".validate": "newData.isString() && newData.val().matches(/^[0-9]{6}$/)"
    },
    "gameCreatedAt": {
      ".validate": "newData.isNumber()"
    },
    "joinedAt": {
      ".validate": "newData.isNumber()"
    },
    "roomType": {
      ".validate": "newData.val() == 'public' || newData.val() == 'private'"
    },
    "$other": {
      ".validate": false
    }
  }
}```

Merge this as a sibling of `games`, `playerReports`, `playerFeedback`, and `playerModeration` inside the top-level `rules` object; do not replace the full rules document with this fragment. Publish only after the app code is ready and the final complete rules JSON has been reviewed.

## Target data layout

The migration will separate data by purpose and authorization boundary:

- `publicGameListings/{gameCode}`: minimal public discovery data only (room code, public/waiting flags, display settings, player count, capacity, creation time). No password, private word, secret word, or player-private data.
- `games/{gameCode}/settings`: room configuration and host identity. Host-controlled fields only.
- `games/{gameCode}/players/{uid}`: each player's public room presence/profile; self-service presence changes are limited to the authenticated UID, with explicit host moderation operations.
- `games/{gameCode}/bannedPlayers/{uid}`: host-controlled room bans.
- `gameState/{gameCode}/... `: round and turn state, divided into smaller nodes so the client does not need transactions against the entire room.
- `privateGameData/{gameCode}`: password and secret-word material, with access restricted to the host/appropriate word master and room members as required by the game flow.
- `playerReports`, `playerFeedback`, and `playerModeration`: retain their existing separate access model.

The final exact state fields and authorization expressions must be derived from every read/write path in the Kotlin client before rules are authored.

## Migration sequence

1. Introduce the public listing model and migrate public-room discovery away from reading the entire `games` root.
2. Move room creation and join/leave flows to the separated settings and player nodes.
3. Move host kick/ban and abandoned-room cleanup to narrowly scoped paths.
4. Split game-state transactions into smaller transactions and move private values out of broadly readable room data.
5. Add database rules for each path and test allowed and denied operations using the Firebase Rules Playground / Emulator Suite where available.
6. Publish the rules only after the new APK has passed create, join, private-room password, public-room discovery, waiting-room, multiplayer-round, disconnect/rejoin, report, and moderation tests.

## Current client paths requiring migration

- `CreateGameActivity.kt`: creates the full room object at `games/{gameCode}`.
- `JoinGameActivity.kt`: reads the full room for public discovery and join validation, then transacts at the full room path.
- `GameWaitingActivity.kt`: uses full-room transactions for host recovery, kick/ban, unban, and leave flows.
- `OnlineGameRoundActivity.kt`: uses full-room transactions for repair, round initialization, guesses, scoring, host moderation, and leaving; also registers disconnect updates.
- Admin/report flows use separate database roots and should remain separate during this migration.

## Release gate

No new Firebase rules should be published until all client paths above have been migrated and the resulting APK has passed the test checklist. The existing published rules remain active during the migration.
