# app: Parse and Parsley

Compose Multiplatform app. `:app` holds the shared UI and wiring (`AppGraph`), `:androidApp` is the Android application (`com.parseandparsley.app`). The desktop target is a dev harness; Android is the product.

## Desktop (dev harness)

```bash
./gradlew :app:run                      # window; data in ~/.local/share/recipe-app-dev/
GEMINI_API_KEY=... ./gradlew :app:run   # cloud AI (YouTube links); the desktop vault is read-only, so Settings shows no key field
```

On a headless machine use `SKIKO_RENDER_API=SOFTWARE_FAST xvfb-run -a ./gradlew :app:run`. **Load corpus samples**, in the library's **⋮** menu, saves the `corpus/expected` drafts so there is something to look at.

## Drafts

An unsaved edit or an open Review survives the system killing the app, a swipe away from the recent apps and a restart of the phone. Reopened from the recent apps, the screen comes back as it was. After a fresh start the library shows "You have an unfinished recipe" with **Continue** and **Discard**.

- There is one slot. Another import or edit takes it only once it has something of its own to store (a Review as soon as it opens, an edit once it differs from the recipe). Opening a screen leaves a waiting draft alone.
- Saving or discarding removes the draft, as does a share that replaces the work, or deleting the recipe being edited.
- Files are in `filesDir/drafts` (desktop: `~/.local/share/recipe-app-dev/drafts`): `draft.json` and one `.bin` per picture or PDF. They are not part of backups. A draft that can't be read is removed.
- Typing is stored after a 500 ms pause, and at once when the app leaves the foreground.
- Not kept: a crop in progress, the chosen tab and scroll position, an AI retry that was still running.

Checked on 2026-12-22 (Pixel 9 emulator, debug build), for a changed Edit and for a Review of a shared image (one page):

- Home, `am kill`, reopen from the recent apps: the Edit screen and the Review come back with what was typed just before leaving; the Review still shows the page image and the source text.
- After a force-stop (Edit), and after a swipe away and a reboot (Review): the library offers it and **Continue** opens it.
- The drafts folder is empty after Save, after **Discard** on the library card and after leaving an untouched Review.
- Not tried on the emulator: a PDF source, several pages, a crop, an AI retry after a restore.

## Android

```bash
ADB=~/Android/Sdk/platform-tools/adb
$ADB devices                                   # the phone must be listed as "device"
./gradlew :androidApp:assembleDebug
$ADB install -r androidApp/build/outputs/apk/debug/androidApp-debug.apk
$ADB shell am start -n com.parseandparsley.app/com.recipeapp.androidapp.MainActivity
```

Needs USB debugging on. Nano needs a Pixel 10 Pro XL-class phone with a locked bootloader (see `nano-app/README.md`).

## Verified without a phone

`./gradlew check` (JVM, Robolectric and Compose UI tests, lint) and the APK build pass. On desktop, with real network sources: an ATK PDF, French Cooking Academy and Food Wishes pages, a YouTube link through cloud AI, and a Markdown round trip. Results are in the Status section of `docs/superpowers/plans/2026-12-21-core-app.md`.

## Recording OCR fixtures (debug builds)

In a debug build the library's **⋮** menu has **Record OCR fixture**. It picks images, scales and OCRs them like an import, and writes `{"pages":[...]}` (the format of `corpus/ocr/`) to the app's external files directory. Pull them with:

```
~/Android/Sdk/platform-tools/adb pull /sdcard/Android/data/com.parseandparsley.app/files/ocr-fixtures corpus/ocr-recorded
```

## Release builds

Release builds go through R8, which removes code that looks unused. The tests run on the unshrunk code, so they can't notice when it removes too much: the first try broke every photo import.
Before a release, install the release APK and import a photo, a PDF and a web link, save and restore a backup, and reopen a draft after a force-stop. The Pixel 9 emulator runs the ARM build.
Raise `versionCode` and `versionName` in `androidApp/build.gradle.kts` each time.

## Emulator

Most of the checklist below can be run without a phone. `-read-only` leaves the virtual device as it was.

```bash
~/Android/Sdk/emulator/emulator -avd Pixel_9 -read-only -no-snapshot -memory 4096     # add -no-window to run headless
```

With the default 2 GB the system kills the app right after it starts (`lowmemorykiller` in logcat). Even with 4 GB, wait until the first minute after boot has passed.

To share a file from adb, pass the URI with `-d` as well as `EXTRA_STREAM`, plus `--grant-read-uri-permission`; without `-d` the app gets no read access.

Checked on 2026-12-22 (Pixel 9, Android 17), after fixing what it found:

