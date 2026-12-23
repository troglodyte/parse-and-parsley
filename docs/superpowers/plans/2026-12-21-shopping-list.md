# Shopping List Implementation Plan

> **For agentic workers:** implement phase by phase with the user's `implementThePlanEffeciently` skill (or superpowers:executing-plans). Steps use checkbox (`- [ ]`) syntax. Update Status after each phase.

**Goal:** one running shopping list built from recipes, with Combined and By recipe views, a Done section, and Send.

**Architecture:** the list stores a copy of each raw ingredient line. Pure functions turn those lines into either view each time it is drawn. One `ShoppingRepository` owns storage; one `ShoppingState` feeds the screen.

**Tech stack:** Kotlin, Compose Multiplatform 1.10.3, SQLDelight 2.4.1, kotlin.test.

**Spec:** `docs/superpowers/specs/2026-12-21-shopping-list-design.md` (approved 2026-12-21). Read it first; section numbers below refer to it.

**Status:** S1, S2, S3 and code review done. Next: merge (ask first), then the phone checklist in `app/README.md`.

## Global constraints

- Worktree `.claude/worktrees/shopping-list`, branch `feat/shopping-list`. Commit per phase; the trailer names the model that wrote the code. Never push or merge without asking.
- A phase is done when `./gradlew check` exits 0 (check the real exit code, not piped output).
- Dependency versions stay pinned; `compileSdk` stays 36.
- `IngredientLineParser.parse` output must not change. Adding a new public helper beside it is fine.
- When unsure, don't merge. No ingredient may disappear from a view.

## Decisions

- **Shape:** direct version. Plain functions, no strategy or view interfaces.
- **Only the raw text is stored**, not parsed fields as the parent spec §6.5 listed. Lines are re-parsed when drawn, because AI imports can store units differently ("cups" / "cup"), and because rule improvements then reach existing lists.
- **Category is not stored on the item**: it is the override for its name, else the guess.

## Files

```
app-core/src/commonMain/
  sqldelight/com/recipeapp/core/db/Shopping.sq      tables + queries
  sqldelight/com/recipeapp/core/db/1.sqm            migration v1 -> v2
  kotlin/com/recipeapp/core/data/ShoppingRepository.kt
  kotlin/com/recipeapp/core/shopping/
    ShoppingLine.kt     stored line model
    CleanLine.kt        raw text -> name, keys, amount (§6.5)
    Amounts.kt          adding and formatting amounts (§6.2)
    StoreCategory.kt    enum, word table, guess (§6.6)
    ShoppingViews.kt    combinedView, byRecipeView (§6.2-6.4)
    ShoppingText.kt     Send text (§6.7)
app-core/src/jvmMain/.../data/Databases.kt          learns to migrate
app/src/commonMain/kotlin/com/recipeapp/app/shopping/{ShoppingState,ShoppingScreen}.kt
app: Routes, App, AppGraph, both platform graphs, LibraryScreen, DetailState, DetailScreen, TestEnv
```

## Review focus

1. Upgrading a phone that already has recipes: every recipe survives. (S1)
2. "2 cups spinach, washed and dried" stays spinach, not dried spinach. (S2)
3. "1 can tomatoes" and "2 tomatoes" stay separate. (S2)
4. A recipe whose lines are all ticked can still be removed in one action. (S2)
5. Double-tapping Create shopping list doesn't add the recipe twice unasked. (S3)

---

### Phase S1: Storage and migration (`app-core`)

**Produces:**

```kotlin
data class ShoppingLine(val id: String, val additionId: String?, val recipeId: String?,
    val recipeTitle: String?, val raw: String, val checked: Boolean)   // additionId null = added by hand

class ShoppingRepository(db: RecipeDatabase, clock: Clock = SystemClock, ids: IdGenerator = UuidGenerator) {
    fun observeLines(): Flow<List<ShoppingLine>>            // ordered by sortKey
    fun observeCategories(): Flow<Map<String, String>>      // ingredientKey -> category name
    fun addRecipe(recipe: Recipe): Int                      // lines added; blank lines skipped
    fun isOnList(recipeId: String): Boolean                 // ticked lines count
    fun addManual(text: String): Boolean                    // trimmed; false when blank
    fun setChecked(ids: Collection<String>, checked: Boolean)
    fun delete(ids: Collection<String>)
    fun removeAddition(additionId: String)
    fun clearDone()
    fun clearAll()
    fun setCategory(ingredientKey: String, category: String)
}
```

