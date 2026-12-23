# Import Engine (Phase 1) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A tested, platform-independent recipe import engine that turns PDFs, web pages, plain text and YouTube links into a `RecipeDraft` plus a `ConfidenceReport`. It ships with a scoring harness that measures accuracy on the user's real samples.

**Architecture:** A Kotlin Multiplatform module, `import-core` (JVM target now; the Android target is added in a later plan). Source readers turn input into an `ImportDocument`. An `ExtractorChain` runs structured-data, rule and AI extractors in order, and a `Validator` scores each result. Platform-specific readers (PDFBox, Jsoup) live in `jvmMain`, behind interfaces in `commonMain`. A separate `import-eval` JVM app runs the chain over `corpus/` and prints scores.

**Tech Stack:** Kotlin (latest stable ≥ 2.2) Multiplatform, Gradle Kotlin DSL with version catalog, JDK 21 toolchain, kotlinx.serialization (JSON), Ktor client 3.x (+ MockEngine for tests), Apache PDFBox 3.x (jvmMain), Jsoup (jvmMain), kotlin.test + JUnit 5.

**Spec:** `docs/superpowers/specs/2026-12-21-recipe-app-design.md` (§6.2 pipeline, §6.3 AI providers, §7 step 1). Rule prior art: `docs/superpowers/spike/parse_atk.py` (Python spike that got 5/5 ATK PDFs right).

## Global Constraints

- Base package `com.recipeapp` (placeholder name; will be renamed later, so nothing outside Gradle config may hard-code "recipeapp" in strings).
- `commonMain` must not import any `java.*`, PDFBox, Jsoup or Android type.
- Never embed an API key. Gemini key is read from env `GEMINI_API_KEY` by the eval harness only; library code receives it as a constructor parameter.
- Every ingredient keeps its original `raw` text; parsed fields are optional additions (spec §6.5).
- An extractor must never return a draft that silently drops source text: unexplained text goes into `ConfidenceReport.unexplained` (spec §4).
- Recipe without steps is a **warning** (`NO_STEPS`), not a failure (spec §6.2).
- Corpus sources (`corpus/sources/`) are copyrighted third-party content: gitignored, never committed. Expected outputs (`corpus/expected/`) are committed. Tests that need sources fail loudly (not skip) when sources are missing, with the message `corpus sources missing: see corpus/README.md`.
- Gemini: REST `generateContent`, API key in header `x-goog-api-key`, `responseMimeType: application/json` with a `responseSchema`; model id is a constructor parameter. Look up the current cheapest Flash/Flash-Lite id at https://ai.google.dev/gemini-api/docs/models and put it in `import-eval` config as the default.

## Review Focus

1. **Scanned PDF with no text layer** → reader returns a document with `pages[].words` empty and `needsOcr = true`; chain returns `ImportFailure.NeedsOcr`, not an empty recipe. (Test in Task 3.)
2. **Fraction formats**: `1 1/2`, `1½`, `1⁄2` (fraction slash U+2044), `⅛ teaspoon plus ½ teaspoon`, ranges `3-4` / `3 to 5` → correct quantity or range, raw kept. (Test in Task 2.)
3. **JSON-LD variants**: `@graph` wrapper, `@type` as array, `recipeInstructions` as string / `HowToStep[]` / `HowToSection[]`. (Test in Task 5.)
4. **Gemini failures**: HTTP 429, 400 on bad key, non-JSON body, JSON missing `steps` → typed `AiResult.Failure(kind)`, never an exception or an empty draft. (Test in Task 8.)
5. **Non-recipe page** (article with no ingredient-shaped lines) → `RuleTextExtractor` returns null, chain ends in `ImportFailure.NotARecipe`. (Test in Task 6.)

---

## File Structure

