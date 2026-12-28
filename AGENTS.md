# Parse and Parsley: notes for agents

A single-user, local-only recipe app: import recipes from PDFs, web pages, YouTube, photos and text, then cook and shop from them.
Android is the product; the desktop target is a development harness.
Reliable import is the user's first priority, and readability from the kitchen counter is what the design is judged by.

## Current state (2026-12-22)

The v1 build order in section 7 of the [design spec](docs/superpowers/specs/2026-12-21-recipe-app-design.md) is finished: import engine, core app, camera import, shopping list, backup and restore.
A design pass and unfinished-recipe drafts came after it.
Nothing is half done.

Next, in no fixed order; ask the user which:

- **Real-phone checklist** in [app/README.md](app/README.md#phone-checklist). Needs the user's phone. Most of it also has emulator results in the same file; on-device AI, the camera scanner, 50 MP photos and sharing from real apps do not.
- **Photo import tuning.** Needs 5 to 10 photos of cookbook pages or recipe cards from the user, in `corpus/sources/images/`. Then tune `OcrMapper` and `MultiRecipeDetector` against them.
- **Gemini Nano evaluation.** The harness is built, the run on a phone is not done: [nano-app/README.md](nano-app/README.md). The user's phone is a Pixel 10 Pro XL, the model the harness was written for; Nano also needs its bootloader locked. (The Pixel 9 in these docs is the emulator.)
- **Windows build.** Proposed, not approved. Photo import would not work there, because the text reader is Android only.

Small known issues:

- On-device AI is not connected: `AndroidGraph` passes `onDevice = null`, so Settings says "Not used yet" on every phone. When it is connected, that text must tell "not supported" from "needs a download". Decide after the Gemini Nano evaluation.
- `docs/screenshots/shopping.png` still shows "Head garlic"; the app now lists it under Garlic, as "1 head".
- Single-column PDFs (printed web pages) are read by the text rules, through `flowingText()`. It is tuned on four self-made Chrome printouts in `corpus/pdf/`; real blog pages and other browsers are not tried yet. A group name without "For the" ("Stew") is kept as a line of the ingredient list.
- "Share file" sends the recipe main image but not the photos in the notes. Backups hold both.
- There is one draft slot. Changing another recipe, or finishing another import, replaces a waiting draft without asking.
- Draft notes are joined into one text when a recipe is saved.
- A digit at the start or end of a word (`0il`) is not flagged as a garbled OCR word; one inside a word is.

## Modules

| Module | Holds |
| --- | --- |
| `import-core` | Extractors and AI providers: a source document in, a `RecipeDraft` out. No UI, no storage. |
| `app-core` | Data model, SQLDelight database, repositories, `ImportService`, OCR mapping, Markdown, backup, key storage. |
| `app` | Shared Compose UI and wiring. `AppGraph` is the hand-written dependency graph, built once per platform. |
| `androidApp` | The Android application: `MainActivity` and share intake. |
| `import-eval` | Scores the extractors against the corpus. |
| `nano-app` | A separate Android app that runs the corpus through Gemini Nano. |

Packages are `com.recipeapp.*`; the Android application id is `com.parseandparsley.app`.

## Setup

Two things are git-ignored, so a fresh clone or worktree lacks them:

- `local.properties` with `sdk.dir`. Without it the Android build cannot find the SDK.
- `corpus/sources/`, copyrighted samples with their manifest and transcriptions. Without it the tests that need it are skipped, so check that it is linked before trusting a green import run. See [corpus/README.md](corpus/README.md).

In a worktree, copy the first and symlink the second from the main checkout.
The build uses JDK 21.

```bash
./gradlew check :androidApp:assembleRelease --parallel    # everything; about 45 s when warm
./gradlew :app:desktopTest --tests '*Draft*'              # one area
```

Running the app, the emulator (it needs `-memory 4096`) and the phone are covered in [app/README.md](app/README.md).
Compose Multiplatform 1.10.3 and navigation 2.9.2 are pinned, because newer ones need compileSdk 37.

## Working agreements

- Use one worktree per task, in `.claude/worktrees/<name>`. Merge to local `main` with `--ff-only` after review and a full check.
- Ask the user before every push, and before deleting a worktree or branch.
- Prefer the emulator for anything that does not need real hardware.
- Look at screenshots of UI changes, at normal and 1.8x font size. Show the user mockups before a change of design.
- Before a structural choice (a new class or module, a second variant of something), agree the shape with the user.
- This repository is public (GPLv3). Never commit text from `corpus/sources/` or any other published recipe, not even in a test or a plan: write an original one.
- The Gemini key is in the git-ignored `.env` of the main checkout. Never print it, and ask before using it for anything new.
- `tools/` and `run/` in the main checkout are the user's own helper scripts. Leave them uncommitted.

## Decisions to keep

- Import tries rules first, then on-device AI, then cloud AI with the user's own key. Cloud AI always goes through the consent check.
- Nothing is fetched or read from a share until the user presses Import. Shared content is untrusted: see `ShareIntake` and `PublicFetch`.
- No accounts and no sync. The AI key, the "use cloud AI without asking" setting and drafts are left out of backups.
- Pasted and shared text is limited to 100,000 characters, and longer text is refused, not cut. Android crashes when saved state nears 1 MB.
- A shopping line that cannot be read safely shows its original text. Different products never merge.
- An asterisk in a Food Wishes ingredient (`ice cold *water`) is a footnote marker, not a bug.
- Replacing the recipe main image never deletes it: the old one becomes a photo in the notes. Every picture has a file name of its own.
- Say "recipe main image" in the UI, never "hero image".
- Light theme only for now.
- Public screenshots come from a release build with original recipes and CC0 photos: [docs/screenshots/README.md](docs/screenshots/README.md).

## Where to read more

Specs, plans with their status, and results are in `docs/superpowers/`.
How drafts work and what was checked on the emulator are in [app/README.md](app/README.md#drafts).
Update "Current state" here when it changes.
