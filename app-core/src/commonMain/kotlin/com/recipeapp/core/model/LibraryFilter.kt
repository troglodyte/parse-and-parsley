package com.recipeapp.core.model

import com.recipeapp.importer.model.SourceKind

/**
 * [cooked]: true = cooked at least once, false = never cooked, null = either.
 * [archived]: false shows the active library, true shows only archived recipes.
 * [tags]: a recipe must have every listed tag.
 */
data class LibraryFilter(
    val query: String = "",
    val tags: Set<String> = emptySet(),
    val minRating: Int = 0,
    val cooked: Boolean? = null,
    val archived: Boolean = false,
    val sourceKinds: Set<SourceKind> = emptySet(),
) {
    fun matches(s: RecipeSummary): Boolean {
        if (s.archived != archived) return false
        if (s.rating < minRating) return false
        if (cooked != null && (s.cookedCount > 0) != cooked) return false
        if (sourceKinds.isNotEmpty() && s.sourceKind !in sourceKinds) return false
        if (tags.isNotEmpty() && !tags.all { t -> s.tags.any { it.equals(t, ignoreCase = true) } }) return false
        val q = query.trim()
        if (q.isEmpty()) return true
        return q.split(Regex("\\s+")).all { word ->
            s.title.contains(word, ignoreCase = true) ||
                s.searchText.contains(word, ignoreCase = true) ||
                s.tags.any { it.contains(word, ignoreCase = true) }
        }
    }
}