```
settings.gradle.kts, build.gradle.kts, gradle/libs.versions.toml, gradlew*, .gitignore
import-core/build.gradle.kts
import-core/src/commonMain/kotlin/com/recipeapp/importer/
  model/RecipeDraft.kt          RecipeDraft, IngredientGroup, Ingredient, Quantity, Provenance
  model/ImportDocument.kt       ImportDocument, Page, Word, TextLine, ImageRef, SourceKind
  model/Results.kt              ConfidenceReport, Warning, ImportResult, ImportFailure
  ingredient/IngredientLineParser.kt
  extract/Extractor.kt          interface Extractor
  extract/StructuredDataExtractor.kt
  extract/LayoutRuleExtractor.kt   (two-column positioned text: ATK)
  extract/RuleTextExtractor.kt     (headings in flowing text: web/plain/YouTube description)
  extract/Validator.kt
  extract/ExtractorChain.kt
  ai/RecipeAiProvider.kt        interface + AiResult + AiCapabilities
  ai/RecipeJsonContract.kt      prompt text, JSON schema, DTO ↔ RecipeDraft mapping
  ai/GeminiCloudProvider.kt
  source/YouTubeSource.kt       metadata → ImportDocument + video-URL path
import-core/src/jvmMain/kotlin/com/recipeapp/importer/
  pdf/PdfBoxReader.kt
  web/JsoupHtmlReader.kt
import-core/src/{commonTest,jvmTest}/kotlin/...   (tests per task)
import-eval/build.gradle.kts, import-eval/src/main/kotlin/com/recipeapp/eval/{Main.kt,Scorer.kt,CheckPage.kt}
corpus/README.md, corpus/manifest.json, corpus/expected/*.json, corpus/sources/** (gitignored)
```

---

### Task 1: Project scaffold and core model

**Files:**
- Create: `settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml`, `.gitignore`, `import-core/build.gradle.kts`, `model/RecipeDraft.kt`, `model/ImportDocument.kt`, `model/Results.kt`, `corpus/README.md`
- Test: `import-core/src/commonTest/kotlin/com/recipeapp/importer/model/RecipeDraftJsonTest.kt`

**Interfaces:**
- Produces (all `@Serializable` data classes):
  - `RecipeDraft(title: String, yield: String?, totalTime: String?, description: String?, ingredientGroups: List<IngredientGroup>, steps: List<String>, notes: List<String>, sourceUrl: String?, heroImage: ImageRef?, provenance: Provenance)`
  - `IngredientGroup(name: String?, items: List<Ingredient>)`
  - `Ingredient(raw: String, quantity: Quantity?, unit: String?, name: String?, preparation: String?)`
  - `Quantity(min: Double, max: Double?)`: `max` non-null only for ranges
  - `enum class Provenance { STRUCTURED_DATA, LAYOUT_RULES, TEXT_RULES, ON_DEVICE_AI, CLOUD_AI }`
  - `ImportDocument(kind: SourceKind, sourceUrl: String?, title: String?, pages: List<Page>, plainText: String?, images: List<ImageRef>, structuredData: List<String>, needsOcr: Boolean)`. `structuredData` holds raw JSON-LD blocks.
  - `Page(index: Int, width: Double, height: Double, words: List<Word>)`, `Word(text: String, x: Double, x2: Double, y: Double, y2: Double)`
  - `ImageRef(id: String, mimeType: String, bytes: ByteArray?, url: String?)`
  - `enum class SourceKind { PDF, WEB, TEXT, IMAGE, YOUTUBE, MARKDOWN }`
  - `ConfidenceReport(passed: Boolean, warnings: List<Warning>, unexplained: List<String>, parsedIngredientRatio: Double)`
  - `enum class Warning { NO_STEPS, LOW_PARSE_RATIO, UNEXPLAINED_TEXT, STEP_NUMBER_GAP, NO_TITLE }`
  - `sealed interface ImportResult { data class Success(draft: RecipeDraft, report: ConfidenceReport, attempts: List<Provenance>); data class Failure(reason: ImportFailure, attempts: List<Provenance>) }`
  - `enum class ImportFailure { NeedsOcr, NotARecipe, NeedsCloudConsent, NoExtractorPassed }`

