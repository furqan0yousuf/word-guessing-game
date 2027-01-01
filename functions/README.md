# Firebase backend functions

This folder contains the first server-owned online-game operations for FySi:
- `createGame`
- `joinGame`

These callable functions are currently an isolated backend foundation. **They are not deployed to the live Firebase project and are not yet called by the Android app.** The Android app still uses its existing game flow, so do not publish the target database rules or remove legacy `/games` access at this stage.

## Local emulator tests

From the repository root:

```bash
npm install
npm install --prefix functions
npm run test:backend
```

The backend test command starts the Realtime Database and Functions emulators using `firebase.backend-emulator.json`, runs `tests/firebase-backend.test.mjs`, and shuts the emulators down.

The tests use the demo project ID `demo-fysi-backend`. They do not connect to or modify the production Firebase project.

## Runtime configuration

The Functions runtime must have `FIREBASE_DATABASE_URL` configured to the Realtime Database URL for the same Firebase project. The Admin SDK uses this URL to connect to the database.

The emulator test harness sets `FIREBASE_DATABASE_EMULATOR_HOST` and `GCLOUD_PROJECT` automatically. Do not add production credentials or service-account keys to this repository.

## Deployment and migration status

Before deployment or Android integration:
1. Complete and test the remaining server-side operations used by waiting rooms, gameplay, moderation, and room lifecycle.
2. Migrate Android screens to the new callable functions and safe read models, preserving existing game behavior.
3. Test the complete app with multiple devices against a non-production Firebase environment.
4. Review App Check, abuse/rate limits, logging, and cost controls.
5. Only after explicit approval, configure billing if required, deploy Functions, and publish the final database rules.

Never deploy these functions or publish `database.rules.target-draft.json` as production rules as a standalone step. The legacy client still depends on the current `/games` path.
