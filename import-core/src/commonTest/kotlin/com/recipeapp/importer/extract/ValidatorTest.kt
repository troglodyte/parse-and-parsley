package com.recipeapp.importer.extract

import com.recipeapp.importer.model.Ingredient
import com.recipeapp.importer.model.IngredientGroup
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.RecipeDraft
import com.recipeapp.importer.model.Warning
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ValidatorTest {
    private fun ing(name: String?) = Ingredient("raw $name", null, null, name, null)

    private fun draft(
        title: String = "Pancakes",
        ingredients: List<Ingredient> = listOf(ing("flour")),
        steps: List<String> = listOf("Mix."),
    ) = RecipeDraft(title, null, null, null, listOf(IngredientGroup(null, ingredients)), steps, emptyList(), null, null, Provenance.TEXT_RULES)

    @Test fun cleanDraftPasses() {
        val r = Validator.check(draft(), emptyList())
        assertTrue(r.passed); assertEquals(emptyList(), r.warnings); assertEquals(1.0, r.parsedIngredientRatio)
    }

    @Test fun noIngredientsFails() = assertFalse(Validator.check(draft(ingredients = emptyList()), emptyList()).passed)

    @Test fun blankTitleAndNoStepsFails() {
        val r = Validator.check(draft(title = " ", steps = emptyList()), emptyList())
        assertFalse(r.passed)
        assertTrue(Warning.NO_TITLE in r.warnings && Warning.NO_STEPS in r.warnings)
    }

    @Test fun noStepsIsOnlyAWarning() {
        val r = Validator.check(draft(steps = emptyList()), emptyList())
        assertTrue(r.passed); assertEquals(listOf(Warning.NO_STEPS), r.warnings)
    }

    @Test fun blankTitleWithStepsPassesWithWarning() {
        val r = Validator.check(draft(title = ""), emptyList())
        assertTrue(r.passed); assertEquals(listOf(Warning.NO_TITLE), r.warnings)
    }

    @Test fun lowParseRatioFails() {
        val r = Validator.check(draft(ingredients = listOf(ing("a"), ing(null), ing(null))), emptyList())
        assertFalse(r.passed); assertTrue(Warning.LOW_PARSE_RATIO in r.warnings)
    }

    @Test fun parseRatioAtSixtyPercentPasses() {
        val r = Validator.check(draft(ingredients = listOf(ing("a"), ing("b"), ing("c"), ing(null), ing(null))), emptyList())
        assertTrue(r.passed); assertEquals(0.6, r.parsedIngredientRatio)
    }

    @Test fun unexplainedLinesOfFourWordsAreListedButPass() {
        val r = Validator.check(draft(), listOf("one two three", "this is a stray line"))
        assertTrue(r.passed)
        assertEquals(listOf(Warning.UNEXPLAINED_TEXT), r.warnings)
        assertEquals(listOf("this is a stray line"), r.unexplained)
    }

    @Test fun stepGapMarkerBecomesWarningAndIsNotUnexplained() {
        val r = Validator.check(draft(), listOf("<<step-gap>>"))
        assertTrue(r.passed); assertEquals(listOf(Warning.STEP_NUMBER_GAP), r.warnings); assertEquals(emptyList(), r.unexplained)
    }
}
