# Step 4: Camera, screenshot and scanned-page import (plan)

**Goal:** spec §7 step 4. The design is `docs/superpowers/specs/2026-12-21-camera-import-design.md` (approved 2026-12-21). It covers intent, non-goals, anti-goals and the designer's calls 1–7. Read it first. This plan only orders the work.

**Process rules:** work in the worktree `.claude/worktrees/camera-import` on branch `feat/camera-import`. Before each new class family, run the `design-patterns` and `module-boundaries` skills (CLAUDE.md). Use TDD for the non-UI phases. Each phase ends green, with the real exit code of `./gradlew check`, and with a commit. Co-author trailers name the model that actually wrote the code. Check current ML Kit versions before C4; don't trust memory. Compose MP 1.10.3 and navigation 2.9.2 stay pinned, and compileSdk stays 36. Ask before any push.

## Shape

```
app-core  commonMain: OcrPage/OcrLine model, ImageTextReader seam, OcrMapper (OcrPage→ImportDocument),
          ImportSource.Images, ImportService image + scanned-PDF paths, MultiRecipeDetector, image downscale
app       commonMain: crop screen, review warnings (multi-recipe, low-OCR), Original view for IMAGE, import entry points
          androidMain: MlKitTextReader, DocumentScanner launcher, gallery picker, image/* share target
          desktopMain: stub reader ("not available on desktop")
import-core  Warning.LOW_OCR_CONFIDENCE only
corpus    images/ (user's photos, later) + ocr fixtures (JSON), synthetic first
```

## Phases

A `/clear` between phases is fine: this file, the design and the code are the whole context.

### C1. OCR model, mapper, fixtures (`app-core`, `import-core`)
1. [x] `OcrPage(width, height, lines: List<OcrLine>)` and `OcrLine(text, box, confidence, elements: List<OcrElement(text, box)>)`, all serializable. This is also the fixture JSON format.
2. [x] `fun interface ImageTextReader { suspend fun read(image: ByteArray): OcrPage? }`. A null result means the reader is unavailable.
3. [x] `OcrMapper`: a list of `OcrPage`s becomes `ImportDocument(kind = IMAGE, pages = elements as Word, plainText = lines joined in reading order, needsOcr = false)`. It also returns the list of low-confidence lines.
4. [x] `Warning.LOW_OCR_CONFIDENCE` in `import-core`.
5. [x] Synthetic fixtures in `corpus/ocr/`: a two-column magazine page, a two-page cookbook recipe, a screenshot, and a page with two recipes. Write them by hand from existing ATK and web text, with plausible boxes. Tests: mapper plus `ExtractorChain` on each fixture produce the expected draft. The two-page fixture yields one recipe.