**Tables** (identical in `Shopping.sq` and `1.sqm`):
- `ShoppingItem`: `id` TEXT PK, `additionId` TEXT, `recipeId` TEXT, `recipeTitle` TEXT, `raw` TEXT NOT NULL, `checked` INTEGER NOT NULL DEFAULT 0, `sortKey` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL. Index on `recipeId`.
- `CategoryOverride`: `id` TEXT PK, `ingredientKey` TEXT NOT NULL UNIQUE, `category` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL.

`sortKey` is the current maximum plus one, so order never depends on the clock. Multi-row writes run in one transaction.

- [x] **1. Capture v1 before changing any schema.** Copy today's CREATE TABLE/INDEX statements from the four `.sq` files to `app-core/src/jvmTest/resources/schema-v1.sql`.
- [x] **2. Failing migration tests** in `JvmDatabaseTest`: build a file database from `schema-v1.sql` with `user_version = 1`, one recipe with an ingredient and a tag. After `openJvmDatabase`: the recipe, ingredient and tag are unchanged, a `ShoppingItem` can be inserted, `user_version` equals `RecipeDatabase.Schema.version` (2). Reopening keeps the data. A fresh database also works.
- [x] **3. Implement** the tables, `1.sqm`, and in `openJvmDatabase`: when `0 < version < Schema.version`, run `Schema.migrate` and set `user_version`, both in one transaction.
- [x] **4. Failing repository tests** in `ShoppingRepositoryTest`:
  - adding a recipe returns its line count and keeps group and line order, raw text and title;
  - adding it twice gives two `additionId`s, and `removeAddition` removes only one set, ticked lines included;
  - editing or deleting the recipe leaves the lines alone;
  - `isOnList` is true when every line is ticked, false after removal;
  - `addManual("  ")` is false and adds nothing;
  - `clearDone` deletes only ticked lines; unticking restores the original position;
  - `setCategory` twice for one key keeps the latest value.
- [x] **5. Implement** the repository. Run `./gradlew check`. Commit `feat(core): shopping list storage and first schema migration (S1)`.

### Phase S2: Merging, categories, text (`app-core`, pure functions)

**Consumes:** `ShoppingLine`, `IngredientLineParser.parse`.

**Produces:**

```kotlin
data class CleanLine(val name: String, val nameKey: String, val size: String?, val unit: String?,
    val min: Double?, val max: Double?, val understood: Boolean)
fun cleanLine(raw: String): CleanLine

data class Amount(val min: Double, val max: Double?, val unit: String?)
fun addAmounts(amounts: List<Amount>): List<Amount>         // one per unit, first-seen order
fun formatAmounts(amounts: List<Amount>, plusSome: Boolean): String?

enum class StoreCategory(val label: String)                 // the 12 labels of §6.6, in that order
fun guessCategory(clean: CleanLine): StoreCategory

data class ListEntry(val name: String, val amount: String?, val recipeTitle: String?,
    val nameKey: String, val category: StoreCategory, val lines: List<ShoppingLine>)
data class ListSection(val title: String, val additionId: String?, val entries: List<ListEntry>)
data class ShoppingView(val sections: List<ListSection>, val done: List<ListEntry>)
fun combinedView(lines: List<ShoppingLine>, overrides: Map<String, String>): ShoppingView
fun byRecipeView(lines: List<ShoppingLine>, overrides: Map<String, String>): ShoppingView
fun shoppingText(view: ShoppingView): String                // "" when nothing is left to buy
```