- Upgrade from the build before the shopping list: recipe, rating, tag and cooked log survive.
- Shared text, a PDF, a PDF named `.md` and an image are accepted. `file://`, our own FileProvider authority, a file over 25 MB and a file without read permission are refused with a message.
- ATK PDF import: title, main image and the page images on Review. Image import through ML Kit OCR.
- Save by touch, form above the keyboard, system back on Review with unsaved edits.
- Shopping list: combined amounts, asking before adding twice, ticks and view kept after a force-stop, 1.8x font size, text given to the share sheet.
- Key vault: save, still set after a force-stop, remove, no plaintext on disk.
- Web link: a shared French Cooking Academy link is filled in, not fetched until Import, and saves with its image. `http://192.168.1.1/` is refused. A YouTube link without a key says it needs one.
- File picker (Downloads): a `.md` and a `.zip`. Sharing those recipes again gives the same Markdown as the original (a lone `.md` has no image).
- Two recipes on one image: the banner, Save disabled until a choice is made, "Crop to one recipe" with a finger-sized miss of the corner, "It's one recipe".
- A share while Review is open: Import opens with the new item.
- Backup: save to Downloads, clear the app's data, restore. Files are byte-identical, rating and shopping list come back; restoring again says there is nothing to restore.
- A share during unsaved edits asks first; "Keep editing" keeps them.
- Edit: system back asks after a change and just leaves without one. Yield, times and long ingredient lines are readable at phone width.

Checked on 2026-12-28 (Pixel 9 emulator, debug build), for photos in the notes:

- Upgrade from 0.3: the recipe survives. Two photos from the system picker, one of them 48 MP and rotated by EXIF: both upright, in the notes and in the swipe.
- A new main image from the picker, cropped, is on show at once and on the library card.
- Not tried: the picker on Android 12 and older, TalkBack.

Checked on 2026-12-28 (Pixel 9 emulator, release build), for tag suggestions:

- The dropdown shows in full between the box and the keyboard, on the recipe page and in Review. A tap adds or completes the tag, and the keyboard stays.
- Fast typing in the editor's tags box loses no letters.
- Not tried on the emulator: 1.8x font size (looked at in desktop screenshots), TalkBack.

Checked on 2026-12-22 after the design pass (Pixel 9 emulator, release build, normal and 1.8x font size):

- Looked at: library grid and list, search, a filter, no results, empty library; a recipe with and without a photo, a long title, ⅓ and ½ in ingredient lines, the **⋮** menu, the delete dialog; Add a recipe with the keyboard up; Review (source, editor, warning, two recipes); Edit; Crop; Shopping (both views, empty, item details, clear dialog); Settings; the restore and "Open what was shared?" dialogs.
- The bottom bar hides with the keyboard and sits above the navigation bar. System back: Library → Shopping → Settings → back lands on the library; recipe → View list → back lands on the recipe; Edit with changes asks.
- The screen is kept on for a recipe and not after leaving it (`dumpsys window`).
- Restore from a backup in Downloads; shared text and a shared image.
- Not looked at: the consent dialog (needs a key), a predictive back gesture, TalkBack, a PDF source on Review.
- An unsaved edit on Review survives a change of font size, bold text or language while the app is open (debug build).

Checked on 2026-12-22 (Pixel 9 emulator, debug build, 360dp width):

- Add a recipe: a typed link and pasted text are still there after Cancel and after a failed import (**Open Settings**, back, **Start over**); leaving and coming back starts empty. A shared text of 100,000 characters is shown and survives Home. Longer texts, shared or pasted, are refused with a message: at 700,000 Home crashed with `TransactionTooLargeException`. A share of 100,001 is refused, one of 100,000 is taken and survives Home.
- An ATK PDF on Review: change the title, Home, `am kill`, reopen from recents: the title and the PDF pages are back, Save works and `files/drafts` is empty.
- Font size 1.0 and 1.8: the library grid (two columns; one at 1.8), filter chips, floating labels on Edit, Add a recipe and Settings. At 1.3 the grid was looked at: two columns.

Still needs the real phone: Gemini Nano, the document scanner with a real camera, 50 MP photos, and sharing from real apps. Not tried on the emulator yet: cloud AI (it uses the real key).

## Phone checklist

Tick each on the phone. Note any failure with what you did and what you saw.

Checked on 2026-12-23 (Pixel 10 Pro XL, debug build). Lines that were only partly checked are not ticked:

- The APK installs and the app starts.
- Settings: a Gemini key saves ("A key is set") and **Test key** says "The key works." A wrong key was not tried.
- Importing with the key set: the user reports it works well enough. The consent dialog's Deny and "Use cloud AI without asking" were not checked separately.

### Install and layouts
- [x] `adb devices` shows the phone; the APK installs; the launcher label is "Parse and Parsley".
- [ ] Library at phone width: list and grid both fit, grid cards are the same height, the search, add and **⋮** icons are easy to hit, the filter chips scroll; the bottom bar (Recipes, Shopping, Settings) hides with the keyboard.
- [ ] Settings, the recipe page and Edit lay out at phone width (nothing cut off); Review and Edit show Source/Edit tabs.
- [ ] Dates shown (cooked log, "stops on") are in the phone's time zone.
- [ ] Android back-stack: library → recipe → Edit → back, back returns to the library; no blank screen.

