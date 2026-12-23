package com.recipeapp.core.model

import com.recipeapp.importer.model.RecipeDraft
import com.recipeapp.importer.model.SourceKind
import com.recipeapp.importer.model.Ingredient as DraftIngredient

/**
 * Draft to a new, unsaved recipe. [RecipeDraft.totalTime] becomes the total; prep and cook stay null.
 * Notes are joined into one markdown string. The hero image bytes are stored by the repository, so [heroImage] starts null.
 */
fun RecipeDraft.toRecipe(id: String, sourceKind: SourceKind, now: Long): Recipe = Recipe(
    id = id,
    title = title,
    sourceUrl = sourceUrl,
    sourceKind = sourceKind,
    provenance = provenance,
    attribution = null,
    yield = yield,
    prepTime = null,
    cookTime = null,
    totalTime = totalTime,
    description = description,
    heroImage = null,
    rating = 0,
    notes = notes.joinToString("\n\n"),
    archived = false,
    tags = emptyList(),
    ingredientGroups = ingredientGroups.map { g -> IngredientGroup(g.name, g.items.map { it.toIngredient() }) },
    steps = steps,
    cooked = emptyList(),
    createdAt = now,
    updatedAt = now,
)

private fun DraftIngredient.toIngredient() = Ingredient(
    raw = raw,
    quantityMin = quantity?.min,
    quantityMax = quantity?.max,
    unit = unit,
    name = name,
    preparation = preparation,
)
