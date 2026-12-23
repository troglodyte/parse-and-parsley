package com.recipeapp.importer.ai

import com.recipeapp.importer.model.IngredientGroup
import com.recipeapp.importer.model.RecipeDraft

/** Combines drafts extracted from consecutive chunks of one source into one draft. */
object DraftMerger {
    /** Null when no part has a title. Ingredients, steps and notes keep chunk order; exact repeats are dropped. */
    fun merge(parts: List<RecipeDraft>): RecipeDraft? {
        val first = parts.firstOrNull { it.title.isNotBlank() } ?: return null
        val groups = mutableListOf<IngredientGroup>()
        for (g in parts.flatMap { it.ingredientGroups }) {
            val last = groups.lastOrNull()
            // A chunk boundary inside a group: the next chunk repeats its name or continues unnamed.
            if (last != null && (g.name == last.name || g.name == null)) {
                groups[groups.lastIndex] = last.copy(items = last.items + g.items)
            } else {
                groups += g
            }
        }
        return first.copy(
            yield = first.yield ?: parts.firstNotNullOfOrNull { it.yield },
            totalTime = first.totalTime ?: parts.firstNotNullOfOrNull { it.totalTime },
            ingredientGroups = groups.map { g -> g.copy(items = g.items.distinctBy { it.raw }) }.filter { it.items.isNotEmpty() },
            steps = parts.flatMap { it.steps }.distinct(),
            notes = parts.flatMap { it.notes }.distinct(),
        )
    }
}