### Share target (from a browser, Files, Drive, Chrome, another app)
- [ ] Share a **link** from a browser: the Import screen opens with the link filled in and **nothing is fetched** until you press Import link.
- [ ] Share **title + link** (e.g. from a news or recipe app): the link is picked out.
- [ ] Share plain **text**: **Paste text** opens with it filled in.
- [ ] Share a **PDF** and a **`.md`** file from Files and from Drive: both are accepted and prefill ("Shared with this app: …"); Import shared file works.
- [ ] Pick a PDF, a `.md` and an exported `.zip` with **Choose a file** (OpenDocument picker) from Files, Drive and a browser download: all are accepted (the `resolveContentProvider` owner check must not reject real providers, e.g. through package visibility returning null).
- [ ] With the app already open, share again: the existing screen is reused (`onNewIntent`) and the new item is prefilled.
- [ ] A PDF renamed `.md` is still read as a PDF (type comes from the first bytes).
- [ ] A `file://` share is refused (for example from a file manager that sends `file://`; or `adb shell am start -a android.intent.action.SEND -t text/plain --eu android.intent.extra.STREAM file:///sdcard/x.pdf com.parseandparsley.app`).
- [ ] A share of the app's **own** FileProvider file (**Share file** in the recipe's **⋮** menu, then choose Parse and Parsley as the target) is refused.
- [ ] A file **over 25 MB** is refused with a message and the app does not freeze.

### Import and review
- [ ] **pdfbox-android**: import an ATK PDF from `corpus/sources/atk/`; the draft has the same title, ingredient and step counts as desktop (French Onion White Bean Bake: 13 ingredients, 6 steps, no warnings). Ligatures (fi) and fractions (1⁄2) read correctly.
- [ ] **AndroidPdfPageRenderer**: the Review source panel and a recipe's **Original** section show the PDF pages white-backed, about 1200 px wide, at most 10 pages.
- [ ] Main images decode (BitmapFactory) on the recipe page and library cards.
- [ ] Web link import (a French Cooking Academy page) works over mobile data and Wi-Fi; a private address such as `http://192.168.1.1/` is refused.
- [ ] Pasted text and a Markdown round trip (**Share file** from a recipe, import it again) give an equal recipe.
- [ ] **System back** on Review and on Edit with unsaved edits asks before discarding (like the Back button); without edits it just leaves.
- [ ] Review warnings banner reads clearly; Save lands on the recipe.

### Camera, images and scans (step 4)

- [ ] **Take a photo** opens the ML Kit document scanner (it may download its module on first use); edges, de-skew and multiple pages work; pages land as one recipe in order.
- [ ] Scanner page files are read (they must sit under `cacheDir`; if ML Kit puts them elsewhere the import refuses, so check the path) and deleted afterwards.
- [ ] With the scanner unavailable, Take a photo falls back to the gallery picker.
- [ ] **Choose images**: the gallery picker with 1 and with several screenshots; more than 10 is refused with a message, not truncated.
- [ ] Share sheet: one image, several images (SEND_MULTIPLE), and more than 10; nothing is read until Import is pressed.
- [ ] Rotating the phone while the scanner or picker is open keeps the result.
- [ ] A 50 MP photo imports; EXIF rotation is right in the Original view and the OCR text.
- [ ] Review: low-confidence and unexplained lines are highlighted; the multi-recipe banner shows on a two-recipe magazine page; "Crop to one recipe" and "It's one recipe" both work; Save stays disabled until one is chosen.
- [ ] Set as recipe main image from the review source panel and from the Original view.
- [ ] A scanned (image-only) ATK PDF is read by OCR.
- [ ] Cloud retry on an image import asks for consent and sends the page images.
- [ ] Record OCR fixtures for the user's sample images (`corpus/sources/images/`), pull them with the adb command above, then tune `OcrMapper` joining thresholds, `LOW_CONFIDENCE_THRESHOLD` and `MultiRecipeDetector` against them.

### Shopping list (step 5)

- [ ] Install over a build that already has recipes (`adb install -r`, no uninstall): every recipe, its tags and its cooked log survive.
- [ ] **Add to shopping list** on two recipes; **View list** opens it, and **Shopping** in the bottom bar does too. Adding one again asks before adding twice.
- [ ] Tick and untick items in both views; the list and the chosen view survive a force-stop.
- [ ] Long ingredient lines wrap and amounts are never cut off, also at a large system font size.
- [ ] **Send** to Messages: headings and one item per line, ticked items left out.

### Cloud AI and Keystore vault
- [ ] Settings → paste a Gemini key → **Save key**: "A key is set"; the field clears; the key is never shown.
- [ ] **Test key** says OK (and a wrong key says it is invalid).
- [ ] Force-stop and reopen the app: the key is still set (Keystore vault survives restart).
- [ ] **Remove key**: "No key is set", and a YouTube link then says it needs a key.
- [ ] With a key: a YouTube link shows the **consent dialog** before anything is sent; Deny sends nothing; Allow once imports; "Use cloud AI without asking" shows its end date.

### Gemini Nano (needs Nano on the phone)
- [ ] Settings shows "Available on this device (Gemini Nano)".
- [ ] Nano is tried in the import chain before cloud; "Try again with on-device AI" appears on Review.
- [ ] **Phase 2 Nano eval run**: follow `nano-app/README.md`, then record the table and timings in `docs/superpowers/results/2026-12-phase2-results.md`.
