# Parse and Parsley

Parse and Parsley is an Android app that turns recipes from anywhere into one tidy, readable collection.
Give it a web page, a PDF, a photo of a cookbook page, a YouTube link or some pasted text, check what it read, and save it.
Then cook from it and shop from it.

Everything is stored on the phone.
There are no accounts and no sync.

| Library | Recipe | Shopping list |
| --- | --- | --- |
| <img src="docs/screenshots/library.png" width="240" alt="Grid of recipe photos with titles, times and filter chips"> | <img src="docs/screenshots/recipe.png" width="240" alt="Roasted Tomato Soup with its photo, rating, description and ingredients"> | <img src="docs/screenshots/shopping.png" width="240" alt="Shopping list grouped by store section, with combined amounts"> |

| Add a recipe | Review an import | Mark cooked |
| --- | --- | --- |
| <img src="docs/screenshots/import.png" width="240" alt="Import screen with a link field and options for photos, files and pasted text"> | <img src="docs/screenshots/review.png" width="240" alt="Review screen showing the original page above the text read from it"> | <img src="docs/screenshots/cooked.png" width="240" alt="Mark as cooked pop-up with a star rating and an optional note"> |

## Features

- **Import** from web pages, PDFs, photos, YouTube links, Markdown files and text, including from Android's share menu.
- **Review before saving:** the original stays next to the result, and lines that were hard to read are highlighted.
- **Library** with search, tags, star ratings, and filters such as cooked and not cooked.
- **Shopping list** that adds up amounts across recipes and groups them by store section.
- **Cooked log** with a date, a rating and a note.
- **Backup and restore** of all recipes, photos and the shopping list in one file.

Imports use built-in rules first.
If those can't read a recipe, the app can use Google's Gemini with your own API key, and by default it asks before sending anything.
On-device AI is not connected yet.

## Install on a phone

You need Android 8.0 or later.

1. On the phone, open the [latest release](https://github.com/troglodyte/parse-and-parsley/releases/latest) and download the `.apk` file.
2. Open the file. If Android asks, allow your browser or file manager to install unknown apps.
3. Tap **Install**.

To update, install a newer release over the old one: your recipes stay.
[Obtainium](https://github.com/ImranR98/Obtainium) can do that for you.
Uninstalling the app deletes its recipes, so save a backup first in **Settings**.

Importing from a YouTube link usually needs your own Gemini API key, which you can add in **Settings**.

## Requirements for building

- JDK 21
- The Android SDK with platform 36
- An Android 8.0 or later phone, or an emulator, to run the app

Tell Gradle where the SDK is in a `local.properties` file at the root of the repository:

```properties
sdk.dir=/home/you/Android/Sdk
```

Run every command below from the root of the repository.

## Build

Build the debug app:

```bash
./gradlew :androidApp:assembleDebug
```

The result is `androidApp/build/outputs/apk/debug/androidApp-debug.apk`.
To install it, turn on USB debugging on the phone, connect it, and run:

```bash
~/Android/Sdk/platform-tools/adb install -r androidApp/build/outputs/apk/debug/androidApp-debug.apk
```

`-r` updates the app in place and keeps the recipes on the phone.
Android refuses an update signed with a different key, and debug builds from another computer have a different key.

Build the release app:

```bash
./gradlew :androidApp:assembleRelease
```

Without a signing key the release APK is unsigned, and a phone will not install it.
To sign it with your own key, add a line to `local.properties` that points to a file outside the repository:

```properties
signing.properties=/path/to/signing.properties
```

That file holds `storeFile`, `storePassword`, `keyAlias` and `keyPassword`.

A desktop version exists for development:

```bash
./gradlew :app:run
```

[The app notes](app/README.md) cover the emulator, cloud AI on the desktop and the checklist for a real phone.

## Test

Run all tests and lint:

```bash
./gradlew check --parallel
```

The tests cover the importers, the database, backups and the screens.
They run on the computer, so no phone or emulator is needed.

To run one module, or one group of tests:

```bash
./gradlew :import-core:jvmTest                          # reading recipes
./gradlew :app-core:jvmTest                             # storage, shopping list, backup
./gradlew :app:desktopTest                              # screens
./gradlew :app:desktopTest --tests '*ShoppingUiTest*'   # one test class
```

Gradle writes a report for each module to `<module>/build/reports/tests/`.

Some tests read real recipes that are copyrighted and therefore not in the repository.
Without those files they are skipped.
[The corpus notes](corpus/README.md) explain how to use your own.

## Project layout

| Module | Holds |
| --- | --- |
| `import-core` | Reads a source document into a draft recipe |
| `app-core` | Database, shopping list, Markdown and backups |
| `app` | The screens, built with Compose Multiplatform |
| `androidApp` | The Android application |
| `import-eval` | Scores the importers against sample recipes |
| `nano-app` | A separate app for testing on-device AI |

The [design spec](docs/superpowers/specs/2026-12-21-recipe-app-design.md) explains how the parts fit together, and [AGENTS.md](AGENTS.md) holds the working notes and known issues.
The photos in the screenshots are CC0; [their sources are listed here](docs/screenshots/README.md).

## License

Parse and Parsley is free software under the [GNU General Public License, version 3](LICENSE), with [an additional permission](LICENSE-EXCEPTION.md) to combine it with Google ML Kit and Google Play services, which are not open source.
The Figtree font is under the [SIL Open Font License](app/src/commonMain/composeResources/files/figtree_OFL.txt).

Copyright (C) 2026 Michael Harris
