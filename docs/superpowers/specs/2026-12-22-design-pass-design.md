# Design pass: look and feel

Status: approved by the user on 2026-12-22

Mockups: [Parse and Parsley design directions](https://claude.ai/artifact/UGBFrKEE4USxjRCEmPLWWp), top row.

## Why

The app uses Material's default purple theme, text links for navigation and almost no icons. The user wants it elegant and light. They read recipes while cooking: first preparing the ingredients, then following the steps.

## Goals

- One look across every screen, taken from the logo.
- A recipe page that is easy to read in the kitchen: ingredients at the top, steps below.
- Navigation that is in the same place on every main screen.

## Non-goals

- Checkboxes for ingredients on the recipe page, step tracking, or a separate cooking mode. The user ruled these out. The shopping list keeps its checkboxes.
- Login of any kind. There is no server or account.
- A dark theme. The app stays light, as now. Colors live in one place, so one can be added later.
- New import features or changes to import behavior.

## Approaches

| | Approach | Trade-off | Result |
|---|---|---|---|
| A | One scrolling page with tickable ingredients and a highlighted step | Close to the current app; adds state the user doesn't want | Rejected |
| B | Ingredients and Steps as two tabs | Quick switching, but hides half the recipe | Font kept |
| C | Get-ready checklist, then one large step at a time | Readable from far away, but hides the full method | Colors kept |
| Chosen | One plain page: ingredients, then steps. C's colors, B's font | Needs scrolling between ingredients and steps | Picked by the user |

## Decided by the user

- C's colors, B's font (Figtree).
- Ingredients at the top of the recipe, steps below.
- No checkboxes or step progression on the recipe.

## Theme

| Role | Color |
|---|---|
| Background | `#F6F9F3` |
| Surface (cards, fields, bottom bar) | `#FFFFFF` |
| Text | `#12301F` |
| Secondary text | `#53645A` |
| Primary (buttons, headings, icons) | `#0B5132` |
| Selected fill | `#E1ECDB` |
| Divider | `#D7E1D2` |
| Field outline | `#7C8D80` |

Figtree is bundled with the app (SIL Open Font License, with its license file), so it works offline. Weights 400, 500 and 600. Errors keep a red that passes contrast on the background.

## Screens

- **Bottom bar:** Recipes, Shopping and Settings, on those three screens only. Other screens have a back arrow in the top left. The system Back button behaves as it does now.
- **Library:** title, search and add icons, one row of filter chips, photo grid. Search opens from its icon and stays open while it has text. All current filters stay in the scrolling row, with "All" first to clear them. The list layout stays, in a "…" menu.
- **Recipe:** full-width photo, title, yield and times, rating, description, ingredients, steps, "Add to shopping list", notes, cooked log, tags, original. Amounts are bold when the parser found them; otherwise the original line is shown as it is. Ingredient text is 18sp and step text 19sp, and both follow the phone's font size setting. Edit, Share text, Share file, Archive and Delete move to the "…" menu. Delete still asks first. A recipe without a photo starts at the title.
- **Shopping:** same behavior. Combined / By recipe becomes a two-part switch.
- **Add a recipe:** the link field comes first. Take a photo, Choose images, Choose a file and Paste text are rows below; Paste text opens its field in place.
- **Review, Edit, Crop, Settings and dialogs:** same layout and behavior, with the new theme, icons and spacing.

## Builder's calls, open to correction

- The screen stays on while a recipe is open on Android, and goes back to normal on leaving it.
- Library cards show total time in place of tags and cooked count. (Changed on 2026-12-23: the tags are back, under the time.) This adds the total time to the library query; the database schema doesn't change.
- The page title reads "Recipes" instead of "Parse and Parsley". The name stays on the app icon and in Settings.
- On wide windows the content stays centered with a maximum width, and the library grid adds columns.

## Must not regress

- Asking before unsaved edits or an unsaved import are discarded. This must also cover the bottom bar.
- Every screen stays clear of the status bar, navigation bar and keyboard. The recipe photo may run under the status bar only if the bar icons stay readable.
- Touch targets of at least 48dp, content descriptions on icon buttons, and text contrast of at least 4.5:1.

## Done when

- `./gradlew check` passes. UI tests that looked for old labels are updated without dropping what they check.
- Every screen has been looked at on the Pixel 9 emulator, including large font size, a long title, a recipe without a photo and an empty library.
- `docs/screenshots/` shows the new look.
