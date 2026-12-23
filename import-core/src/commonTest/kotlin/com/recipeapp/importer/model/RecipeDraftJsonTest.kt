package com.recipeapp.importer.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class RecipeDraftJsonTest {
    @Test
    fun roundTripsThroughJson() {
        val original = RecipeDraft(
            title = "Garlic Aioli Chicken",
            yield = "Serves 4",
            totalTime = "45 minutes",
            description = null,
            ingredientGroups = listOf(
                IngredientGroup(
                    name = "For the aioli",
                    items = listOf(
                        Ingredient(
                            raw = "3 to 4 garlic cloves, minced",
                            quantity = Quantity(3.0, 4.0),
                            unit = null,
                            name = "garlic cloves",
                            preparation = "minced",
                        ),
                    ),
                ),
            ),
            steps = listOf("Whisk the aioli.", "Roast the chicken."),
            notes = emptyList(),
            sourceUrl = null,
            heroImage = null,
            provenance = Provenance.STRUCTURED_DATA,
        )

        val json = Json.encodeToString(original)
        val decoded = Json.decodeFromString<RecipeDraft>(json)

        assertEquals(original, decoded)
    }
}