- [ ] **Step 1: Bootstrap Gradle wrapper.** No global Gradle is installed: download the latest stable Gradle binary zip into the session scratch directory, unzip, run `<unzipped>/bin/gradle wrapper` in the repo root, then delete nothing from the repo except the scratch copy.
- [ ] **Step 2: Write build files.** Root `settings.gradle.kts` includes `:import-core` and `:import-eval` (eval module created in Task 9; include it then). `import-core` applies `kotlin("multiplatform")` and `kotlin("plugin.serialization")` with `jvm()` target, `jvmToolchain(21)`, JUnit Platform for `jvmTest`. `.gitignore`: `.gradle/`, `build/`, `local.properties`, `.idea/`, `corpus/sources/`, `*.apk`.
- [ ] **Step 3: Write failing test** `RecipeDraftJsonTest.roundTripsThroughJson`: build a `RecipeDraft` with one group (`"For the aioli"`), one ingredient with `Quantity(3.0, 4.0)`, two steps; encode with `Json` and decode; `assertEquals(original, decoded)`.
- [ ] **Step 4: Run** `./gradlew :import-core:jvmTest`. Expected: FAIL (types not defined).
- [ ] **Step 5: Create the model files** with exactly the types above. `ImageRef` needs a manual `equals/hashCode` using `bytes.contentEquals`.
- [ ] **Step 6: Run** `./gradlew :import-core:jvmTest`. Expected: PASS.
- [ ] **Step 7: Write `corpus/README.md`** (where each source came from: the 5 ATK PDFs exported by the user; the web/YouTube URLs from the spec §5 table; how to re-fetch them into `corpus/sources/`).
- [ ] **Step 8: Commit** `git add -A && git commit -m "feat(import-core): scaffold KMP module and recipe model"`

---

### Task 2: Ingredient line parser

**Files:**
- Create: `ingredient/IngredientLineParser.kt`
- Test: `commonTest/.../ingredient/IngredientLineParserTest.kt`

**Interfaces:**
- Produces: `object IngredientLineParser { fun parse(raw: String): Ingredient; fun looksLikeIngredient(line: String): Boolean }`

- [ ] **Step 1: Write failing tests** (one `@Test` each, assert `quantity`, `unit`, `name`, `preparation`, and that `raw` is unchanged):

| raw | quantity | unit | name | preparation |
|---|---|---|---|---|
| `1 tablespoon extra-virgin olive oil` | 1.0 | tablespoon | extra-virgin olive oil | null |
| `1 1/2 cups canned crushed tomatoes` | 1.5 | cup | canned crushed tomatoes | null |
| `1½ pounds sweet potatoes, scrubbed and cut into ½-inch dice` | 1.5 | pound | sweet potatoes | scrubbed and cut into ½-inch dice |
| `1⁄2 cup heavy cream` (U+2044) | 0.5 | cup | heavy cream | null |
| `2 (15-ounce) cans cannellini beans, rinsed` | 2.0 | can | cannellini beans | rinsed (note `15-ounce` kept in name or a size field; assert name contains `cannellini beans`) |
| `3-4 roasted beets, cut into wedges (optional)` | 3.0..4.0 | null | roasted beets | cut into wedges (optional) |
| `⅛ teaspoon plus ½ teaspoon table salt, divided` | 0.625 | teaspoon | table salt | divided |
| `pinch cayenne` | null | pinch | cayenne | null |
| `Salt and pepper to season` | null | null | Salt and pepper to season | null |
| `1 lb (500 g) skinless wild salmon fillets` | 1.0 | pound | skinless wild salmon fillets | null |

  `looksLikeIngredient`: true for every row above except `Salt and pepper to season`; false for `Melt butter in a wide pot on a low flame until it foams up.` and `Why This Recipe Works`.
- [ ] **Step 2: Run** `./gradlew :import-core:jvmTest --tests '*IngredientLineParserTest*'`. Expected: FAIL.
- [ ] **Step 3: Implement.** Normalise unicode vulgar fractions and `⁄` first; units are a table of canonical singular names with plural/abbrev aliases (tsp, tbsp, lb, oz, g, ml, cup, can, clove, slice, bunch, pinch, sprig, ear, stick, ounce, pound, quart, pint). `plus` between two quantities with the same unit sums them. Preparation = text after the first top-level comma. Parenthesised metric equivalents directly after the unit are dropped from `name`.
- [ ] **Step 4: Run** the tests. Expected: PASS.
- [ ] **Step 5: Commit** `feat(import-core): ingredient line parser`

---

### Task 3: PDF reader (JVM)

