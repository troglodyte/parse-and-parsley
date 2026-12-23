# Shopping List — Design

Date: 2026-12-21 · Status: approved 2026-12-21 · Parent: [recipe app design](2026-12-21-recipe-app-design.md) (§2, §6.5, §6.7, §7 step 5)

"User" marks what the user decided. "Call" marks a designer's choice the user can override.

## 1. Intent

Turn recipes into something the user can shop from. They pick recipes, get one list grouped the way a store is laid out, and tick items off while shopping. They can also send the list to someone as a text message.

## 2. Goals

- "Create shopping list" on a recipe adds its ingredients to one running list. (User)
- Two views of the same list, **Combined** and **By recipe**, sharing ticks. (User)
- Items grouped by store category. The category is guessed, and a correction is remembered for that ingredient. (User)
- Nothing is excluded automatically: salt, oil and water appear. (User)
- Add items by hand, remove a recipe's items in one action, clear done items. (User)
- **Ticked items move to a "Done" section below the list**, so they can still be looked up. (User)
- **Send** shares the current view as plain text. (User)

## 3. Non-goals

Unit conversion (tablespoons to cups), multiple lists, a pantry or "always have" list, manually merging two items, choosing ingredients before adding, reordering categories, sync.

## 4. Anti-goals

- **An ingredient silently missing** from the list, or an amount silently wrong. When a line can't be understood, show its original text.
- **Merging things you would buy separately**, such as butter and unsalted butter.
- Losing existing recipes when the database is upgraded.

## 5. Approaches

| Option | Trade-off |
|---|---|
| **A. Copy each recipe line onto the list; work out Combined when drawing (chosen by the user)** | Removing a recipe just deletes its lines. Better merge rules also improve existing lists. Recipe edits don't reach lines already added |
| B. Store merged items and what each recipe contributed | Removal means subtracting amounts, which can go quietly wrong |
| C. Store recipe references and read ingredients live | Recipe edits show at once, but can change the list mid-shop, and deleting a recipe empties its lines |

## 6. Behaviour

### 6.1 Adding

