package com.recipeapp.eval

import com.recipeapp.importer.model.Ingredient
import com.recipeapp.importer.model.IngredientGroup
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.RecipeDraft
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ScorerTest {
    private fun draft(
        ingredients: List<String>,
        steps: List<String> = listOf("Boil.", "Serve."),
        title: String = "Soup",
    ) = RecipeDraft(
        title = title, yield = null, totalTime = null, description = null,
        ingredientGroups = listOf(IngredientGroup(null, ingredients.map { Ingredient(it, null, null, null, null) })),
        steps = steps, notes = emptyList(), sourceUrl = null, heroImage = null, provenance = Provenance.TEXT_RULES,
    )

    private val base = listOf("1 cup flour", "2 eggs", "1 tsp salt")

    @Test
    fun identicalDraftsMatchEverything() {
        val s = Scorer.score(draft(base), draft(base))
        assertEquals(SampleScore(true, 3, 3, 0, 2, 2), s)
    }

    @Test
    fun missingIngredientLowersMatched() {
        val s = Scorer.score(draft(base), draft(base - "2 eggs"))
        assertEquals(2, s.ingredientsMatched)
        assertEquals(3, s.ingredientsExpected)
        assertEquals(0, s.extraIngredients)
    }

    @Test
    fun extraIngredientIsCounted() {
        val s = Scorer.score(draft(base), draft(base + "1 pinch pepper"))
        assertEquals(3, s.ingredientsMatched)
        assertEquals(1, s.extraIngredients)
    }

    @Test
    fun dashVariantsAreEqual() {
        val s = Scorer.score(draft(listOf("1 (8\u201110-ounce) can")), draft(listOf("1 (8-10-ounce) can")))
        assertEquals(1, s.ingredientsMatched)
        val s2 = Scorer.score(draft(listOf("1 cup half-and-half")), draft(listOf("1 cup half\u2010and\u2010half")))
        assertEquals(1, s2.ingredientsMatched)
    }

    @Test
    fun caseAndWhitespaceAreIgnored() {
        val s = Scorer.score(draft(listOf("2  Eggs")), draft(listOf("2 eggs\u00A0")))
        assertEquals(1, s.ingredientsMatched)
    }

    @Test
    fun orderMatters() {
        val s = Scorer.score(draft(listOf("a", "b")), draft(listOf("b", "a")))
        assertEquals(1, s.ingredientsMatched)
    }

    @Test
    fun stepsAndTitleAreScored() {
        val s = Scorer.score(draft(base), draft(base, steps = listOf("Boil."), title = "Other"))
        assertEquals(1, s.stepsMatched)
        assertEquals(2, s.stepsExpected)
        assertTrue(!s.titleOk)
    }
}

class TotalsTest {
    private fun draft(ing: Int, steps: Int) = RecipeDraft(
        title = "T", yield = null, totalTime = null, description = null,
        ingredientGroups = listOf(IngredientGroup(null, List(ing) { Ingredient("i$it", null, null, null, null) })),
        steps = List(steps) { "s$it" }, notes = emptyList(), sourceUrl = null, heroImage = null,
        provenance = Provenance.TEXT_RULES,
    )

    @Test
    fun sumsScores() {
        val t = Totals.of(listOf(SampleScore(true, 3, 3, 0, 2, 2), SampleScore(false, 1, 2, 1, 1, 3)))
        assertEquals(Totals(2, 4, 5, 1, 3, 5, 1), t)
    }

    @Test
    fun sampleWithNoDraftCountsExpectedAsUnmatched() {
        val missing = Scorer.scoreMissing(draft(ing = 4, steps = 3))
        assertEquals(SampleScore(false, 0, 4, 0, 0, 3), missing)
        val t = Totals.of(listOf(SampleScore(true, 2, 2, 0, 1, 1), missing))
        assertEquals(Totals(2, 2, 6, 0, 1, 4, 1), t)
    }
}
