package com.recipeapp.eval

import com.recipeapp.importer.model.RecipeDraft

data class SampleScore(
    val titleOk: Boolean,
    val ingredientsMatched: Int,
    val ingredientsExpected: Int,
    val extraIngredients: Int,
    val stepsMatched: Int,
    val stepsExpected: Int,
) {
    val perfect get() = titleOk && ingredientsMatched == ingredientsExpected && extraIngredients == 0 && stepsMatched == stepsExpected
}

/**
 * Compares a draft with the expected one. Ingredients (all groups flattened, group names not scored)
 * and steps are matched as ordered sequences: the match count is the longest common subsequence of
 * normalised lines, so one missing line costs one match instead of shifting everything after it.
 */
object Scorer {
    fun score(expected: RecipeDraft, actual: RecipeDraft): SampleScore {
        val expIng = expected.ingredientGroups.flatMap { g -> g.items.map { normalise(it.raw) } }
        val actIng = actual.ingredientGroups.flatMap { g -> g.items.map { normalise(it.raw) } }
        val ingMatched = lcs(expIng, actIng)
        val expSteps = expected.steps.map(::normalise)
        val actSteps = actual.steps.map(::normalise)
        return SampleScore(
            titleOk = normalise(expected.title) == normalise(actual.title),
            ingredientsMatched = ingMatched,
            ingredientsExpected = expIng.size,
            extraIngredients = actIng.size - ingMatched,
            stepsMatched = lcs(expSteps, actSteps),
            stepsExpected = expSteps.size,
        )
    }

    /** Score for an expected recipe the chain produced no draft for: nothing matched. */
    fun scoreMissing(expected: RecipeDraft) = SampleScore(
        titleOk = false,
        ingredientsMatched = 0,
        ingredientsExpected = expected.ingredientGroups.sumOf { it.items.size },
        extraIngredients = 0,
        stepsMatched = 0,
        stepsExpected = expected.steps.size,
    )

    /** Lower-case, all dash variants to `-`, whitespace (incl. no-break) collapsed. */
    fun normalise(s: String): String =
        s.replace(Regex("[\\u2010-\\u2015\\u2212]"), "-")
            .replace('\u00A0', ' ')
            .trim().replace(Regex("\\s+"), " ")
            .lowercase()

    private fun lcs(a: List<String>, b: List<String>): Int {
        var prev = IntArray(b.size + 1)
        for (x in a) {
            val cur = IntArray(b.size + 1)
            for (j in b.indices) cur[j + 1] = if (x == b[j]) prev[j] + 1 else maxOf(prev[j + 1], cur[j])
            prev = cur
        }
        return prev[b.size]
    }
}