- The recipe screen has **Create shopping list**. It adds every ingredient line, then shows a short confirmation with a way to open the list.
- If that recipe is already on the list (ticked lines included), the app asks "Already on your list. Add it again?" (Add again / Cancel). Adding again creates a second, separate set of lines, for a double batch.
- Lines are copies, including the recipe title. Editing, archiving or deleting the recipe later leaves the list alone. (Call: deleting a recipe mid-shop shouldn't change what you need to buy.)
- The list screen has an "Add item" field. A typed item goes through the same ingredient parser, so "2 onions" merges with recipe onions. Blank input is ignored.

### 6.2 Combined view

```
Shopping list          [Combined | By recipe]   Send
Add item ____________________________________ [Add]

Produce
[ ] Garlic            7 cloves
[ ] Onions            2½
[ ] Russet potatoes   1½ pounds + 1
Dairy & eggs
[ ] Butter            1 tablespoon
[ ] Unsalted butter   4 tablespoons

Done (2)                                  Clear done
[x] Heavy cream       1½ cups
[x] Chicken broth     5 cups
```

- Lines merge when their **cleaned names** match (§6.5).
- Amounts add when the units are the same. Different units, or an amount without a unit, are shown side by side with "+". A range adds as a range: 1–2 plus 1 is 2–3.
- A line with no amount adds nothing to the total. If it is merged with lines that have amounts, the item also says "+ some". An item with no amounts at all shows only its name.
- Amounts show common fractions (½, ⅓, ¼, ⅛ and so on). Anything else is a decimal with at most two places.
- Tapping an item, away from its checkbox, opens its details: every original line with its recipe title, the category picker, and Remove item (deletes the lines behind it). (Call)
- **Only unticked lines are merged with each other.** If garlic is done and a new recipe needs more, the new amount appears as unticked garlic and the bought amount stays in Done. Lines in Done merge with each other in the same way.

### 6.3 By recipe view

- One section per added recipe, in the order they were added, showing original ingredient lines. Items typed by hand are in a last section, "Added by hand". A double batch shows as two sections. Within a section, lines keep the recipe's order; there are no category headings. (Call)
- Each recipe section has **Remove**, which deletes all that addition's lines, ticked ones included.
- Ticked lines move to one Done section at the bottom, where each line names its recipe. (Call)
- Tapping a line opens the same details, for that line only.

### 6.4 Ticks and Done

- Ticking an item in Combined ticks every line behind it. Ticking a line in By recipe ticks only that line, and Combined then shows the smaller remaining amount.
- Unticking an item in Done puts its lines back where they were.
- **Clear done** deletes all ticked lines. **Clear**, next to **Send** in the header, deletes everything after a confirmation. (User)
- Done is always shown expanded, and hidden when it is empty. (Call)

### 6.5 Merge rule: careful (User)

Two names match when they differ only in wording that doesn't change what you buy:

- upper/lower case, word order around "cloves" ("garlic cloves" / "cloves garlic"), singular/plural;
- size words: small, medium, large;
- preparation words: minced, chopped, diced, sliced, grated, crushed, freshly ground, and "finely", "coarsely" or "thinly" before them;
- text after the comma, and source marks such as a leading `*`.

"Black pepper" and "pepper" match, as a listed synonym. Words that change the product always keep items apart: unsalted, dried, ground (except in "freshly ground"), canned, smoked, red, extra-virgin, kosher. So "ground ginger" stays apart from "ginger", and "dried thyme" from "thyme". "Fresh" is dropped only for herbs ("minced fresh thyme" / "thyme").
Can and package sizes stay part of the item, so 15-ounce and 28-ounce cans remain separate.

Two exceptions keep words that would otherwise be dropped (Call):

- **Canned goods keep their preparation words.** When a line says "canned" or its unit is a can, "crushed", "diced" and the like name the product, so canned crushed and canned diced tomatoes stay apart.
- **Text after the comma is checked before it is dropped.** A product word there moves into the name ("butter, unsalted" is "unsalted butter"). A second amount there ("1 fennel bulb, …; plus 2 tablespoons minced fronds") makes the line show its original text, unmerged.

**When unsure, don't merge.** Words not on these lists are kept. A line the parser can't fully understand, such as "Salt and pepper to season" or an amount like "3 tablespoons oil plus ¼ cup oil", shows its original text and doesn't merge. The parser gives no signal for this, so the list side detects it: a leftover amount, "plus", "or" or "and" in the name. A size in brackets after the unit ("1 can (28 ounces) tomatoes"), which the parser drops, is recovered from the original text.

The displayed name comes from the first line in the item, after cleaning, with a capital letter.

### 6.6 Categories

Produce; Meat & seafood; Dairy & eggs; Bakery; Canned & jarred; Pasta, rice & beans; Baking; Spices & seasonings; Oils & condiments; Frozen; Drinks; Other. Always in this order, with empty ones hidden. (Call)

A built-in word table makes the guess, preferring the most specific match, so "chicken broth" is Canned & jarred rather than Meat. Unknown items go in Other. Changing an item's category saves a correction under its cleaned name, which applies to current and future items with that name and always beats the guess.

### 6.7 Send

Shares the current view's **unticked** items as plain text through the existing share sheet, with category or recipe headings and one item per line. Done items are left out (Call: the reader needs what is still to buy). Send is disabled when nothing is left to buy.

### 6.8 Getting there

A "Shopping" button beside Settings on the library screen, plus the link after adding a recipe. The chosen view is remembered. An empty list explains how to add a recipe.

## 7. Constraints

- Two new tables, `ShoppingItem` and `CategoryOverride`, following existing conventions: UUID ids and `updatedAt` on every record. `ShoppingItem` must also distinguish separate additions of the same recipe and keep the recipe title and original text.
- These are the **first schema migration**. Android's driver migrates on its own. The desktop `openJvmDatabase` currently only creates a database and never migrates one, so it must learn to. A test must upgrade a version 1 database containing a recipe and show that it survives.
- Merging, category guessing, amount formatting and the Send text are shared logic without UI, tested against the ingredient lines already in the sample recipes.
- The import ingredient parser's output must not change for existing recipes; cleaning happens on the list side.

## 8. Left to the builder

Table columns and module layout, exact word lists beyond those above, visual details within Material 3 defaults, and wording of messages.