**Files:**
- Create: `jvmMain/.../pdf/PdfBoxReader.kt`
- Test: `jvmTest/.../pdf/PdfBoxReaderTest.kt`, fixture `jvmTest/resources/blank-scan.pdf` (generate in the test setup with PDFBox: one page containing only an image, no text)

**Interfaces:**
- Produces: `class PdfBoxReader { fun read(bytes: ByteArray): ImportDocument }` (`kind = PDF`, words with coordinates in PDF points, top-left origin, `y` per page, not cumulative; embedded raster images as `ImageRef(mimeType="image/png" or "image/jpeg")`).
- Consumes: model from Task 1. Test helper `corpusFile(path: String): ByteArray` in `jvmTest/.../CorpusFiles.kt` that throws `IllegalStateException("corpus sources missing: see corpus/README.md")` when absent (all later JVM tests reuse it).

- [ ] **Step 1: Write failing tests:**
  - `readsAtkWordsWithPositions`: `Sausage_and_White_Bean_Soup_1.pdf` → 1 page; contains a word `Ingredients` and a word `Instructions` with equal `y` (±3) and `Instructions.x > Ingredients.x + 150`.
  - `extractsEmbeddedPhoto`: same file → `images.size == 1`, decoded image width 488.
  - `twoPagePdfKeepsPageIndex`: `French_Onion_White_Bean_Bake.pdf` → 2 pages, both with words.
  - `scannedPdfNeedsOcr` (Review Focus 1): blank-scan fixture → `needsOcr == true`, all `words` empty.
- [ ] **Step 2: Run.** Expected: FAIL.
- [ ] **Step 3: Implement** using a `PDFTextStripper` subclass overriding `writeString(text, positions)` to collect words (split on spaces using `TextPosition` x/width); images via `PDPage.resources.xObjectNames` → `PDImageXObject`. `needsOcr = pages.all { it.words.isEmpty() }`.
- [ ] **Step 4: Run.** Expected: PASS.
- [ ] **Step 5: Commit** `feat(import-core): PDFBox reader with word positions and images`

---

### Task 4: Layout rule extractor + ATK expected outputs

**Files:**
- Create: `extract/Extractor.kt`, `extract/LayoutRuleExtractor.kt`, `corpus/manifest.json`, `corpus/expected/atk-*.json` (5 files)
- Test: `jvmTest/.../extract/LayoutRuleExtractorAtkTest.kt`

**Interfaces:**
- Produces: `fun interface Extractor { fun extract(doc: ImportDocument): RecipeDraft? }` (null = "not my kind of input"). `class LayoutRuleExtractor : Extractor`.
- `corpus/manifest.json`: `[{"id": "atk-sausage-white-bean-soup", "source": "sources/atk/Sausage_and_White_Bean_Soup_1.pdf", "kind": "PDF", "expected": "expected/atk-sausage-white-bean-soup.json", "verifiedByUser": false}, ...]`. The expected file is a serialized `RecipeDraft`; scoring compares `title`, `yield`, `totalTime`, ingredient `raw` strings per group, and `steps` (whitespace-normalised).

- [ ] **Step 1: Write the 5 expected files** by hand from the PDFs (open each PDF and transcribe; do **not** generate them from the extractor). Join wrapped lines with a single space; keep source typography (`¼`, `‐`). Known source artifacts are kept verbatim (`fromcobs`, `paper towel– lined`). `verifiedByUser: false` for all.
- [ ] **Step 2: Write failing test** `@ParameterizedTest` over the manifest's PDF entries: `PdfBoxReader().read(...)` → `LayoutRuleExtractor().extract(doc)` equals expected on the compared fields. Plus `returnsNullWithoutColumns`: a doc with a single text column and no `Instructions` header → null.
- [ ] **Step 3: Run.** Expected: FAIL.
- [ ] **Step 4: Implement**, porting the spike's rules (they are not obvious; keep them exactly):
  - Header row: the word `Ingredients` and a word in `{Instructions, Directions, Method, Preparation}` with `|Δy| < 3` on the same page. Column split `x = instructionsHeader.x - 5`; it applies to all pages.
  - Body = words below the header row (y across pages compared as `(pageIndex, y)`).
  - Lines: words with `|Δy| < 3` on the same page, sorted by x.
  - Left column (`word.x2 <= split + 2`): new ingredient when the baseline step from the previous line is `> 1.3 × min(positive baseline steps < 60)`, or the page changes; otherwise append to previous with a space. A line that is all-caps or starts with `for the` (case-insensitive) is a group heading.
  - Right column (`word.x >= split`): a line whose first word is an integer `n == steps.size + 1` and has more words starts a step; other lines append to the current step; lines before step 1 are dropped into `unexplained` (Task 7 uses it).
  - Above the header row: lines until `^(Serves|Makes)\b` are the title (joined with spaces); `Time - X` → `totalTime = X`; lines after `Why This Recipe Works` → `description`.
  - Each ingredient `raw` goes through `IngredientLineParser.parse`. `heroImage = doc.images.firstOrNull()`. `provenance = LAYOUT_RULES`.
