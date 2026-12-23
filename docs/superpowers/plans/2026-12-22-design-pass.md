# Design Pass Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Give every screen the approved light green look, and make the recipe page easy to read while cooking.

**Architecture:** One `AppTheme` wraps the app and supplies colors, type and shapes through `MaterialTheme`, so screens never name a color. Shared pieces (icons, screen header, bottom bar) live in `app/ui`. Screens keep their state holders; only layout changes.

**Tech Stack:** Kotlin, Compose Multiplatform 1.10.3, Material 3, navigation 2.9.2 (both pinned), SQLDelight.

**Spec:** docs/superpowers/specs/2026-12-22-design-pass-design.md. Mockups: `D-*.dc.html` in the canvas linked there.

## Global Constraints

- Colors: background `#F6F9F3`, surface `#FFFFFF`, text `#12301F`, secondary text `#53645A`, primary `#0B5132`, selected fill `#E1ECDB`, divider `#D7E1D2`, field outline `#7C8D80`. Light only.
- Figtree 400/500/600, bundled with its OFL license file. No network font.
- No checkboxes or step progression on the recipe. No change to import, backup, sharing or shopping behavior.
- No new library except Compose resources (`compose.components.resources`). Icons are hand-written `ImageVector`s, not `material-icons`.
- Touch targets at least 48dp; every icon button has a content description; text contrast at least 4.5:1.
- Every screen stays inside `WindowInsets.safeDrawing`, the recipe photo included.
- UI tests that look for old labels are updated without dropping what they check.
- Each task ends with `./gradlew check` passing and one commit.

## Review Focus

1. Opening Shopping from a recipe ("View list"), then Back: returns to the recipe, not the library. (Task 2)
2. Tapping bottom bar items back and forth, then system Back: one Back reaches the library; no pile of old screens. (Task 2)
3. An ingredient the parser could not split ("salt to taste", "2 cups flour" with no name): the whole original line shows, nothing lost or doubled. (Task 4)
4. A shared text arriving at Add a recipe while "Paste text" is closed: the field opens with the text in it. (Task 5)
5. Filters hidden by scrolling, or a search with no results: the user can still see why the library is empty and clear it. (Task 3)

---

### Task 1: Theme, font and shared pieces

**Files:**
- Create: `app/src/commonMain/kotlin/com/recipeapp/app/ui/Theme.kt`, `ui/Icons.kt`, `ui/ScreenHeader.kt`
- Create: `app/src/commonMain/composeResources/font/figtree_{regular,medium,semibold}.ttf`, and the license at `app/src/commonMain/composeResources/files/figtree_OFL.txt`
- Modify: `app/build.gradle.kts` (resources dependency; Android resources enabled for the KMP library), `App.kt` (`MaterialTheme` → `AppTheme`), `ui/Widgets.kt`, `crop/CropScreen.kt:110`
- Test: `app/src/desktopTest/kotlin/com/recipeapp/app/ui/ThemeTest.kt`

**Interfaces, produced:**
- `@Composable fun AppTheme(content: @Composable () -> Unit)`; `internal val AppColors: ColorScheme`
- `object AppIcons { val Back, More, Search, Add, Close, Recipes, Shopping, Settings, Star, StarOutline, Up, Down, Expand, Collapse: ImageVector }` (24dp, 1.7 stroke, round caps; `Star` filled)
- `@Composable fun IconAction(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true)`: 48dp, `label` is the content description
- `@Composable fun ScreenHeader(title: String, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {})`: back arrow labelled "Back", title in `headlineMedium` marked as a heading, wraps rather than truncates

