package com.recipeapp.importer.ingredient

import com.recipeapp.importer.model.Quantity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IngredientLineParserTest {
    private fun check(raw: String, qty: Quantity?, unit: String?, name: String, prep: String?) {
        val i = IngredientLineParser.parse(raw)
        assertEquals(raw, i.raw)
        assertEquals(qty, i.quantity)
        assertEquals(unit, i.unit)
        assertEquals(name, i.name)
        assertEquals(prep, i.preparation)
    }

    @Test fun tablespoonOil() =
        check("1 tablespoon extra-virgin olive oil", Quantity(1.0, null), "tablespoon", "extra-virgin olive oil", null)

    @Test fun mixedNumber() =
        check("1 1/2 cups canned crushed tomatoes", Quantity(1.5, null), "cup", "canned crushed tomatoes", null)

    @Test fun glyphMixedWithPreparation() = check(
        "1½ pounds sweet potatoes, scrubbed and cut into ½-inch dice",
        Quantity(1.5, null), "pound", "sweet potatoes", "scrubbed and cut into ½-inch dice",
    )

    @Test fun fractionSlashU2044() =
        check("1⁄2 cup heavy cream", Quantity(0.5, null), "cup", "heavy cream", null)

    @Test fun canWithSize() {
        val i = IngredientLineParser.parse("2 (15-ounce) cans cannellini beans, rinsed")
        assertEquals(Quantity(2.0, null), i.quantity)
        assertEquals("can", i.unit)
        assertTrue(i.name!!.contains("cannellini beans"))
        assertEquals("rinsed", i.preparation)
    }

    @Test fun rangeWithoutUnit() = check(
        "3-4 roasted beets, cut into wedges (optional)",
        Quantity(3.0, 4.0), null, "roasted beets", "cut into wedges (optional)",
    )

    @Test fun plusSumsSameUnit() = check(
        "⅛ teaspoon plus ½ teaspoon table salt, divided",
        Quantity(0.625, null), "teaspoon", "table salt", "divided",
    )

    @Test fun handful() = check("1 handful basil leaves", Quantity(1.0, null), "handful", "basil leaves", null)
    @Test fun handfulsOf() = check("2 handfuls of spinach, washed", Quantity(2.0, null), "handful", "spinach", "washed")
    @Test fun head() = check("1 head garlic, halved", Quantity(1.0, null), "head", "garlic", "halved")
    @Test fun pinchWithoutQuantity() = check("pinch cayenne", null, "pinch", "cayenne", null)

    @Test fun noQuantityNoUnit() =
        check("Salt and pepper to season", null, null, "Salt and pepper to season", null)

    @Test fun metricEquivalentDropped() = check(
        "1 lb (500 g) skinless wild salmon fillets",
        Quantity(1.0, null), "pound", "skinless wild salmon fillets", null,
    )

    @Test fun abbreviationsAndRange() =
        check("2 to 3 tbsp. butter", Quantity(2.0, 3.0), "tablespoon", "butter", null)

    @Test fun commaInsideParenthesesIsNotSplit() {
        val i = IngredientLineParser.parse("1 cup rice (long grain, rinsed), cooked")
        assertEquals("rice (long grain, rinsed)", i.name)
        assertEquals("cooked", i.preparation)
    }

    @Test fun looksLikeIngredientTrueCases() {
        listOf(
            "1 tablespoon extra-virgin olive oil",
            "1 1/2 cups canned crushed tomatoes",
            "1½ pounds sweet potatoes, scrubbed and cut into ½-inch dice",
            "1⁄2 cup heavy cream",
            "2 (15-ounce) cans cannellini beans, rinsed",
            "3-4 roasted beets, cut into wedges (optional)",
            "⅛ teaspoon plus ½ teaspoon table salt, divided",
            "pinch cayenne",
            "1 lb (500 g) skinless wild salmon fillets",
        ).forEach { assertTrue(IngredientLineParser.looksLikeIngredient(it), it) }
    }

    @Test fun looksLikeIngredientFalseCases() {
        listOf(
            "Salt and pepper to season",
            "Melt butter in a wide pot on a low flame until it foams up.",
            "Why This Recipe Works",
            "",
            "2 Stir the onions into the pot and cook until softened, about 5 minutes.",
            "350 degrees",
        ).forEach { assertFalse(IngredientLineParser.looksLikeIngredient(it), it) }
        assertNull(IngredientLineParser.parse("Why This Recipe Works").quantity)
    }

    @Test fun numberedStepsAreNotIngredients() {
        assertFalse(IngredientLineParser.looksLikeIngredient("1. Heat the oil"))
        assertFalse(IngredientLineParser.looksLikeIngredient("2) Stir well"))
    }

    @Test fun capitalisedBareNumberIngredientsAccepted() {
        listOf("2 Eggs", "3 Roma tomatoes", "1 Granny Smith apple", "2 Large Eggs")
            .forEach { assertTrue(IngredientLineParser.looksLikeIngredient(it), it) }
    }

    @Test fun hyphenatedMixedNumber() =
        check("1-1/2 cups flour", Quantity(1.5, null), "cup", "flour", null)

    @Test fun veryLongDigitRunDoesNotThrow() {
        assertFalse(IngredientLineParser.looksLikeIngredient("1".repeat(30) + " things"))
    }
}