- [ ] **Step 5: Run.** Expected: PASS for all 5.
- [ ] **Step 6: Commit** `feat(import-core): layout rule extractor for two-column PDFs`

---

### Task 5: HTML reader + structured data extractor

**Files:**
- Create: `jvmMain/.../web/JsoupHtmlReader.kt`, `extract/StructuredDataExtractor.kt`
- Test: `jvmTest/.../web/JsoupHtmlReaderTest.kt`, `commonTest/.../extract/StructuredDataExtractorTest.kt` (inline JSON strings)

**Interfaces:**
- Produces: `class JsoupHtmlReader { fun read(html: String, url: String): ImportDocument }`. Fills `structuredData` with every `script[type=application/ld+json]` body, `title` from `og:title` or `<title>`, `images` with `og:image` URL, and `plainText` = main content text with block elements as newlines and headings prefixed `# `. Main content = first of `article`, `.post-body`, `main`, `[itemprop=articleBody]`, else `body`, with `script, style, nav, footer, header, aside, form, .comments, #comments` removed.
- Produces: `class StructuredDataExtractor : Extractor` (returns null when no block contains a `Recipe`).

- [ ] **Step 1: Write failing tests:**
  - Reader: `foodwishes-2017-tourtiere.html` → `plainText` contains `Ingredients for one 9-inch Tourtière:` and `1/8 teaspoon ground clove` and does **not** contain `nightsmusic` (comment author) or `.post-body {` (CSS). `french-cooking-academy-la-bourride.html` → `plainText` contains `For the aioli` and `Method`.
  - Extractor (Review Focus 3), each a separate test: plain `{"@type":"Recipe",...}`; `{"@graph":[{"@type":"WebPage"},{"@type":"Recipe",...}]}`; `"@type":["Recipe","NewsArticle"]`; `recipeInstructions` as one string with newlines → split into steps; as `HowToStep[]` → `text` fields; as `HowToSection[]` with `name` + `itemListElement` → steps flattened in order; `recipeIngredient` → one unnamed group; `image` as string / object with `url` / array → first URL; `recipeYield` as number, string or array → string. No Recipe → null.
- [ ] **Step 2: Run.** Expected: FAIL.
- [ ] **Step 3: Implement** with `kotlinx.serialization.json.JsonElement` traversal (no DTOs; the schema is too loose). Strip HTML tags from instruction text. `provenance = STRUCTURED_DATA`.
- [ ] **Step 4: Run.** Expected: PASS.
- [ ] **Step 5: Commit** `feat(import-core): HTML reader and schema.org extractor`

---

### Task 6: Rule text extractor (flowing text)

**Files:**
- Create: `extract/RuleTextExtractor.kt`, `corpus/expected/web-*.json` (2 files)
- Test: `commonTest/.../extract/RuleTextExtractorTest.kt`, `jvmTest/.../extract/RuleTextExtractorCorpusTest.kt`

**Interfaces:**
- Produces: `class RuleTextExtractor : Extractor`. Works on `doc.plainText`; returns null when there are fewer than 2 lines for which `IngredientLineParser.looksLikeIngredient` is true (Review Focus 5).

