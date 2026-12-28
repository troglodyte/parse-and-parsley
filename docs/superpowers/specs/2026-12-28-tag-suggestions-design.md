# Tag suggestions

Status: approved 2026-12-28.

**Why:** retyping a tag is slow, and a slightly different spelling makes a second tag.

**What:** while a tag is typed, a dropdown underneath the text box lists matching tags to tap.
It is on the recipe page ("Add a tag") and in the editor used by Edit and import review ("Tags (comma separated)").

- Up to five, from the first letter, ignoring case and a leading `#`. Tags that start with the text come first, then tags where a later word does.
- Suggestions are the tags in use on any recipe, archived ones included. Tags the recipe already has are left out.
- On the recipe page a tap adds the tag and clears the box. In the editor it completes the tag at the cursor and adds a comma.
- With no match nothing shows, and new tags work as before.

**Approaches:** a row of chips above the box was proposed; the user chose a dropdown underneath.
A floating popup would move above the box when the keyboard leaves no room, so the list is part of the page and scrolls into view.

**Plan:** `RecipeRepository.tagsInUse()`; matching, completion and the list in `app/ui/TagSuggestions.kt`; then both boxes.
