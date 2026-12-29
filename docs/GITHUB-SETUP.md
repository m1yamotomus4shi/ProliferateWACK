# Making a release

For the owner of this repository. The app finds its updates at `repo=` in `release.properties` and only installs files signed with the
release key.

## Once: the signing key

`powershell -ExecutionPolicy Bypass -File tools\release\keygen.ps1` writes two files into `C:\Users\<you>\.proliferate-release\`:

- `proliferate-release-private.key`: **the private key.** Back it up. Never put it in the project, never upload or send it. If it is
  lost, everyone has to download the next version by hand.
- `proliferate-release-public.txt`: its line `publicKey=…` belongs in `release.properties`. Only apps built after that check for updates.

The Android app has its own signing key in the same folder. Without that same key a phone refuses the update.

## Each version

1. Put the number in `version.txt` and write `docs/release-notes/<version>.md`. The part "In short" is what players see once in the app
   (3 to 8 short points).
2. After a change to `LICENSE`, `NOTICE.md` or `THIRD-PARTY-NOTICES.txt`: `node tools/release/copy-legal.mjs`.
3. Run the tests: `java bridge/Launcher.java test` and `node bridge/test/web/run.mjs`.
4. Build: `tools\package-app.ps1 -Friends -Zip` (the portable zip), `tools\make-installer.ps1` (the installer, needs Inno Setup) and
   `gradlew assembleRelease` in `android\`.
5. Sign with `tools/release/ReleaseTool.java` (`sign`, `android`, then `verify`). It writes `latest.json`, which the apps read.
6. Publish a GitHub release with the tag `v<version>`, the notes, and four files: the installer, the portable zip, the APK and
   `latest.json`.

GitHub Actions can also build the Windows zip (Actions > Release). That needs the secret `PROLIFERATE_SIGNING_KEY`.

## How players get it

- The app looks once a day, or with **Check for updates** on the home screen. One press on **Install** does the rest. Decks and settings stay;
  the old version is deleted once the new one works, and a failed update is undone.
- New cards from Forge need no release: the PC app looks every few hours and puts them in while it runs.