- [ ] **Step 1: Write the 2 expected files** by hand from the saved pages. Food Wishes: groups `For the crust` (6 items; the footnote line that starts with `*` goes in `notes`, not an ingredient), then the potato…`potato water` items (the expected file puts them in a group named `null`; the rule extractor cannot know it is "filling"), `For the spice blend`, `For the egg wash`; `steps = []`; notes include the `Please note:` line and the baking line. French Cooking Academy: groups `null`, `Bouquet garni`, `For the aioli`; 7 Method steps; `MISE EN PLACE` sentence and `TIP` bullets as notes.
- [ ] **Step 2: Write failing tests:**
  - Unit (inline strings): section headings recognised case-insensitively with optional trailing colon and optional `#` prefix: `Ingredients`, `Ingredients for …`, `Instructions`, `Directions`, `Method`, `Preparation`, `Notes`, `Tip(s)`, `Mise en place`; `For the …` and short (≤ 4 words) ALL-CAPS lines inside an ingredient section start a group; numbered steps (`1.`, `1)`, `Step 1`) and unnumbered paragraphs both become steps; bullets `·`, `-`, `•` stripped; a 400-word article with no ingredient lines → null.
  - `ingredientsWithoutStepsStillReturnsDraft`: text with an ingredient list and no method → draft with `steps.isEmpty()` (warning is added by Task 7).
  - Corpus: both web pages through `JsoupHtmlReader` → `RuleTextExtractor` match expected on compared fields. If `Bouquet garni` cannot be distinguished from an ingredient by rule, mark that sample's expectation `knownRuleGap: "bouquet-garni-heading"` in the manifest and assert everything else; the gap is measured, not hidden.
- [ ] **Step 3: Run.** Expected: FAIL.
- [ ] **Step 4: Implement.** Lines outside any section and not used go to an `unexplained` list carried to Task 7 via a returned side value: give `Extractor` a default method `fun extractWithLeftovers(doc): Pair<RecipeDraft, List<String>>?` that `LayoutRuleExtractor` and `RuleTextExtractor` override; `StructuredDataExtractor` returns an empty list.
- [ ] **Step 5: Run.** Expected: PASS.
- [ ] **Step 6: Commit** `feat(import-core): rule extractor for flowing recipe text`

---

### Task 7: Validator and extractor chain

**Files:**
- Create: `extract/Validator.kt`, `extract/ExtractorChain.kt`
- Test: `commonTest/.../extract/ValidatorTest.kt`, `commonTest/.../extract/ExtractorChainTest.kt`

**Interfaces:**
- Produces: `object Validator { fun check(draft: RecipeDraft, leftovers: List<String>): ConfidenceReport }`
- Produces: `class ExtractorChain(extractors: List<Extractor>, ai: List<RecipeAiProvider>, cloudConsent: () -> Boolean) { suspend fun run(doc: ImportDocument): ImportResult }`
- Creates `ai/RecipeAiProvider.kt` here with exactly `RecipeAiProvider`, `AiCapabilities`, `AiResult`, `AiFailureKind` as listed in Task 8's Interfaces block, so the chain compiles; Task 8 adds the implementations. The chain asks a text-capable provider via `fromText(doc.plainText ?: <PDF words in reading order>)`, and for `YOUTUBE` docs a video-capable one via `fromVideoUrl(doc.sourceUrl!!)`.

- [ ] **Step 1: Write failing tests** for `Validator`:
  - `passed = false` when no ingredients, or when title is blank **and** there are no steps.
  - `NO_STEPS` warning when steps empty but ingredients present; `passed` stays true.
  - `LOW_PARSE_RATIO` and `passed = false` when fewer than 60% of ingredients have non-null `name` from the parser.
  - `UNEXPLAINED_TEXT` when leftovers contain ≥ 1 line of ≥ 4 words; `unexplained` lists them; `passed` stays true (the review screen shows them).
  - `STEP_NUMBER_GAP` is reserved for the layout extractor when it saw a step number skip; pass through via leftovers marker `"<<step-gap>>"`.
  - `NO_TITLE` when title blank.
- [ ] **Step 2: Write failing tests** for `ExtractorChain` using fake extractors/providers:
  - stops at the first extractor whose report passes; `attempts` lists every provenance tried, in order;
  - a non-passing result is remembered and returned as `Success` (with its warnings) only when nothing later passes, so the user can fix it on the review screen;
  - `doc.needsOcr` → `Failure(NeedsOcr)` without calling extractors;
  - all extractors return null and no AI → `Failure(NotARecipe)`;
  - a provider with `capabilities().isCloud` is skipped when `cloudConsent()` is false, and the result carries `Failure(NeedsCloudConsent)` if nothing else produced a draft;
  - `kind == YOUTUBE` with no rule result and consent false → `Failure(NeedsCloudConsent)`.
