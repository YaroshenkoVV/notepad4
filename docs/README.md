# Notes 2.0 (notepad4) — port details

A port of **com.android.demo.notepad3** ("Notepad v3", Android SDK demo, ~2011)
to modern Android. The original APK was built against targetSdk 15 and could
not be installed on Android 14+.

## Identification
| | Old app | New app |
|---|---|---|
| Package | `com.android.demo.notepad3` | `com.android.demo.notepad4` |
| Label | "Notes" | **"Notes 2.1"** |
| targetSdk | 15 | **35** |
| minSdk | 4 | **24** |
| Signature | original (obsolete) | debug key of the build machine |
| Install | — | side-by-side with the old app (old one untouched) |

## Kept 1:1 from the original
- **Database schema** (table `notes`, file `databases/data`, version 6) —
  old databases open without migrations
- **Encryption scheme** — fully compatible with the original: the same key
  derivation and cipher produce byte-for-byte identical ciphertext, so notes
  encrypted by the old app decrypt in the new one (and vice versa).
  Exact parameters are in the code comments of `CryptoHelper`.
- Trash/archive and label logic (`:Active:`, `:Trash:`), sorting, auto-backups,
  widget (stubs)

## Changed deliberately
- **No third-party crypto provider** — standard JDK crypto only
  (the original relied on a provider that no longer exists on modern Android;
  the result is byte-for-byte identical, verified against real notes)
- Material 3 + Material You, dark/light theme, settings screen (androidx.preference)
- List: RecyclerView + section chips instead of ListActivity + dialog
- Database restore from a file via SAF (no root)
- Backups to `Documents/notes4` via MediaStore (API 29+), with a manager
  screen and an automatic `_auto` safety copy before restoring
- Edge-to-edge/insets handling (Android 15): toolbar, FAB, keyboard — all correct
- Removed: SMS import, note sharing, todo list, pictures, widget (stubs),
  multi-select, quick SD-card backups
- The password is set with **a single entry** (the original required two)

## Code structure
See the root README.

## Building
- JDK 17 (Temurin), Gradle 8.11.1, AGP 8.7.3, Android SDK 34/35
- `gradle assembleDebug` — debug APK; `gradle assembleRelease` — release APK
- `gradle testDebugUnitTest` — crypto tests (6/6 green, synthetic vectors)

## License

Apache License 2.0 — see the [LICENSE](../LICENSE) file in the repository root.
The original NotePad demo from the Android SDK samples is Apache 2.0 as well,
and this port keeps the same license.
