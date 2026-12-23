package com.recipeapp.importer.extract

import com.recipeapp.importer.model.ConfidenceReport
import com.recipeapp.importer.model.RecipeDraft
import com.recipeapp.importer.model.Warning

object Validator {
    const val STEP_GAP_MARKER = "<<step-gap>>"
    private const val MIN_PARSE_RATIO = 0.6
    private const val UNEXPLAINED_MIN_WORDS = 4

    fun check(draft: RecipeDraft, leftovers: List<String>): ConfidenceReport {
        val ingredients = draft.ingredientGroups.flatMap { it.items }
        val ratio = if (ingredients.isEmpty()) 0.0 else ingredients.count { it.name != null }.toDouble() / ingredients.size
        val unexplained = leftovers.filter { it != STEP_GAP_MARKER && it.trim().split(Regex("\\s+")).size >= UNEXPLAINED_MIN_WORDS }

        val titleBlank = draft.title.isBlank()
        val warnings = buildList {
            if (titleBlank) add(Warning.NO_TITLE)
            if (draft.steps.isEmpty() && ingredients.isNotEmpty()) add(Warning.NO_STEPS)
            if (ingredients.isNotEmpty() && ratio < MIN_PARSE_RATIO) add(Warning.LOW_PARSE_RATIO)
            if (unexplained.isNotEmpty()) add(Warning.UNEXPLAINED_TEXT)
            if (STEP_GAP_MARKER in leftovers) add(Warning.STEP_NUMBER_GAP)
        }
        val passed = ingredients.isNotEmpty() &&
            !(titleBlank && draft.steps.isEmpty()) &&
            Warning.LOW_PARSE_RATIO !in warnings
        return ConfidenceReport(passed, warnings, unexplained, ratio)
    }
}