- [ ] **Step 3: Run.** Expected: FAIL.
- [ ] **Step 4: Implement.**
- [ ] **Step 5: Run.** Expected: PASS.
- [ ] **Step 6: Commit** `feat(import-core): validator and extractor chain`

---

### Task 8: AI provider contract, Gemini cloud provider, YouTube source

**Files:**
- Create: `ai/RecipeJsonContract.kt`, `ai/GeminiCloudProvider.kt`, `source/YouTubeSource.kt`
- Test: `commonTest/.../ai/GeminiCloudProviderTest.kt` (Ktor `MockEngine`), `commonTest/.../ai/RecipeJsonContractTest.kt`, `jvmTest/.../source/YouTubeSourceTest.kt`

**Interfaces:**
- Produces:
  - `interface RecipeAiProvider { fun capabilities(): AiCapabilities; suspend fun fromText(text: String, sourceUrl: String?): AiResult; suspend fun fromImages(images: List<ImageRef>, sourceUrl: String?): AiResult; suspend fun fromVideoUrl(url: String): AiResult }`
  - `data class AiCapabilities(isCloud: Boolean, text: Boolean, images: Boolean, video: Boolean)`
  - `sealed interface AiResult { data class Ok(draft: RecipeDraft); data class Failure(kind: AiFailureKind, detail: String) }`
  - `enum class AiFailureKind { QUOTA, AUTH, BAD_RESPONSE, NETWORK, UNSUPPORTED }`
  - `object RecipeJsonContract { val prompt: String; val responseSchema: JsonObject; fun toDraft(json: String, provenance: Provenance, sourceUrl: String?): RecipeDraft? }`
  - `class GeminiCloudProvider(apiKey: String, model: String, http: HttpClient) : RecipeAiProvider`
  - `object YouTubeSource { fun videoId(url: String): String?; fun fromMetadata(url: String, title: String, description: String): ImportDocument }` (`kind = YOUTUBE`, `plainText = description`, `sourceUrl` = canonical `https://www.youtube.com/watch?v=<id>`).
  - The chain (Task 7) calls `fromVideoUrl(doc.sourceUrl)` for `YOUTUBE` docs when rules find nothing.

- [ ] **Step 1: Write failing tests:**
  - `YouTubeSource.videoId`: `https://youtu.be/UuDhT3vmtxs?is=I6nVWaJrL3-DVttY` → `UuDhT3vmtxs`; `https://www.youtube.com/watch?v=b5CJTfzWEWo&t=10` → `b5CJTfzWEWo`; `https://www.youtube.com/shorts/abc123DEF45` → `abc123DEF45`; non-YouTube URL → null.
  - Corpus: both `corpus/sources/youtube/*.json` → `RuleTextExtractor` returns null (descriptions have no ingredient lines), confirming they need the video path.
  - Contract: `toDraft` maps `{title, yield, totalTime, ingredientGroups:[{name, items:[string]}], steps:[string], notes:[string]}`; each item string goes through `IngredientLineParser`; missing `steps` key → `steps = []`; non-JSON → null.
  - Gemini request shape (assert on the `MockEngine` request): URL `https://generativelanguage.googleapis.com/v1beta/models/<model>:generateContent`, header `x-goog-api-key`, `generationConfig.responseMimeType == "application/json"`, `responseSchema` present; for video, a part `{"file_data":{"file_uri":"https://www.youtube.com/watch?v=UuDhT3vmtxs"}}` plus the prompt text part and `generationConfig.mediaResolution == "MEDIA_RESOLUTION_LOW"`; for images, `inline_data` parts with base64 data.
  - Failures (Review Focus 4): 429 → `QUOTA`; 400/403 with `API_KEY_INVALID` → `AUTH`; 200 with body `not json` → `BAD_RESPONSE`; 200 with candidate text that is JSON but lacks `title` and `ingredientGroups` → `BAD_RESPONSE`; engine throws `IOException`-like → `NETWORK`. None throws.
