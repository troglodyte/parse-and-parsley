package com.recipeapp.app.editor

import com.recipeapp.app.detail.openableWebUrl
import com.recipeapp.core.model.Ingredient
import com.recipeapp.core.model.IngredientGroup
import com.recipeapp.core.model.Recipe
import com.recipeapp.importer.model.ImageRef
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.Quantity
import com.recipeapp.importer.model.RecipeDraft
import com.recipeapp.importer.ingredient.IngredientLineParser
import com.recipeapp.importer.model.Ingredient as DraftIngredient
import com.recipeapp.importer.model.IngredientGroup as DraftGroup

/**
 * Everything the editor can change, as plain values. Used for a new import (from a draft) and, later, for editing
 * a saved recipe (from a [Recipe]); the editor itself does not know which.
 * [heroImage] carries downloaded bytes of a new import; [heroPath] is the stored path of an existing recipe.
 */
data class RecipeForm(
    val title: String = "",
    val sourceUrl: String? = null,
    val attribution: String? = null,
    val yield: String = "",
    val prepTime: String = "",
    val cookTime: String = "",
    val totalTime: String = "",
    val description: String = "",
    val groups: List<IngredientGroup> = listOf(IngredientGroup(null, emptyList())),
    val steps: List<String> = emptyList(),
    val notes: String = "",
    val tags: List<String> = emptyList(),
    val rating: Int = 0,
    val heroImage: ImageRef? = null,
    val heroPath: String? = null,
) {
    /**
     * The save-ready draft: blank ingredient lines, steps and empty groups are dropped, and a source URL that is
     * not http(s) is dropped (it came from an imported file and would otherwise be opened later).
     */
    fun toDraft(provenance: Provenance): RecipeDraft = RecipeDraft(
        title = title.trim(),
        yield = yield.blankToNull(),
        totalTime = totalTime.blankToNull(),
        description = description.blankToNull(),
        ingredientGroups = cleanGroups().map { g -> DraftGroup(g.name?.trim()?.ifEmpty { null }, g.ingredients.map { it.toDraft() }) },
        steps = steps.map { it.trim() }.filter { it.isNotEmpty() },
        notes = listOfNotNull(notes.blankToNull()),
        sourceUrl = sourceUrl?.let(::openableWebUrl),
        heroImage = heroImage,
        provenance = provenance,
    )

    /** [base] with this form's fields applied (edit mode). Cooked events, archived flag and ids stay as they are. */
    fun applyTo(base: Recipe): Recipe = base.copy(
        title = title.trim(),
        sourceUrl = sourceUrl?.let(::openableWebUrl),
        attribution = attribution,
        yield = yield.blankToNull(),
        prepTime = prepTime.blankToNull(),
        cookTime = cookTime.blankToNull(),
        totalTime = totalTime.blankToNull(),
        description = description.blankToNull(),
        heroImage = heroPath,
        rating = rating,
        notes = notes.trim(),
        tags = tags,
        ingredientGroups = cleanGroups().map { it.copy(name = it.name?.trim()?.ifEmpty { null }) },
        steps = steps.map { it.trim() }.filter { it.isNotEmpty() },
    )

    private fun cleanGroups() = groups
        .map { g -> g.copy(ingredients = g.ingredients.filter { it.raw.isNotBlank() }) }
        .filter { it.ingredients.isNotEmpty() }

    companion object {
        fun fromDraft(d: RecipeDraft) = RecipeForm(
            title = d.title,
            sourceUrl = d.sourceUrl,
            yield = d.yield.orEmpty(),
            totalTime = d.totalTime.orEmpty(),
            description = d.description.orEmpty(),
            groups = d.ingredientGroups.map { g -> IngredientGroup(g.name, g.items.map { it.toModel() }) }
                .ifEmpty { listOf(IngredientGroup(null, emptyList())) },
            steps = d.steps,
            notes = d.notes.joinToString("\n\n"),
            heroImage = d.heroImage,
        )

        fun fromRecipe(r: Recipe) = RecipeForm(
            title = r.title, sourceUrl = r.sourceUrl, attribution = r.attribution, yield = r.yield.orEmpty(),
            prepTime = r.prepTime.orEmpty(), cookTime = r.cookTime.orEmpty(), totalTime = r.totalTime.orEmpty(),
            description = r.description.orEmpty(),
            groups = r.ingredientGroups.ifEmpty { listOf(IngredientGroup(null, emptyList())) },
            steps = r.steps, notes = r.notes, tags = r.tags, rating = r.rating, heroPath = r.heroImage,
        )
    }
}

/** Ingredient with its parsed fields from [raw]; [category] of an earlier version is kept. */
internal fun parseIngredient(raw: String, previous: Ingredient? = null): Ingredient {
    val p = IngredientLineParser.parse(raw)
    return Ingredient(raw, p.quantity?.min, p.quantity?.max, p.unit, p.name, p.preparation, previous?.category)
}

private fun DraftIngredient.toModel() = Ingredient(raw, quantity?.min, quantity?.max, unit, name, preparation)

private fun Ingredient.toDraft() = DraftIngredient(
    raw.trim(), quantityMin?.let { Quantity(it, quantityMax) }, unit, name, preparation,
)

private fun String.blankToNull(): String? = trim().ifEmpty { null }
