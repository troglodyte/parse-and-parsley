package com.recipeapp.core.shopping

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShoppingViewsTest {
    private fun combined(vararg lines: ShoppingLine, overrides: Map<String, String> = emptyMap()) =
        combinedView(lines.toList(), overrides)

    private fun List<ListEntry>.summary() = map { it.name to it.amount }

    @Test fun tickedAndUntickedStayApart() {
        val view = combined(line("3 garlic cloves", "1", checked = true), line("4 cloves garlic", "2"))
        assertEquals(listOf("Produce"), view.sections.map { it.title })
        assertEquals(listOf("Garlic" to "4 cloves"), view.sections.single().entries.summary())
        assertEquals(listOf("Garlic" to "3 cloves"), view.done.summary())
    }

    @Test fun headsAndClovesOfGarlicShareARowButAreNotAddedUp() = assertEquals(
        listOf("Garlic" to "3 cloves + 1 head"),
        combined(line("3 garlic cloves", "1"), line("1 head garlic", "2")).sections.single().entries.summary(),
    )

    @Test fun mergedEntryKeepsItsLinesAndSaysSome() {
        val a = line("2 cups spinach", "1")
        val b = line("spinach", "2")
        val entry = combined(a, b).sections.single().entries.single()
        assertEquals("2 cups + some", entry.amount)
        assertEquals(listOf(a, b), entry.lines)
        assertEquals("spinach", entry.nameKey)
        assertNull(entry.recipeTitle)
        assertNull(combined(line("salt", "1"), line("salt", "2")).sections.single().entries.single().amount)
    }

    @Test fun doneEntriesMergeWithEachOther() {
        val view = combined(line("1 onion", "1", checked = true), line("2 onions", "2", checked = true))
        assertEquals(emptyList(), view.sections)
        assertEquals(listOf("Onion" to "3"), view.done.summary())
    }

    @Test fun doneIsInStoreOrder() = assertEquals(
        listOf("Onion", "Milk"),
        combined(line("1 cup milk", checked = true), line("1 onion", checked = true)).done.map { it.name },
    )

    @Test fun canAndFreshStayApart() {
        val entries = combined(line("1 can tomatoes"), line("2 tomatoes")).sections.flatMap { it.entries }
        assertEquals(listOf("Tomatoes" to "2", "Tomatoes" to "1 can"), entries.summary())
    }

    @Test fun sizesStayApartAndShow() {
        val entries = combined(
            line("1 (15-ounce) can cannellini beans", "1"), line("1 can (28 ounces) cannellini beans", "2"),
            line("1 can (15 ounces) cannellini beans", "3"),
        ).sections.single().entries
        assertEquals(
            listOf("Cannellini beans (15-ounce)" to "2 cans", "Cannellini beans (28-ounce)" to "1 can"),
            entries.summary(),
        )
    }

    @Test fun butterSitsBesideUnsaltedButter() {
        val section = combined(
            line("1 cup milk"), line("4 tablespoons unsalted butter"), line("1 egg"),
            line("1 cup heavy cream"), line("1 tablespoon butter"),
        ).sections.single()
        assertEquals("Dairy & eggs", section.title)
        assertNull(section.additionId)
        assertEquals(
            listOf("Butter", "Unsalted butter", "Heavy cream", "Egg", "Milk"),
            section.entries.map { it.name },
        )
    }

    @Test fun categoriesComeInStoreOrder() = assertEquals(
        listOf("Produce", "Dairy & eggs", "Drinks"),
        combined(line("1 cup wine"), line("1 cup milk"), line("1 leek")).sections.map { it.title },
    )

    @Test fun identicalUnclearLinesStayTwoEntries() {
        val raw = "Salt and pepper to season"
        val view = combined(line(raw, "1"), line(raw, "2"))
        val entries = view.sections.flatMap { it.entries }
        assertEquals(listOf(raw to null, raw to null), entries.summary())
    }

    @Test fun overrideBeatsGuessAndUnknownNameDoesNot() {
        val egg = line("1 egg")
        fun title(category: String) = combined(egg, overrides = mapOf("egg" to category)).sections.single().title
        assertEquals("Frozen", title(StoreCategory.FROZEN.name))
        assertEquals("Dairy & eggs", title("NOT_A_CATEGORY"))
        val byRecipe = byRecipeView(listOf(egg), mapOf("egg" to StoreCategory.FROZEN.name))
        assertEquals(StoreCategory.FROZEN, byRecipe.sections.single().entries.single().category)
    }

    @Test fun byRecipeSections() {
        val view = byRecipeView(
            listOf(
                line("salt", "h", addition = null),
                line("1 leek, sliced", "1", addition = "a1"),
                line("1 egg", "2", addition = "a1"),
                line("1 leek, sliced", "3", addition = "a2"),
                line("1 egg", "4", addition = "a3", title = "Cake", checked = true),
                line("milk", "h2", addition = null, checked = true),
            ),
            emptyMap(),
        )
        assertEquals(listOf("Soup", "Soup", "Cake", "Added by hand"), view.sections.map { it.title })
        assertEquals(listOf("a1", "a2", "a3", null), view.sections.map { it.additionId })
        assertEquals(listOf("1 leek, sliced" to null, "1 egg" to null), view.sections[0].entries.summary())
        assertEquals(emptyList(), view.sections[2].entries)
        assertTrue(view.sections.flatMap { it.entries }.all { it.recipeTitle == null })
        assertEquals(listOf("1 egg" to "Cake", "milk" to null), view.done.map { it.name to it.recipeTitle })
    }

    @Test fun noAddedByHandSectionWhenNothingIsUnticked() = assertEquals(
        emptyList(), byRecipeView(listOf(line("salt", addition = null, checked = true)), emptyMap()).sections,
    )

    @Test fun nothingIsLost() {
        val lines = corpusLines().mapIndexed { i, (file, raw) ->
            val addition = if (i % 11 == 0) null else file
            line(raw, id = "l$i", addition = addition, title = file, checked = i % 3 == 0)
        }
        listOf(combinedView(lines, emptyMap()), byRecipeView(lines, emptyMap())).forEach { view ->
            val open = view.sections.flatMap { it.entries }.flatMap { it.lines }
            val done = view.done.flatMap { it.lines }
            assertEquals(lines.map { it.id }.sorted(), (open + done).map { it.id }.sorted())
            assertTrue(open.none { it.checked } && done.all { it.checked })
        }
    }
}