- [ ] **Step 2: Run.** Expected: FAIL.
- [ ] **Step 3: Implement.** Prompt rules (exact intent, wording may vary): extract only what the source states; keep ingredient wording as written; list every ingredient mentioned with its amount if stated; numbered steps in order; put tips/serving suggestions in `notes`; never invent quantities; for video, use spoken and on-screen information. Response text is `candidates[0].content.parts[0].text`.
- [ ] **Step 4: Run.** Expected: PASS.
- [ ] **Step 5: Commit** `feat(import-core): AI provider contract, Gemini provider, YouTube source`

---

### Task 9: Evaluation harness and user check page

**Files:**
- Create: `import-eval/build.gradle.kts` (`application`, `mainClass = com.recipeapp.eval.MainKt`), `Main.kt`, `Scorer.kt`, `CheckPage.kt`; add `include(":import-eval")`
- Test: `import-eval/src/test/kotlin/com/recipeapp/eval/ScorerTest.kt`

**Interfaces:**
- Consumes: everything above; `corpus/manifest.json` (add web and YouTube entries in this task; YouTube entries have `"expected": null` until a human writes them from the video).
- Produces: `object Scorer { fun score(expected: RecipeDraft, actual: RecipeDraft): SampleScore }`, `data class SampleScore(titleOk: Boolean, ingredientsMatched: Int, ingredientsExpected: Int, extraIngredients: Int, stepsMatched: Int, stepsExpected: Int)`. Matching is whitespace- and dash-normalised, case-insensitive, order-sensitive within a group.
- CLI: `./gradlew :import-eval:run --args="[--cloud] [--check-page out.html]"`.

- [ ] **Step 1: Write failing `ScorerTest`**: identical drafts → all matched; one ingredient missing → `ingredientsMatched = n-1`; an extra ingredient → `extraIngredients = 1`; `-` vs `‐` (U+2010) treated equal.
- [ ] **Step 2: Run** `./gradlew :import-eval:test`. Expected: FAIL.
- [ ] **Step 3: Implement** `Scorer`, then `Main`: for each manifest entry, read the source with the right reader, run `ExtractorChain` with rule extractors only, and print one row per sample: `id | provenance | passed | warnings | ingredients m/e (+extra) | steps m/e | verifiedByUser`. Totals at the bottom count **only verified samples** (spec §8 call 2) and list unverified ones separately. With `--cloud` (requires `GEMINI_API_KEY`, else exit 2 with message), also run `GeminiCloudProvider` on every sample (text via `plainText` or PDF words joined in reading order; YouTube via video URL) and print a second column set, plus token usage from `usageMetadata`.
- [ ] **Step 4: Implement `CheckPage`:** one static HTML file with, per sample, the source on the left (PDF pages rendered to PNG with PDFBox `PDFRenderer` at 100 dpi, embedded base64; web: the extracted `plainText`) and the expected JSON rendered as a readable recipe on the right, with a checkbox per sample. Pressing an "Export" button downloads a JSON list of the checked ids, to be applied to the manifest's `verifiedByUser` flags.
- [ ] **Step 5: Run** `./gradlew :import-eval:test` (PASS), then `./gradlew :import-eval:run`. Expected: 5/5 ATK rows with all ingredients and steps matched; web rows printed with any `knownRuleGap` noted.
- [ ] **Step 6: Commit** `feat(import-eval): scoring harness and check page`
- [ ] **Step 7 (needs the user):** generate the check page, send it to the user, and apply their verified ids. With their `GEMINI_API_KEY` exported in their own shell, run `./gradlew :import-eval:run --args="--cloud"`; for the two YouTube samples, show the user the cloud drafts so they can confirm against the videos and save the confirmed drafts as `corpus/expected/youtube-*.json`. Record the results table in `docs/superpowers/results/2026-12-phase1-results.md` and commit.

---

## Not in this plan (later plans)

- Phase 2: Android test app measuring Gemini Nano on the same corpus (adds `androidTarget()` to `import-core`, `GeminiNanoProvider`).
- Camera / ML Kit image path, Markdown import/export, the app UI, shopping list, backup: their own plans per spec §7.
