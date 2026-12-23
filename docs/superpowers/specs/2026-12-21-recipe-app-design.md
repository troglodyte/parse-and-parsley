# Recipe App — Design

Date: 2026-12-21 · Status: draft for approval

## 1. Intent

A personal recipe box, in the spirit of America's Test Kitchen's, that holds recipes from any source. The user collects recipes from ATK (exported PDFs), Food Wishes, YouTube, Saveur, French Cooking Academy and cookbooks. They want them in one place to view, tag, filter, annotate, rate, cook from and shop for.

**Importing recipes is the product.** If import isn't reliable, nothing else matters. In practice, "reliable" means two things: the source types the user actually uses come in correctly, and every import ends on a review screen where anything wrong is obvious and quick to fix before saving.

## 2. Goals

- Import a recipe from: **web link**, **PDF**, **camera photo / image / screenshot**, **pasted text**, **YouTube link**, and **Markdown file** (round-trips the app's own exports).
- For each recipe: title, image, yield, times, ingredients (with optional groups such as "For the aioli"), numbered steps, source URL/attribution, tags, notes, star rating, *cooked* (date log), *archived*.
- Browse, search and filter by tags, rating, cooked/not cooked, archived, and source.
- Export or share a recipe as Markdown (text, or a `.md` file with its image) using the Android share sheet.
- **Shopping list:** "Create shopping list" on a recipe adds its ingredients to one running list.
  - Two views of the same list: **Combined** (matching ingredients merged, amounts added when units match, shown side by side when they don't) and **By recipe**. Ticking an item off in one view ticks it in both.
  - Items grouped by store category. The category is guessed, and a manual change is remembered for that ingredient.
  - Nothing is excluded automatically (salt and oil appear too). Items can be added by hand, a recipe's items can be removed in one action, and checked items can be cleared.
  - **Send** shares the list as plain text, in the current view, via the share sheet (SMS etc.).
- Full backup/restore to a single file (all recipes and images). This is the first step toward a Windows version and toward sync.

## 3. Non-goals (for now)

- Sync between devices, accounts, multiple users.
- Logging into paywalled sites (ATK etc.) from inside the app. ATK recipes come in through the PDFs the user exports.
- Meal planning, nutrition, scaling/unit conversion. (Combining amounts on the shopping list only adds like units.)
- Windows, macOS, Linux and iOS builds. The architecture must allow them, but they're not built yet.
- Selling the AI feature. Design for it (§6.4), don't build it.
- **Handwritten recipe cards: deferred to a later effort** (user decision). In v1 a handwritten photo goes through the normal photo path, with no accuracy target. A later phase adds handwriting samples to the test set and tunes cloud-AI extraction for them.

## 4. Anti-goals: a failure even if it technically works

- Saving an import **silently wrong**, e.g. an ingredient dropped or two steps merged without the user being shown.
- Requiring a subscription or account to use the app at all.
- Embedding any API key in the app binary.
- Leaking the user's AI key off the device, except to the AI provider itself.

## 5. Constraints and facts established

- **Device:** Pixel 10 Pro XL. It supports Gemini Nano v3 through the ML Kit GenAI Prompt API, which Google still labels early access, so the app must handle it being unavailable or changing.
- **User's sources, as tested on 2026-12-21 with real samples:**

| Source | Structure found | Result |
|---|---|---|
| ATK print-to-PDF (Chrome/Skia) | Real text layer; two columns (Ingredients left, Instructions right); 1–2 pages; recipe photo embedded (488px) | **Rule parser: 5/5 correct** |
| French Cooking Academy | No schema.org Recipe data; clean headings (INGREDIENTS, Method, "For the aioli", "Bouquet garni", TIP) | Rules mostly work; sub-group headings are ambiguous |
| Food Wishes (2017 post) | No schema data; ingredients in post with group headings (one heading missing); **no written steps** | Ingredients only. Newer posts (2026) put the recipe behind a membership |
| Saveur | No standard schema.org Recipe data found | Read from page text |
| YouTube (2 samples) | Descriptions have no quantities or steps; the recipe is spoken in the video. Fetching captions is blocked for apps (tested directly and with a real browser) | Needs Gemini (§6.3) |

- **The user won't subscribe** to an AI service. Pay-as-you-go or free-tier keys are acceptable. The user won't share their key with anyone.

## 6. Approach

### 6.1 Approaches considered

| Option | Trade-off | Decision |
|---|---|---|
| A. Rules only (schema.org data, heading and layout heuristics, on-device text recognition) | Free, offline, private; **perfect on ATK PDFs**; weak on prose, ambiguous headings and video | **Base layer** |
| B. On-device AI (Gemini Nano, ML Kit GenAI) | Free, offline, private; Pixel 10 is the best-supported device; small model, input limits, early-access API | **Second layer** for messy text |
| C. Cloud AI (user's own key) | Most capable, and the only path for YouTube; needs internet; costs nothing on the free tier | **Third layer, optional**; required only for YouTube |

The user chose **A → B → C** ("layered import").

**Platform:** Kotlin + Compose Multiplatform. Android first; desktop (Windows) and iOS later share about 85–90% of the code. We rejected Flutter, which can target the same platforms but reaches the Android features import depends on (ML Kit, share sheet, Nano) only through plugins. We rejected React Native and web apps as weaker for camera, sharing and offline use. Big advantage of Kotlin: the import engine runs on the desktop JVM, so it can be tested against the sample set on a computer.

### 6.2 Import pipeline

Each source becomes a common **ImportDocument**: text blocks with positions where known, page images, candidate hero images, source URL, and the original content kept for display on the review screen. That document then passes through a chain of extractors. Each extractor returns a **RecipeDraft plus a confidence report**. The chain stops at the first result that passes validation.

```
Source adapter ──► ImportDocument ──► [Structured data] ─► [Rules] ─► [Nano] ─► [Cloud] ──► Review screen ──► Save
 (web, pdf, image,                     schema.org         layout +    on-device   user's key
  text, youtube, md)                   Recipe JSON-LD     headings
```

**Source adapters:**
- **Web link:** fetch HTML. If the page yields ingredients but **no steps**, and embeds or links a YouTube video (e.g. Food Wishes), offer to get the steps from the video through the YouTube path. The ingredients come from the page, the steps from the video, and both are merged into one draft. This uses the cloud-consent rule in §6.3. Without a key or consent, save with the warning "no steps found". Use schema.org `Recipe` JSON-LD or microdata if present. Otherwise extract the main content text with heading structure. Hero image from `og:image` or JSON-LD.
- **PDF:** extract words with coordinates (pdfium/PDFBox, or Android's `PdfRenderer` for rasterizing). Detect columns from header positions (the ATK rule: split at the x of "Instructions"; a new ingredient starts when line spacing exceeds 1.3× the minimum line step; step numbers must run in sequence). Extract embedded images as hero candidates. If there's no text layer, rasterize and treat the PDF like an image.
- **Camera / image:** The photos the user provides are **always kept and viewable** on the recipe ("Original" tab: page photos, PDF pages, screenshots). A photo can also be set as the recipe's hero image. capture with ML Kit Document Scanner (edge detection, de-skew, multiple pages into one recipe). Read text with ML Kit Text Recognition v2 (on-device; blocks and lines with bounding boxes, so the same column logic applies). The user can crop a dish photo from the page as the hero image.
- **Pasted text / shared text:** plain text, with headings inferred.
- **YouTube:** first, any recipe in the description. Then any recipe link in the description, which is followed through the Web adapter. If neither, and a cloud key is set, send the video URL to Gemini. Without a key, offer the fallback: paste a transcript (for example from the Pixel Recorder app).
- **Markdown:** parse the app's own export format exactly (the round trip must be lossless).

**Extractors:**
1. **Structured data:** map schema.org fields directly.
2. **Rules:** find sections (Ingredients / Instructions / Method / Directions / Notes / Tips and synonyms), ingredient groups (`For the …`, all-caps short lines), and numbered or paragraph steps; join wrapped lines; recognise ingredient lines (quantity, unit, name, preparation).
3. **Nano:** prompt with the extracted text and ask for strict JSON output. Split long inputs into chunks to fit the model's input limit.
4. **Cloud:** same JSON contract; can take images and YouTube URLs.

**Validation and confidence** decide whether to move to the next extractor, and drive warnings on the review screen. Checks include:
- at least one ingredient and at least one step (a Food Wishes post with ingredients but no steps passes with a warning, not a failure);
- most ingredient lines parse to quantity, unit and name;
- step numbers are continuous;
- the title isn't empty;
- **coverage:** almost all source text is either used or explicitly classed as ignored (intro, ads, comments). Source text left unexplained is flagged on the review screen. This is the main defence against the anti-goal of a silent drop.

**Review screen:** shows the parsed recipe next to the source (PDF page, photo or page text), with warnings highlighted, and lets the user edit any field inline. Also offers "Try again with on-device AI" or "Try again with cloud AI" when those are available. Nothing is saved until the user taps Save.

### 6.3 AI providers

There is one interface, `RecipeAiProvider` (extract from text, from images, from a video URL), plus a capability query (what can this provider do right now?).
- `GeminiNanoProvider`: Android only; text only.
- `UserKeyCloudProvider`: Gemini API with the user's own key, from Google AI Studio (free tier; YouTube up to 8 h/day at the time of writing). The key is stored encrypted on the device (Android Keystore). The settings screen walks the user through getting a key and testing it.
- Without a key, every non-YouTube path still works.
- **Consent (user decision):** by default the app **asks before each cloud call**, shown on the review screen, e.g. "Low confidence: 2 lines unexplained. Try with cloud AI?". YouTube links, which only work through cloud AI, show the same prompt before importing. Settings has **"Use cloud AI without asking"**. When it's on, a cloud call happens automatically whenever rules and Nano don't pass validation. The setting **expires after 30 days**: the app then asks once, at the next cloud call, "Keep using cloud AI automatically?" (Keep / Ask each time), and the answer restarts or switches off the 30 days. Every recipe records which extractor produced it.

Google prices and limits change, so the builder rechecks them before implementing.

### 6.4 Future: hosted AI (design for it, don't build it)

A `HostedProvider` would call the user's own backend (for example a Google Cloud Function) with the user's account token. The backend holds the Gemini key. Billing would be through Google Play Billing if sold in-app. The import pipeline must not change when this provider is added: it only sees `RecipeAiProvider`.

### 6.5 Data model and storage

Local SQLite through **Room (KMP)** or **SQLDelight**, the builder's choice, as long as it's multiplatform. Images are stored as files on the device. Main records:

- **Recipe:** title, sourceUrl, sourceType, attribution, yield, prep/cook/total time, description ("why this works"), heroImage, rating (0–5), notes (markdown), archived, timestamps.
- **IngredientGroup** and **Ingredient:** raw text (always kept, never thrown away), plus parsed quantity, unit, name and preparation, plus a store category.
- **Step:** order and text.
- **Tag:** many-to-many with Recipe.
- **CookedEvent:** date and an optional note. "Marked as cooked" means at least one of these exists, so the history is kept.
- **ShoppingItem:** text, quantity, unit, name, category, checked, sourceRecipeId (nullable for manual items), sortKey.
- **CategoryOverride:** ingredient name → category.
- **ImportRecord:** source and a raw snapshot kept for re-parsing later (the original PDF, image or text).

IDs are UUIDs, and every record has `updatedAt`, so sync can be added later.

### 6.6 Markdown format

Front matter with title, source, tags, rating, yield, times and cooked dates. Then `## Ingredients` (with `### Group` subheadings), `## Instructions` (a numbered list) and `## Notes`. The image is a relative link when exported as a file plus image (zip or folder), or omitted when sharing text only. Importing this format must reproduce the recipe exactly (tested by round trip).

### 6.7 Screens

Library (grid or list, search, filter chips), Recipe detail (image, meta, ingredients, steps, notes, rating, cooked log, **Original** view of the source photos, PDF pages or text, actions: Create shopping list / Share / Archive / Edit), Import (choose source → progress → review), Shopping list (Combined | By recipe toggle, categories, Send), Settings (AI key setup, Nano status, backup/restore, default categories).

## 7. Build order (proposed)

1. **Import test set and engine on the JVM.** Put the user's samples, plus printed cookbook-page photos still to come, into a test corpus with hand-checked expected output. Build the rule extractors and the scoring harness. Measure Gemini (cloud) on YouTube and the messy web pages.
2. **Test app on the Pixel** to measure Gemini Nano on the same set. This decides how much work Nano gets.
3. Core app: data model, library, recipe detail, review screen, Markdown export and import.
4. Camera and document-scanner import.
5. Shopping list.
6. Backup and restore. Then desktop (Windows) build later.

## 8. Calls made during review (designer's calls, user may override)

- **Distribution:** sideloaded APK for v1, for personal use only. Nano's early-access status is acceptable for that. Play Store release, signing and billing come later (§6.4).
- **Test corpus expected output:** the builder drafts the expected output for each sample. The user verifies each one against its source on a side-by-side check page. A sample only counts toward the reliability score once the user has verified it.
- **Backup format:** a versioned zip (`manifest.json` with a schema version, recipe JSON, and images). Restore **merges** by UUID, and the newer `updatedAt` wins. This is also the interchange format for the future Windows build and for sync.

## 9. Left to the builder

- Room vs SQLDelight; PDF library choice per platform; HTML main-content extraction approach.
- Exact confidence thresholds, which phase 1 will tune against the test set.
- Ingredient-line parser implementation (rules first; an existing ingredient-parsing library may be adapted).
- Visual design. Material 3 defaults are fine to start.
