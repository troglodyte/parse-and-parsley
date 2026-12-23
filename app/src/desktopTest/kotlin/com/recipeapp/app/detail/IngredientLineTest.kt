package com.recipeapp.app.detail

import androidx.compose.ui.text.font.FontWeight
import com.recipeapp.core.model.Ingredient
import kotlin.test.Test
import kotlin.test.assertEquals

class IngredientLineTest {
    private fun line(raw: String, name: String?, quantity: Double? = 1.0) = Ingredient(raw, quantityMin = quantity, name = name)

    @Test fun theAmountEndsWhereTheNameStarts() {
        assertEquals(8, amountLength(line("2 pounds ripe tomatoes, halved", "ripe tomatoes", 2.0)))
        assertEquals(5, amountLength(line("½ cup basil leaves", "basil leaves", 0.5)))
        assertEquals(16, amountLength(line("1 (14-ounce) can tomatoes", "tomatoes")))
        assertEquals(6, amountLength(line("2 cups Flour", "flour", 2.0)))
    }

    @Test fun anUnknownAmountIsZero() {
        assertEquals(0, amountLength(line("salt to taste", "salt", quantity = null)))
        assertEquals(0, amountLength(line("2 cups of something", null)))
        assertEquals(0, amountLength(line("2 cups of something", " ")))
        assertEquals(0, amountLength(line("2 cups flour", "sugar")))
        assertEquals(0, amountLength(line("about 2 cups flour", "flour")))
        assertEquals(0, amountLength(line("1 generous and heaping tablespoon flour", "flour")))
        assertEquals(0, amountLength(line("", "flour")))
    }

    @Test fun theWholeLineIsShownWithOnlyTheAmountBold() {
        val lines = listOf(
            line("2 pounds ripe tomatoes, halved", "ripe tomatoes"), line("salt to taste", "salt", quantity = null),
            line("3 of those", null), line("2 cups flour", "flour"), line("1 egg plus 1 egg yolk", "egg"),
        )
        for (ingredient in lines) assertEquals(ingredient.raw, ingredientText(ingredient).text)

        val bold = ingredientText(lines.first()).spanStyles.single()
        assertEquals(FontWeight.SemiBold, bold.item.fontWeight)
        assertEquals("2 pounds", lines.first().raw.substring(bold.start, bold.end))
        assertEquals(emptyList(), ingredientText(lines[1]).spanStyles)
    }
}