- [ ] Write `ThemeTest`: contrast of at least 4.5 (WCAG relative luminance) for `onBackground`/`background`, `onSurface`/`surface`, `onSurfaceVariant`/`background`, `onPrimary`/`primary`, `primary`/`background`, `error`/`background`, `onSecondaryContainer`/`secondaryContainer`, `onTertiaryContainer`/`tertiaryContainer`, `onErrorContainer`/`errorContainer`. Run it; it fails to compile.
- [ ] Implement the theme. Set every `ColorScheme` role that Material uses by default, including the `surfaceContainer*` roles and `surfaceTint`, so no purple is left. Selected fill = `secondaryContainer`; divider = `outlineVariant`; field outline = `outline`. Shapes: small 12, medium 16, large 20.
- [ ] Typography: Figtree throughout. `headlineMedium` 600 30/35, `titleLarge` 600 22/27, `titleMedium` 600 17/23, `bodyLarge` 17/25, `bodyMedium` 16/23, `bodySmall` 14/20, `labelLarge` 600 16/20. Letter spacing 0.
- [ ] `Stars` draws `AppIcons.Star`/`StarOutline`, keeps its "Rating n of 5" and "Rate n" descriptions, and has 48dp targets when `onRate` is set. The crop handle uses `primary`.
- [ ] `./gradlew check` and `./gradlew :androidApp:assembleRelease` pass; the APK contains the fonts (`unzip -l`). Commit `feat(app): green theme, Figtree and icons`.

### Task 2: Navigation and headers

**Files:**
- Create: `app/src/commonMain/kotlin/com/recipeapp/app/ui/BottomBar.kt`
- Modify: `App.kt`, and the headers of Shopping, Settings, Import, Review, Edit
- Test: `app/src/desktopTest/kotlin/com/recipeapp/app/NavigationUiTest.kt`; label updates in the existing UI tests

**Interfaces, produced:** `enum class MainTab { RECIPES, SHOPPING, SETTINGS }`; `@Composable fun BottomBar(selected: MainTab, onSelect: (MainTab) -> Unit)`. `ShoppingScreen` and `SettingsScreen` take `onBack: (() -> Unit)?`. `LibraryScreen` loses `onShopping` and `onSettings`.

- [ ] Write the tests: the bar shows on Library, Shopping and Settings, and not on a recipe, Edit, Import or Review; Shopping → Settings → system back lands on Library; recipe → "View list" → Back lands on the recipe; the bar's Recipes from there lands on Library.
- [ ] Implement. The bar sits below the `NavHost` in `App.kt`. Selecting a tab navigates with `popUpTo<Library>()` and `launchSingleTop`; Recipes pops to Library. Shopping and Settings get a back arrow only when the previous entry is not Library. The bar hides while the keyboard is open.
- [ ] Replace every "← Back" with `ScreenHeader`. Titles: "Shopping", "Settings", "Add a recipe", "Review", "Edit recipe". Save stays in the header as a filled button; Back on Edit and Review still asks about unsaved work.
- [ ] `./gradlew check`. Commit `feat(app): bottom bar and one header for every screen`.

### Task 3: Library

**Files:**
- Modify: `app-core/.../db/Recipe.sq` (`librarySummaries`), `RecipeRepository.kt:218`, `model/Recipe.kt` (`RecipeSummary.totalTime: String?`), `library/LibraryScreen.kt`, `library/LibraryState.kt`
- Test: the repository's library test in `app-core/src/jvmTest`, `LibraryStateTest` if present, `app/src/desktopTest/kotlin/com/recipeapp/app/LibraryUiTest.kt`

- [ ] Test that `observeLibrary` returns the saved `totalTime`, then add it to the query. No schema version change.
- [ ] UI tests: the card shows "50 minutes" for a recipe with that total time; the search icon opens a focused field; with text in it the field stays open after opening a recipe filter; closing it clears the query; "All" is selected with no filters and clears filters and Archived, not the search; a search with no results shows "No recipes match." and "Clear search and filters".
- [ ] Implement: title "Recipes", search and add icons ("Search", "Add a recipe"), "…" menu ("More options") with "Show as list"/"Show as grid" and any debug actions, one scrolling chip row with "All" first and all current filters. Ratings read "3 stars and up", "5 stars". Active filters are drawn right after "All", so scrolling can't hide them.
- [ ] Grid is the default layout: `GridCells.Adaptive(150.dp)`, square photos with 16dp corners, no card background, title up to 2 lines, time below. The list row shows the same two lines. The floating button goes.
- [ ] `./gradlew check`. Commit `feat(app): library with photo grid, search icon and clearer filters`.

### Task 4: Recipe page

**Files:**
- Create: `detail/IngredientLine.kt`, `ui/KeepScreenOn.kt` (`expect`) with Android and desktop `actual`s
- Modify: `detail/DetailScreen.kt`; split its notes, cooked, tags and original sections into `detail/DetailSections.kt`
- Test: `detail/IngredientLineTest.kt` in desktopTest, `LibraryToDetailUiTest.kt`, `ShoppingUiTest.kt`

