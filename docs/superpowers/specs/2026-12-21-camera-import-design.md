# Camera, screenshot and scanned-page import — design

Spec §7 step 4 of [the recipe app design](2026-12-21-recipe-app-design.md). Agreed in brainstorming on 2026-12-21.

## Intent

The user wants to turn printed and on-screen recipes into reviewable drafts. The review screen is the same one already used for PDFs and links. There are three kinds of input:

- **Screenshots** of recipes in apps, on social media, or on sites that block copying. These are already on the phone, so they arrive through the share sheet or a gallery picker, not the camera.
- **Magazine pages**, which are often multi-column, with photos and ads mixed in.
- **Cookbook pages**, where a recipe sometimes continues onto a second page. Several photos then become one recipe.

Import reliability is still the user's top priority. The anti-goal from the main spec applies here too: nothing may be dropped silently, and nothing may be merged in wrongly without a flag.

## Goals

- Import from the camera through the ML Kit Document Scanner, which handles edge detection, de-skew and multiple pages.
- Import from images: through the gallery picker, through the share sheet (`image/*`), and by choosing more than one image for one recipe.
- Read text on the device with ML Kit Text Recognition v2. Map its output to the existing `ImportDocument`, which holds `Page`s of `Word`s with boxes, so the existing extractor chain runs unchanged (structured data, rules, Nano, cloud).
- Handle scanned PDFs. These are PDFs with no text layer, which `ExtractorChain` currently stops with `NeedsOcr`. Rasterize their pages, which `PdfPageRenderer` already does, and run them through the same OCR path. This replaces the "Camera import comes in step 4" message.
- Keep every imported image as an original. Images show in the recipe's Original view and beside the draft on the review screen. The `ImportSnapshot.files` mechanism already does this for PDF pages.
- Detect when a page probably has more than one recipe. Before save, the review screen shows a warning with two actions:
  - **Crop to one recipe:** go back to the crop step with the same images, then import again.
  - **It's one recipe:** keep everything as one recipe. Each detected ingredient section becomes a named ingredient group, for example "For the cake" and "For the frosting".
- Let the user crop part of an imported page and set it as the recipe's hero image. The main spec asks for this. It is the last phase, and it can be dropped if it runs long.
- Keep "Try again with cloud AI" working for images. It sends the images themselves to Gemini; `GeminiCloudProvider.fromImages` already supports this. It follows the existing consent and key rules (main spec §6.3).

## Non-goals

- Handwriting. A handwritten card falls through to the existing "fill it in by hand, source alongside" path.
- Splitting a page into several recipes. Each import produces one recipe.
- Tap-to-pick recipe regions on a photo. This could come later, once real magazine pages have been tried.
- OCR on the desktop (Windows). The desktop build shows image import as unavailable. A desktop OCR engine is a separate later decision.
- Cloud-first reading of images.

## Anti-goals

- Ingredients or steps from a second recipe on the page silently ending up in the saved recipe.
- An OCR result that looks confident but is wrong, with no warning. Low OCR confidence and unexplained text must show on the review screen.
- Any image leaving the device without the user's consent.

## Constraints

- ML Kit runs on Android only. The OCR engine goes behind a seam, as `PdfReader` does: an `ImageTextReader` interface in `app-core`, with the Android implementation in the Android source set. The desktop gets a stub that reports "not available".
- Testing on the computer: the import engine must stay testable on the JVM. On the phone, record the Text Recognition output (blocks, lines, elements, boxes) for real sample photos as JSON fixtures in the corpus, next to the photos. The JVM tests feed those fixtures through the mapping and the chain. We have no sample photos yet. The user supplies them (screenshots, magazine pages, cookbook pages), and the phone run that records fixtures goes on the phone checklist.
- Image input is untrusted. Use the existing `ImageHeader` pixel and frame caps before decoding. Downscale large photos before OCR and storage, to the same bounds that `PdfPageRenderer` uses. Accept only JPEG, PNG and WebP. Treat HEIC as optional, depending on what Android decodes.
- Versions: Compose MP 1.10.3 and navigation 2.9.2 stay pinned. Add ML Kit dependencies (`play-services-mlkit-document-scanner`, `text-recognition` v2 bundled) only where they work with compileSdk 36.
- The Document Scanner depends on Google Play services and might be missing. In that case the camera button falls back to the gallery picker.

## Approaches considered

| | Approach | Trade-off | Outcome |
|---|---|---|---|
| A | On-device ML Kit OCR → `ImportDocument` → existing chain, with cloud image retry as a fallback | Free, offline, private; reuses the column rules, Nano, coverage and review. May read complex magazine layouts worse than cloud. | **Chosen** |
| B | Send images to cloud Gemini first | Probably best on messy layouts, but costs money on every import, needs consent each time, and needs a network. Goes against the rules-first, cloud-optional decision. | Rejected |
| C | Cross-platform OCR (Tesseract) | Runs on desktop and in JVM tests. Reads phone photos noticeably worse, has no scanner or de-skew, and makes the APK bigger. Fixture recording gives A its JVM tests anyway. | Rejected |

