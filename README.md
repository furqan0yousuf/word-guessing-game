Word Guessing Game

Android multiplayer word guessing game.


## Firebase Realtime Database security tests

The rules test harness is emulator-only. It uses the isolated project ID `demo-fysi-rules` and the copied rules file `database.rules.emulator.json`; it does not connect to or publish rules to the production Firebase project.

Requirements: Node.js 20 and Java 17.

Run from the repository root:

```bash
npm install
npm run test:rules
```

The current baseline test intentionally demonstrates that any authenticated player can read and overwrite another room under the currently supplied rules. This is an expected test pass documenting a security gap, not a sign that the game is secure. After the Android data-access migration and replacement rules are ready, change this baseline test to expect those cross-player reads and writes to fail.

Do not use `firebase deploy` with the emulator configuration. Do not publish `database.rules.emulator.json` as production rules.
