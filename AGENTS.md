# AGENTS.md

Instructions for AI coding agents working on this repository.
Read this before making any changes.

## Project

- **Notes 2.1 (notepad4)** — a personal Android notes app: a modern port of the
  `com.android.demo.notepad3` SDK demo (~2011, targetSdk 15).
- Package: `com.android.demo.notepad4`. Installs side-by-side with the original app.
- **Java only** (no Kotlin). minSdk 24, targetSdk 35, compileSdk 35.
- Deliberately minimal dependencies: androidx (appcompat, preference, recyclerview)
  and Material 3 only. Do not add dependencies without an explicit request.

## Build & test

```
gradle assembleDebug        # debug APK
gradle assembleRelease      # release APK (signed with the debug key — by design)
gradle testDebugUnitTest    # crypto unit tests — ALWAYS run after touching
                            # CryptoHelper or NoteEdit
```

- `local.properties` with `sdk.dir=<Android SDK path>` is required locally;
  it is gitignored — never commit it.
- Environment: JDK 17 (Temurin), Gradle 8.11.1, AGP 8.7.3,
  SDK platforms 34/35, build-tools 34.0.0/35.0.0.

## Architecture map

`app/src/main/java/com/android/demo/notepad4/`

| File | Role |
|---|---|
| `Notepadv3.java` | notes list: section chips, search, sort dialog, insets |
| `NoteEdit.java` | editor: lock/unlock password window, save flow, FLAG_SECURE |
| `NotesDb.java` | SQLite helper; schema 1:1 with the original app |
| `CryptoHelper.java` | key derivation + cipher (see invariants below) |
| `LabelManager.java` | sections/labels storage (prefs string + DB labels column) |
| `SectionsActivity.java` / `SectionsAdapter.java` | section management UI (drag-to-reorder) |
| `BackupManager.java` / `BackupManagerActivity.java` | backups in `Documents/notes4` |
| `DbRestore.java` | database restore via SAF with SQLite validation |
| `SettingsActivity.java` | settings screen (theme, text size, preview) |
| `Reminder.java` / `WidgetController.java` | stubs for future phases |

## Critical invariants — do not break

1. **Crypto compatibility.** `CryptoHelper` must stay byte-for-byte compatible
   with the original app's database (verified against real legacy data; the
   golden vectors were removed from the repo for privacy). Never change: the
   salt, the KDF construction (MD5-based, effectively one iteration), the cipher
   transformation, the lowercase-hex encoding, or the `mode=1` semantics.
2. **Database schema.** Table `notes`, database version 6, file name `data`.
   `onUpgrade` may only ADD columns (tolerate "duplicate column"); never drop
   or rename. Old user backups must remain openable.
3. **Passwords are never persisted.** No note passwords in SharedPreferences,
   the database, logs, `savedInstanceState`, or crash reports. The crypto helper
   is instance-scoped (never `static`) and is cleared in `onDestroy`.
4. **Save-flow guard.** A locked note whose password was not entered must never
   be overwritten (see the guard in `NoteEdit.saveState()`).
5. **Privacy UI.** Keep `FLAG_SECURE` on the editor screen.
6. **Test data: synthetic only.** Never add real user notes, passwords, or DB
   dumps to the repo, tests, or docs.

## Style & conventions

- Code comments: **Russian** (established style). Do not translate existing ones.
- UI strings: add every string to BOTH `values/strings*.xml` (English) and
  `values-ru/strings*.xml` (Russian).
- Markdown/descriptive files in this repo: **English only**.
- `app_name` is locale-dependent: `values` = "Notes 2.1", `values-ru` =
  «Заметки 2.1».
- Material 3 components; dark/light + dynamic color; every new screen must
  handle window insets (edge-to-edge on Android 15).
- Every build: `versionCode++`, `versionName '2.1.0-betaN'`, plus a line in the
  local build journal (kept outside this repo).

## Security & repository rules

- The repo is **public** (Apache 2.0): never commit personal data, local paths,
  credentials, APKs, or user data.
- Release APKs are published as GitHub Releases (tag `v<versionName>`) with the
  SHA-256 checksum in the release notes.
- Keep `LICENSE` and the attribution to the original Android SDK demo intact.

## Release procedure

1. Bump version (`versionCode`, `versionName`), build, run unit tests.
2. `gradle assembleRelease` — deliver the APK (chat and/or GitHub Release).
3. Commit and push repo changes to `main`.

## Avoid

- Kotlin, new dependencies, refactors of `CryptoHelper`/`NotesDb` beyond the
  invariants above.
- Orientation changes — the app is portrait-locked by design.
- Logging note bodies, titles, or passwords anywhere.