## How it works

1. **Source.** Add `ImportSource.Images(images: List<ImageBytes>)`, ordered as pages. The scanner, the picker and the share sheet all produce this. A scanned PDF goes through the same path internally: `PdfBytes` reports needs-OCR, its rendered pages are OCR'd, and the snapshot keeps the PDF plus the page images.
2. **OCR.** `ImageTextReader.read(image) -> OcrPage` returns words with boxes in image pixels plus per-line confidence. A common mapper turns `OcrPage`s into `ImportDocument(kind = IMAGE, pages = …)`, so the rules extractor's column and line-spacing logic applies. Multiple images become multiple pages, in order.
3. **Chain.** This is unchanged. `needsOcr` stays false for OCR'd documents. If OCR finds almost no text, the result is the existing "fill in by hand" path, with the images alongside.
4. **Multi-recipe detection.** A pure function over the document and the draft: two or more Ingredients-type section headings, or two or more separate ingredient runs, each under its own title-sized line. A hit adds a blocking warning to the review state with the two actions above. "It's one recipe" re-runs grouping so that each section becomes an `IngredientGroup` named after its heading, then clears the warning.
5. **OCR confidence.** Low-confidence lines are passed to the review screen's warnings, in the same way `unexplained` text is.
6. **Originals.** The images (downscaled) go into `ImportSnapshot.files` as `page-1.jpg`, `page-2.jpg` and so on. The Original view already shows the snapshot files.
7. **Hero crop (last phase).** In the Original view, or on the review screen: pick a page, drag a rectangle, then Set as hero image. The crop is saved through `ImageStore`.

## Decisions made with the user

- On-device OCR first, cloud as a per-import fallback (approach A).
- Inputs: screenshots, magazine pages and cookbook pages. Handwriting is deferred.
- One recipe per import. Detect and warn about multiple recipes, offering "Crop to one recipe" or "It's one recipe (combine the lists)".

## Left to the builder

- Exact detection heuristics and thresholds, which are tuned against the fixtures.
- The crop UI for screenshots, which have no scanner crop step.
- The fixture JSON format and the small Android tool or debug screen that records it.
- How the OCR confidence threshold is chosen.

## Designer's calls after review (the user may override)

1. **Detection is a post-pass, for every source kind.** It is a pure function in `app-core` over the `ImportDocument` and the draft, run after the chain. It applies to PDFs and links as well as images. The chain itself is unchanged. `RecipeDraft.ingredientGroups` already exists. "It's one recipe" keeps the draft and makes sure each detected section is its own group named after its heading. When the extractor has already grouped the sections, it only clears the warning.
2. **One simple crop screen, built in the core phases.** It is a rectangle drag over one image and serves two uses: "Crop to one recipe" for gallery and share-sheet images, and the hero crop. Scanner images go back through the same screen. Re-launching the scanner would mean capturing again. Hero crop therefore stops being droppable, because it costs little once this screen exists.
3. **Scanned PDFs are OCR'd by the caller.** When the chain returns `NeedsOcr` for `PdfBytes`, `ImportService` renders the pages with `PdfPageRenderer`, OCRs them, and re-runs the chain on the resulting document. The snapshot stays `kind = PDF`, with the PDF and the page PNGs it already stores, so no new file names are needed. Image imports use `kind = IMAGE` and `page-N.jpg`.
4. **OCR confidence travels beside the document, not inside it.** `Word` is unchanged. The reader returns low-confidence lines with the `OcrPage`. A new `Warning.LOW_OCR_CONFIDENCE` carries those lines to the review screen, which highlights them in the same way it highlights `unexplained` text.
5. **The cloud retry sends the stored (downscaled) images.** The consent dialog wording is checked and updated so it says that images will be sent.
6. **Scanner availability.** minSdk stays 26. The camera button checks Google Play services and the scanner module, and falls back to the gallery picker. The only test target is the Pixel. De-Googled phones are not.
7. **Synthetic fixtures first.** The mapper and the detection are built against hand-made `OcrPage` JSON. Threshold tuning on real photos follows once the user's sample photos are recorded on the phone. That tuning is a follow-up in the phone checklist, not a gate for this plan.

## Needed from the user

Sample images: a few screenshots, magazine pages (including at least one page with two recipes) and cookbook pages (including one recipe that spans two pages). They go in `corpus/sources/images/`. The phone run records their OCR fixtures.