**Cleaning rules beyond §6.5:**
- `nameKey` is lower case, hyphens as spaces, last word singular. `*`, `†` and `‡` are stripped from the start of any word.
- "N garlic cloves" becomes unit `clove`, name "garlic". Only garlic gets this.
- Unit `can` prefixes `nameKey` with "canned " if missing, so cans never merge with the fresh item. The displayed name isn't changed.
- `size` is a bracketed size before the unit or, for `can` only, after it. "15-ounce" and "15 ounces" are equal. It shows as "Cannellini beans (15-ounce)". Other brackets after a unit, such as "1 lb (500 g)", are equivalents and ignored.
- After the comma, a product word counts only when it is the **whole** comma-separated part, optionally after "preferably". So "butter, unsalted" counts, and "washed and dried" doesn't. "Frozen" isn't in this list ("butter, sliced, frozen" is an instruction).
- A second amount after the comma means "plus" followed by a number. "Plus more as needed" is not one.
- `understood` is false when the name, outside `size`, contains a digit or fraction, "plus", "or" or "and", or starts with a unit word ("2 cups (500) ml fish stock"). Then `name` is the raw text, there is no amount, and the line never merges.
- "Pinch cayenne" counts as 1 pinch. "3 cloves" (no name) is the spice, 3 with no unit.
- "Fresh" is dropped when the name is a herb, optionally followed by leaf, leaves or sprigs.

**View rules beyond §6.2-6.4:**
- Lines merge on `nameKey` + `size`, separately for ticked and unticked.
- Combined sorts entries within a category by the last word of `nameKey`, then `nameKey`, which keeps "Butter" beside "Unsalted butter".
- By recipe, `name` is the raw line and `amount` is null; `recipeTitle` is set only in Done. A fully ticked recipe keeps its empty section, so Remove still works.

**Category guess, in order:** starts with "canned" → Canned & jarred; contains "frozen" → Frozen; otherwise the longest table phrase found as whole words, ties going to the one ending latest ("chicken broth" → broth). If the result is Produce and the name starts with "dried" or "ground", it becomes Spices & seasonings. No match → Other. The builder writes the table; it must place every ingredient in the corpus except water.

**Send text:** a heading line per section, then `- Garlic: 7 cloves` (or `- Garlic` with no amount, or the raw line in By recipe). One blank line between sections; empty sections are omitted.

- [x] **1. `CleanLineTest`** (failing), as a table of raw line → expected fields:

| Raw | Expected |
|---|---|
| `3 garlic cloves, minced` / `4 cloves garlic, crushed` | same key `garlic`; 3 clove / 4 clove |
| `1 large onion, finely chopped` / `2 onions` | same key `onion` |
| `½ red onion, sliced thin` | key `red onion` |
| `1 teaspoon freshly ground black pepper` / `1 teaspoon pepper` | same key `pepper` |
| `1/2 teaspoon ground ginger` | key `ground ginger` |
| `1 teaspoon minced fresh thyme` / `1 teaspoon dried thyme` | `thyme` / `dried thyme` |
| `4 tablespoons unsalted butter` / `4 tablespoons butter, unsalted` | same key, name "Unsalted butter" |
| `2 cups spinach, washed and dried` | key `spinach` |
| `2 (15-ounce) cans cannellini beans, undrained` / `1 can (15 ounces) cannellini beans` | same key and size |
| `1 can (28 ounces) tomatoes` | size differs from the 15-ounce can |
| `1 1/2 cups canned crushed tomatoes` / `1 can diced tomatoes` | `canned crushed tomato` / `canned diced tomato` |
| `7 tablespoons ice cold *water` | name "Ice cold water" |
| `1 lb (500 g) skinless wild salmon fillets` | 1 pound, size null |
| `Salt and pepper to season`; `1 tablespoon chopped fresh dill or 1 teaspoon dried`; `2 tablespoons soft butter plus ½ cup cold butter, divided`; `1 bunch beets, stems removed, diced; plus 1 cup chopped leaves`; `2 cups (500) ml fish stock` | `understood` false, name is the raw text |
| `1 cup potato water, plus more as needed` | understood |