### C2. Image import service + multi-recipe detection (`app-core`)
0. [x] Wrapped-line fix (found in C1): `OcrMapper` joins a wrapped line to the one above by geometry (same column, previous line reaches the column edge, step ≤1.3× the tightest line step, and the line doesn't start a step, bullet, quantity ingredient or heading). Fixture `single-column-wrapped.json`.
1. [x] `ImportSource.Images(pages: List<ByteArray>)`. In `ImportService`: run each page through the `ImageHeader` caps and accept only JPEG, PNG and WebP. Downscale through an `ImageScaler` seam to the `PdfPageRenderer` bounds. OCR every page, map, and run the chain. The snapshot is `kind = IMAGE`, with files `page-N.jpg`. If OCR finds almost no text, use the existing hand-entry path with the images alongside.
2. [x] Scanned PDF (design call 3): when `PdfBytes` returns `NeedsOcr`, render the pages, OCR them, and re-run. The snapshot stays as it is for PDFs. If no reader is available, keep the current failure, but reword the message.
3. [x] Cloud retry for IMAGE sends the downscaled pages through `fromImages`, under the existing consent rules.
4. [x] `MultiRecipeDetector(doc, draft) -> MultiRecipe?` (design call 1). It looks for two or more Ingredients-type headings, or separate ingredient runs each under a title-sized line. It runs for every source kind. `combine(draft, hit)` returns the draft with one named group per detected section. Tests use the C1 fixtures and must cover both cases: a two-recipe page is detected, and a cake-plus-frosting page is detected and combines into 2 groups. Also check for false positives across the existing corpus. The detector must fire on no current ATK or web sample unless that sample really has two recipes.

### C3. Review, crop and Original UI (`app` commonMain, desktop harness)
1. [x] Review state: a blocking multi-recipe warning with **Crop to one recipe** and **It's one recipe**. Save is disabled until one is chosen. Low-confidence lines are highlighted the same way `unexplained` text is.
2. [x] Crop screen (design call 2): one image at a time, a draggable rectangle, then Done or Cancel. It returns the cropped bytes. It is used by "Crop to one recipe", which replaces that page and re-imports, and by **Set as hero image** in the Original view and on the review screen.
3. [x] Original view and review source panel show IMAGE pages, as they already do for PDF pages.
4. [x] Import screen: add **Camera** and **Images** entries. The desktop shows them as disabled, with "Not available on desktop". The desktop stub reader returns null.
5. [x] State-holder tests on the JVM, and screenshots of the review warning, the crop screen and the Original view through the desktop renderer under Xvfb (`SKIKO_RENDER_API=SOFTWARE_FAST`).

### C4. Android wiring (`app` androidMain, `androidApp`)
1. [x] Look up the current versions of `play-services-mlkit-document-scanner` and `com.google.mlkit:text-recognition` (bundled v2). Make sure they build with compileSdk 36 and minSdk 26.
2. [x] `MlKitTextReader`: `InputImage` → `Text` → `OcrPage`. Use line confidence where the API provides it; otherwise treat it as 1.0 and note that.
3. [x] Camera: the `GmsDocumentScanner` launcher with JPEG pages, the page limit set to `PdfPageRenderer.MAX_PAGES`, and gallery import inside the scanner turned on. If Play services or the module is missing, fall back to the gallery picker.
4. [x] Gallery: `PickMultipleVisualMedia`, images only. Share target: add `image/*` (`SEND` and `SEND_MULTIPLE`), going through the existing content-provider owner check.
5. [x] An Android image scaler, reusing the `inSampleSize` path in `ImageDecode.android.kt`.
6. [x] A debug-only **Record OCR fixture** action that writes the `OcrPage` JSON for the current import to app storage, so `adb pull` can fetch it.
7. [x] `./gradlew check` plus `:androidApp:assembleDebug` pass.

### C5. Verify and hand off
1. [x] Review the whole branch with the `getASecondOpinion` skill and fix what's real.
2. [x] `app/README.md` phone checklist, new items: the scanner flow, the multi-page cookbook, the gallery and share sheet with `image/*`, a scanned ATK PDF, the fallback with no scanner, recording fixtures for the user's sample images in `corpus/sources/images/`, and then tuning the detector and confidence thresholds on them.
3. [x] Update this Status section and the `next-step` memory. Merge with fast-forward to local main. Ask before pushing.

## Status

- 2026-12-21: design approved, plan written. Next: C1.
- 2026-12-21: C1 done (`./gradlew check` exit 0). Model + `ImageTextReader` + `OcrMapper` in `app-core/.../core/ocr`, `Warning.LOW_OCR_CONFIDENCE`, 4 fixtures in `corpus/ocr/`. Known: the text rules treat each OCR line as an item, so wrapped step lines split into separate steps (fixtures use unwrapped steps); the two-recipe page merges both recipes' ingredients into one draft. Both for C2. Next: C2.
- 2026-12-21: C2 done (`./gradlew check` exit 0). Wrapped-line join in `OcrMapper`; `ImportSource.Images`, `ImageScaler` seam + `JavaImageScaler`, scanned-PDF OCR, cloud image retry, `MultiRecipeDetector` (post-pass; `Extracted.multiRecipe`, `Extracted.lowConfidenceLines`). Detector skips the ingredient-run signal for PDFs (two-column rows interleave). Next: C3.
- 2026-12-21: C3 done (`./gradlew check` exit 0). `ImageCropper` + `CropRect` seam in app-core (`JavaImageCropper` on JVM), `RecipeRepository.setHeroImage`, `CropState`/`CropScreen` in `app/.../crop`, review multi-recipe banner (Save blocked; `acceptAsOneRecipe`, `cropPage` re-imports), "Set as hero image" in review source panel and Original view, `DocumentScanner`/`ImagePicker` seams on `AppGraph` (null on desktop = disabled entries). Android graph passes none yet, so Camera/Images are disabled and crop buttons are hidden there until C4. Screenshots come from `CameraImportUiTest` when `SCREENSHOT_DIR` is set. Next: C4.
- 2026-12-21: C4 done (`./gradlew check` and `:androidApp:assembleDebug` exit 0). `text-recognition` 16.0.1 (bundled Latin v2; `Text.Line.confidence` exists, 1.0 if out of range) and `play-services-mlkit-document-scanner` 16.0.0; both build on compileSdk 36. In `app/androidMain`: `MlKitTextReader`, `AndroidDocumentScanner` (falls back to the gallery when `getStartScanIntent` fails), `AndroidImagePicker`, `AndroidImageScaler` (EXIF rotation applied), `AndroidImageCropper`, `OcrFixtureRecorder` (debuggable builds, Library debug button), shared `launchForResult`. Share target `image/*` for SEND and SEND_MULTIPLE through `readPicked`; single images are sniffed (`ShareIntake.Kind.IMAGE`). `setHeroImage` deletes a stale `hero.<other ext>`. Nothing device-side verified: all of it goes to C5's phone checklist. Next: C5.
- 2026-12-21: C5 item 1 done: review run and its findings fixed (`fix(import):`). OCR text is now the snapshot text, so low-confidence and unexplained lines highlight; page sources return `PickResult` (pages or a refusal) via `PageIntake`, so too many, unreadable or oversized (60 MB total) pages are refused with a message, never dropped; `ActivityResults` registers launchers with fixed keys in `MainActivity.onCreate` and the manifest handles rotation without recreating the activity (a request pending across a real recreation or process death is dropped, without a crash); "It's one recipe" combines from the edited form, retry re-asks, detector matches whole lines; the image path accepts up to 120 MP (decoders subsample); scanner pages are read only from `cacheDir` and deleted. Next: C5 items 2 and 3.
- 2026-12-21: C5 done. Phone checklist section "Camera, images and scans (step 4)" added to `app/README.md`. Step 4 complete on the computer and merged to local main; device checks pending with the rest of the phone checklist.