**Interfaces, produced:** `internal fun amountLength(ingredient: Ingredient): Int`: how many leading characters of `raw` are the amount, 0 when unknown. `@Composable expect fun KeepScreenOn()`.

- [ ] Test `amountLength`: "2 pounds ripe tomatoes, halved" named "ripe tomatoes" → 8; "½ cup basil leaves" named "basil leaves" → 5; "1 (14-ounce) can tomatoes" named "tomatoes" → 16; "salt to taste" with no quantity → 0; quantity but no name → 0; a name not found in `raw` → 0; a line that doesn't start with a number → 0; an amount over 30 characters → 0.
- [ ] Implement: with a quantity and a name, the amount is `raw` up to the first case-insensitive match of the name, trimmed at the end. The line is always `raw` in full, with that part at weight 600.
- [ ] UI tests: Ingredients come above Steps; there is no toggleable node on the page; the "…" menu ("More options") holds Edit, Share text, Share file, Archive/Unarchive, Delete; Delete still asks; a recipe without a photo shows its title and a back arrow.
- [ ] Implement in this order: photo (4:3 on a phone, at most 320dp tall, edge to edge), title, yield and times, attribution and source, rating, description, Ingredients, Steps, "Add to shopping list", Notes, Cooked, Tags, Original. Back and "…" sit on white circles over the photo and stay in place while scrolling. Ingredients 18sp/25 with dividers, steps 19sp/29 with a primary-colored number. Group names in `titleMedium`. The heading "Instructions" becomes "Steps", and "Create shopping list" becomes "Add to shopping list" here and in the empty shopping list text.
- [ ] `KeepScreenOn` sets `LocalView.current.keepScreenOn` in a `DisposableEffect` and clears it on dispose; it does nothing on desktop.
- [ ] `./gradlew check`. Commit `feat(app): recipe page laid out for cooking`.

### Task 5: Add a recipe and Shopping

**Files:**
- Modify: `importing/ImportScreen.kt`, `shopping/ShoppingScreen.kt`
- Test: `ImportToLibraryUiTest.kt`, `CameraImportUiTest.kt`, `ShoppingUiTest.kt`, `ShareWhileEditingUiTest.kt`

- [ ] UI tests: "Paste text" opens the field in place and "Import text" works from it; shared text opens it already filled; with no scanner and no image picker the photo rows are disabled and say "Not available on desktop".
- [ ] Implement Add a recipe: shared-file block first when there is one; "Web page or YouTube link" field with a full-width "Import link"; then rows with a title and one line of help: "Take a photo", "Choose images", "Choose a file", "Paste text". Each row is one 48dp-or-taller button. Content is at most 640dp wide.
- [ ] Implement Shopping: `SingleChoiceSegmentedButtonRow` for Combined / By recipe, "Send" and "…" in the header, dividers between items, section titles in `titleLarge` primary, amounts in the secondary text color.
- [ ] `./gradlew check`. Commit `feat(app): simpler Add a recipe and Shopping screens`.

### Task 6: Remaining screens and checks on the emulator

**Files:**
- Modify: `review/*`, `edit/EditScreen.kt`, `editor/*`, `settings/SettingsScreen.kt`, `backup/BackupSection.kt`, `crop/CropScreen.kt`, dialogs; `app/README.md`, `docs/screenshots/*`

- [ ] Replace the remaining text glyphs (↑ ↓ ✕ ▾ ▸) with `AppIcons`, keeping content descriptions. `rg '[←▸▾✕⋮★☆↑↓]' app/src/commonMain` finds nothing drawn on screen. Settings shows the app name and version-free "Parse and Parsley" line at the bottom.
- [ ] `./gradlew check` and a release build pass.
- [ ] On the Pixel 9 emulator (app/README.md, "Emulator"), look at every screen with demo recipes, then again at 1.8x font size: long title, recipe without a photo, empty library, keyboard open on Add a recipe, Review and Shopping. `dumpsys window` shows the screen kept on for a recipe and not after leaving it. Fix what is wrong.
- [ ] Retake the five screenshots, update `docs/screenshots/README.md` and the labels in `app/README.md`. Commit `docs: screenshots of the new look`.