- [x] **2. `AmountsTest`** (failing): 3 + 4 clove → "7 cloves"; 1½ pound + 1 without unit → "1½ pounds + 1"; range 1–2 plus 1 → "2–3"; ⅓ + ⅓ → "⅔"; 0.45 → "0.45"; with a line lacking an amount → "2 cups + some"; none → null.
- [x] **3. `StoreCategoryTest`** (failing): chicken broth Canned & jarred; ground beef Meat & seafood; ground ginger and dried thyme Spices & seasonings; peanut butter Oils & condiments; bell pepper Produce; sherry vinegar Oils & condiments; unknown word Other. Every corpus ingredient line (`corpus/expected/*.json`) except water gets a category other than Other; lines that aren't understood are exempt.
- [x] **4. `ShoppingViewsTest`** (failing):
  - ticked garlic plus new unticked garlic gives one entry in Produce and one in Done, with separate amounts;
  - `1 can tomatoes` and `2 tomatoes` are two entries; butter and unsalted butter are neighbours with other dairy present;
  - two identical unclear lines stay two entries;
  - an override beats the guess, and an unknown category name in the overrides falls back to the guess;
  - a double batch gives two By recipe sections; hand-added lines come last under "Added by hand"; a fully ticked recipe keeps an empty section;
  - **nothing lost:** for all corpus lines with a mix of ticks, the lines in each view are exactly the input lines, once each.
- [x] **5. `ShoppingTextTest`** (failing): the exact text of a two-section list; Done is left out; everything ticked gives "".
- [x] **6. Implement** the five files. Run the `mutation-testing` skill on `CleanLine` and `ShoppingViews`. Run `./gradlew check`. Commit `feat(core): shopping list merging, categories and text (S2)`.

### Phase S3: Screen and wiring (`app`)

**Consumes:** everything above, `Sharer.shareText(title, text)`, and `RecipeRepository.getSetting/putSetting`.

**Produces:**

```kotlin
enum class ShoppingMode { COMBINED, BY_RECIPE }
class ShoppingState(shopping: ShoppingRepository, settings: RecipeRepository, sharer: Sharer, scope: CoroutineScope) {
    val mode: StateFlow<ShoppingMode>          // setting key "shopping.view"; unknown value = COMBINED
    val view: StateFlow<ShoppingView?>         // null while loading
    fun setMode(mode: ShoppingMode)
    fun add(text: String): Boolean
    fun toggle(entry: ListEntry)               // flips every line behind it
    fun remove(entry: ListEntry)
    fun removeRecipe(additionId: String)
    fun setCategory(entry: ListEntry, category: StoreCategory)
    fun clearDone()
    fun clearAll()
    fun send(): String?                        // null when nothing is left to buy
}
```

`AppGraph` gains `val shopping: ShoppingRepository`; each platform graph opens the database once and shares it. `DetailState` gains `shopping` plus `addToList(again: Boolean = false)` and a flow for the "Already on your list. Add it again?" question. New route `Shopping`.

- [x] **1. Failing `ShoppingStateTest`:** the mode survives a new state object; toggling a merged entry ticks every line; toggling it in Done unticks them; toggling one line in By recipe lowers the Combined amount; a category change applies to a later item with the same name; `send()` shares the current view's text and returns null when all is ticked.
- [x] **2. Failing `DetailStateTest` cases:** first add stores the lines and sets a confirmation message; a second call without `again` adds nothing and raises the question; `again = true` adds a second set; a recipe with no ingredients says so.
- [x] **3. Implement** the states and wiring.
- [x] **4. `ShoppingScreen`** as sketched in §6.2: view toggle, Send (disabled when nothing is left), add field, sections, Done with Clear done, overflow with Clear list and its confirmation, empty state. Tapping an entry away from its checkbox opens a dialog with the original lines and recipe titles, the category picker and Remove. By recipe sections have Remove. Long names wrap; the amount never gets cut off.
- [x] **5. Entry points:** "Create shopping list" as the first button of the recipe's `Actions`, a "View list" button beside its confirmation, and "Shopping" beside Settings in the library.
- [x] **6. `ShoppingUiTest`** through `App(graph)`: open a recipe, add it, view the list, tick an item, see it under Done, untick it, switch views, clear done, and add the recipe again through the question.
- [x] **7. Check the look:** render Combined, By recipe, the details dialog and the empty state with the desktop test renderer (Xvfb, `SKIKO_RENDER_API=SOFTWARE_FAST`) at phone width, and review the images.
- [x] **8. Docs:** add a step 5 section to the phone checklist in `app/README.md`: upgrade over an installed build with recipes and confirm they survive, then add, tick, and Send to Messages.
- [x] **9.** Run `./gradlew check`. Commit `feat(app): shopping list screen (S3)`.

## Finish

Run `/code-review` on the branch, fix real findings, rerun `./gradlew check`, and update Status here and the `next-step` memory. Then ask the user before merging or pushing.
