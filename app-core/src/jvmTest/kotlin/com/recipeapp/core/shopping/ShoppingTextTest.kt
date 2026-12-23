package com.recipeapp.core.shopping

import kotlin.test.Test
import kotlin.test.assertEquals

class ShoppingTextTest {
    private val lines = listOf(
        line("3 garlic cloves", "1"), line("4 cloves garlic", "2"), line("salt", "3"),
        line("1 cup milk", "4", checked = true),
    )

    @Test fun combinedText() = assertEquals(
        "Produce\n- Garlic: 7 cloves\n\nSpices & seasonings\n- Salt",
        shoppingText(combinedView(lines, emptyMap())),
    )

    @Test fun byRecipeTextSkipsEmptySections() = assertEquals(
        "Soup\n- 3 garlic cloves\n- 4 cloves garlic\n- salt",
        shoppingText(byRecipeView(lines + line("1 egg", "5", addition = "a2", checked = true), emptyMap())),
    )

    @Test fun everythingTickedIsEmpty() {
        val ticked = lines.map { it.copy(checked = true) }
        assertEquals("", shoppingText(combinedView(ticked, emptyMap())))
        assertEquals("", shoppingText(byRecipeView(ticked, emptyMap())))
    }
}
