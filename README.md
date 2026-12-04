# Soul Knight Save Editor — English fork

An English-language fork of [Show-o4210/Soul-Knight-Save-Editor](https://github.com/Show-o4210/Soul-Knight-Save-Editor)
(骑士档案馆), a local save editor for **Soul Knight** (元气骑士) on Android.

The upstream project is MIT-licensed. This fork keeps the same logic and only changes the
user-facing language, the app name and the package id.

- **App name:** Soul Knight Save Editor
- **Package id:** `com.example.soul_knight_save_editor.en` (installs alongside the Chinese build)
- **Version:** `2.0.5-rc05-en1`
- **Upstream docs:** still Chinese — see `README.zh.md`, `docs/` and `desktop/`.

## Install

1. Download `SoulKnightSaveEditor-2.0.5-rc05-en1-debug.apk`.
2. Allow installation from unknown sources and install it.
3. Because the APK is **debug-signed**, it cannot upgrade an official release build.
   The package id is different, so the two can coexist. If you install a *release*
   build of this fork later, uninstall the debug one first.
4. Root (or Shizuku started through root) is required, same as upstream.
5. Fully close Soul Knight before reading or writing saves.

## Build

You need JDK 17+ and an Android SDK with platform `android-36.1` and build-tools `36.0.0`.

```bash
cd android
./gradlew :app:assembleDebug
# output: app/build/outputs/apk/debug/app-debug.apk
```

## Translation notes

- All UI strings, dialogs, status messages and error text were translated to English.
- Game data names (weapons, items, tapes, skins, pets) are **community translations**,
  not the official in-game English localization. Where the official name was unknown,
  a literal or descriptive name was used.
- Code identifiers, file names, package names, `testTag`s and save-format keys were not
  changed.
- The optional Python desktop app (`desktop/`) is **not** translated in this fork.

## Safety (same as upstream, please read)

- Back up your save folder before writing. The tool also makes its own backups, but keep one outside the app.
- The game may switch to the Rijndael `.data.new` format after a cloud-save session; if edits
  do not appear, use the app's format selector and re-apply while the game is closed.
- If cloud save is enabled, the next sync can overwrite local edits. Prefer an offline account.
- ChillyRoom's support pages state that detected save modification can permanently freeze an
  account. Use this on accounts you can afford to lose.

## Credits

All original code and design: [Show-o4210](https://github.com/Show-o4210/Soul-Knight-Save-Editor)
and contributors. This fork only adds the English localization. MIT license, see `LICENSE`.
