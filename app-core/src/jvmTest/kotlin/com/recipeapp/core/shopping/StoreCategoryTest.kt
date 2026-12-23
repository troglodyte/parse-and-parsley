package com.recipeapp.core.shopping

import com.recipeapp.core.shopping.StoreCategory.*
import kotlin.test.Test
import kotlin.test.assertEquals

class StoreCategoryTest {
    private fun guess(raw: String) = guessCategory(cleanLine(raw))

    @Test fun labelsInOrder() = assertEquals(
        listOf(
            "Produce", "Meat & seafood", "Dairy & eggs", "Bakery", "Canned & jarred", "Pasta, rice & beans",
            "Baking", "Spices & seasonings", "Oils & condiments", "Frozen", "Drinks", "Other",
        ),
        StoreCategory.entries.map { it.label },
    )

    @Test fun guesses() {
        mapOf(
            "chicken broth" to CANNED, "ground beef" to MEAT, "ground ginger" to SPICES, "dried thyme" to SPICES,
            "peanut butter" to CONDIMENTS, "bell pepper" to PRODUCE, "sherry vinegar" to CONDIMENTS,
            "xyzzy" to OTHER, "1 can tomatoes" to CANNED, "frozen peas" to FROZEN, "thyme" to PRODUCE,
            "sparkling water" to DRINKS, "potato water" to OTHER, "eggplant" to PRODUCE, "cream of tartar" to BAKING,
            // A later or longer word must not take these to the wrong aisle.
            "dry white wine for the broth" to DRINKS, "red wine vinegar" to CONDIMENTS, "cocoa powder" to BAKING,
            "celery seed" to SPICES, "cream of mushroom soup" to CANNED,
        ).forEach { (raw, category) -> assertEquals(category, guess(raw), raw) }
    }

    @Test fun everyCorpusIngredientHasACategory() {
        val missing = corpusLines().filter { (_, raw) ->
            val clean = cleanLine(raw)
            val water = clean.nameKey == "water" || clean.nameKey.endsWith(" water")
            clean.understood && !water && guessCategory(clean) == OTHER
        }
        assertEquals(emptyList(), missing, "lines without a category")
    }

    @Test
    fun `crushed red pepper is a spice and dried fruit is not`() {
        assertEquals(StoreCategory.SPICES, guessCategory(cleanLine("1/2 teaspoon crushed red pepper")))
        assertEquals(StoreCategory.PRODUCE, guessCategory(cleanLine("2 red peppers")))
        assertEquals(StoreCategory.BAKING, guessCategory(cleanLine("1 cup dried cranberries")))
        assertEquals(StoreCategory.MEAT, guessCategory(cleanLine("1 pound minced beef")))
    }
}
