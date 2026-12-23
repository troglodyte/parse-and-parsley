package com.recipeapp.eval

/** Sums of [SampleScore]s over a set of samples. */
data class Totals(
    val samples: Int,
    val ingredientsMatched: Int,
    val ingredientsExpected: Int,
    val extraIngredients: Int,
    val stepsMatched: Int,
    val stepsExpected: Int,
    val titlesOk: Int,
) {
    fun format() =
        "ingredients $ingredientsMatched/$ingredientsExpected (+$extraIngredients) | " +
            "steps $stepsMatched/$stepsExpected | titles $titlesOk/$samples"

    companion object {
        fun of(scores: List<SampleScore>) = Totals(
            scores.size,
            scores.sumOf { it.ingredientsMatched },
            scores.sumOf { it.ingredientsExpected },
            scores.sumOf { it.extraIngredients },
            scores.sumOf { it.stepsMatched },
            scores.sumOf { it.stepsExpected },
            scores.count { it.titleOk },
        )
    }
}
