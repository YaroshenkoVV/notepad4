# notepad4 — Notes 2.1

A personal Android notes app: a modern port of the classic SDK demo
`com.android.demo.notepad3` (Android SDK sample, ~2011) to modern Android.

| | Old app | This app |
|---|---|---|
| Package | `com.android.demo.notepad3` | `com.android.demo.notepad4` |
| Label | Notes | Notes 2.1 |
| targetSdk | 15 | 35 |
| minSdk | 4 | 24 |

## Features
- Notes: list with section chips, search, sorting (date/name, asc/desc)
- Sections: create, rename, delete (with a choice of what happens to the
  notes), drag-and-drop reordering via the handle on the right
- Password-protected notes, fully compatible with the original app database
  (byte-for-byte; scheme details are in the code comments)
- Archive (instead of trash), move a note to another section
- Backups: `Documents/notes4` folder, files named `yyyy-mm-dd-hh-mm-ss.bkpnt4`;
  a backup manager screen with statistics (count, latest date, total size);
  when restoring over a non-empty database, an automatic `_auto`-suffixed
  copy of the current notes is created first
- Database restore from a file via SAF (no root required)
- Material 3 + Material You, dark/light theme, settings (theme, text size,
  show note preview in the list)
- Proper edge-to-edge handling (Android 15), insets handled everywhere

## Security
- Note passwords are never stored anywhere (only in memory while in use)
- The crypto helper is instance-scoped (not static) and cleared in `onDestroy`
- The password is never written to `savedInstanceState`
- `FLAG_SECURE` on the editor screen (blocks screenshots and the recents
  thumbnail)
- Release builds (non-debuggable), `allowBackup=false`
- Screen orientation locked (portrait)
- Unit-test vectors are synthetic — no real user data in the project

## Building
- JDK 17, Gradle 8.11.1, AGP 8.7.3, Android SDK 34/35
- `gradle assembleDebug` — debug APK
- `gradle assembleRelease` — release APK (signed with a debug key for
  personal installs; update over previous builds works)
- `gradle testDebugUnitTest` — crypto unit tests (6/6)

## Structure
```
app/src/main/java/com/android/demo/notepad4/
├── NotepadApp.java            — Application, theme
├── Notepadv3.java             — notes list
├── NoteEdit.java              — editor (lock/unlock, insets, expandable title)
├── NotesDb.java               — SQLite (schema 1:1 with the original)
├── CryptoHelper.java          — key derivation + cipher (standard JDK crypto)
├── CryptoHelperException.java
├── LabelManager.java          — sections/labels
├── SectionsActivity.java      — section management screen
├── NotesAdapter.java          — list adapter
├── BackupManager.java         — backups in Documents/notes4
├── BackupManagerActivity.java — backup manager screen
├── DbRestore.java             — database restore (SAF, with validation)
├── SettingsActivity.java      — settings
├── Reminder.java              — stub (reminders phase)
└── WidgetController.java      — stub (widget phase)
```

## Documentation
See `docs/README.md` for port details: what is kept 1:1 from the original,
what was changed deliberately, and compatibility notes.

## License

Apache License 2.0 — see [LICENSE](LICENSE).

This project is a port of the NotePad demo from the Android SDK samples,
which is distributed under the Apache License 2.0. The port keeps the same
license: attribution to the original is preserved, and the Apache 2.0 patent
grant applies.

Note: the app's launcher label in the Russian locale is still «Заметки 2.1»
(UI strings), while "Notes 2.1" is the project's English name.

---
Personal project. Original demo: Android SDK samples, Apache License 2.0.
Port: Copyright 2026 YaroshenkoVV.
