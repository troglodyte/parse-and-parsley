# Backup and restore (spec §7 step 6)

One zip holds the whole library. Restoring merges it in: by recipe UUID, newer `updatedAt` wins, ties keep the local copy.
The Kotlin interface is fixed in `app-core/.../backup/BackupService.kt`; B1 and B2 are built against it in parallel.

## Decisions

- **The recipe is the unit of merge.** Every write to tags, content or cooked events already bumps the recipe's `updatedAt`, so the winning side brings all of them and its import record. A recipe deleted here but present in the backup comes back.
- **Format version 1:** `manifest.json` first (`format: "parse-and-parsley-backup"`, `version`, `createdAt`, `recipes` count), `recipes/<id>.json` one per recipe (including its import record), `shopping.json` (lines and category corrections), `files/<path relative to the image store>`. Unknown JSON keys are ignored; a higher `version` is refused with "made by a newer version of the app".
- **Never in a backup:** the API key and all of the `Setting` table (it holds cloud consent, which must be given again on a new device).
- **Category corrections** merge by ingredient key, newer wins. **Shopping lines** return only when this device has no recipes and an empty list; otherwise an old backup would refill a list already bought.
- **Streaming.** Libraries hold PDFs and 50 MP photos, so files are never all in memory. Do not use `ZipFiles`. Write with `ZipOutputStream`; read with `java.util.zip.ZipFile` (random access, and a truncated file fails on open).
- **Preview, then apply.** `plan` changes nothing; `restore` touches only ids in the plan, and rechecks each `updatedAt` inside the transaction (skips the recipe if the local copy has become as new).
- **Crash-safe order:** extract files, then one database transaction, then delete files that no longer belong to anything. For a *replaced* recipe, files go to `<id>/restored-<now>/<name>` (an earlier `restored-*/` prefix is stripped first) and the paths in the recipe and import record are rewritten, so the old files stay intact until the commit. A failure before the commit deletes what was extracted.
- **The file is untrusted.** Ids must be UUIDs matching their entry name; file paths must start with the owning recipe's id and have no empty, `.` or `..` segment, backslash or NUL; ratings 0..5. Caps, as named constants, counted on bytes actually read and never on declared sizes: 1 MB manifest, 16 MB per JSON, 200 MB per file, 4 GB in total, 200,000 entries. Over a cap, or malformed: `BackupException`, nothing changed.
- A file the recipe names but the zip lacks is counted in `missingFiles`, not an error.

## Phases

- **B1 core** (`app-core`): DTOs, `BackupService`, the repository methods it needs, tests.
- **B2 app** (`app`): `BackupFiles` seam with Android (create/open document) and desktop versions, `BackupState`, the Settings section, tests.
- **B3:** join, review, mutation checks, emulator run: back up, clear the app's data, restore.

## Status

- [x] B1
- [x] B2
- [x] B3

2026-12-22: all done. Added in review: line breaks in paths are refused (import paths are stored one per line), an image missing from the backup is kept if this device still has it, and the preview counts category corrections. Emulator run: import a PDF recipe, back up, clear the app's data, restore: files byte-identical, rating and shopping list back.

Known limits: overwriting an earlier backup on Android and failing half way loses that earlier file (the system picker offers no swap). Backups over 4 GB are refused. Backups with more than 65,535 entries are untested.
