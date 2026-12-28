package com.recipeapp.core.model

import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.SourceKind

/** [heroImage] is a path relative to the image store root. [rating] is 0 (unrated) to 5. [notes] is markdown. */
data class Recipe(
    val id: String,
    val title: String,
    val sourceUrl: String?,
    val sourceKind: SourceKind,
    val provenance: Provenance,
    val attribution: String?,
    val yield: String?,
    val prepTime: String?,
    val cookTime: String?,
    val totalTime: String?,
    val description: String?,
    val heroImage: String?,
    val rating: Int,
    val notes: String,
    val archived: Boolean,
    val tags: List<String>,
    val ingredientGroups: List<IngredientGroup>,
    val steps: List<String>,
    val cooked: List<CookedEvent>,
    val createdAt: Long,
    val updatedAt: Long,
    /** The photos in the notes, in order: paths like [heroImage], which is not among them. */
    val photos: List<String> = emptyList(),
) {
    /** Every picture to show at the top of the recipe: the main image, then the photos in the notes. */
    val pictures: List<String> get() = listOfNotNull(heroImage) + photos
}

data class IngredientGroup(val name: String?, val ingredients: List<Ingredient>)

/** [raw] is always the original text; [quantityMax] is non-null only for ranges. */
data class Ingredient(
    val raw: String,
    val quantityMin: Double? = null,
    val quantityMax: Double? = null,
    val unit: String? = null,
    val name: String? = null,
    val preparation: String? = null,
    val category: String? = null,
)

data class CookedEvent(val id: String, val cookedAt: Long, val note: String?)

/**
 * What the library list shows. [heroImage] is the first photo in the notes when there is no main image. [searchText] is every ingredient line, for text search only.
 */
data class RecipeSummary(
    val id: String,
    val title: String,
    val heroImage: String?,
    val rating: Int,
    val archived: Boolean,
    val sourceKind: SourceKind,
    val tags: List<String>,
    val cookedCount: Int,
    val lastCookedAt: Long?,
    val createdAt: Long,
    val updatedAt: Long,
    val searchText: String,
    /** As stored, so it may be blank. */
    val totalTime: String?,
)

data class ImportRecord(
    val id: String,
    val recipeId: String,
    val kind: SourceKind,
    val sourceUrl: String?,
    val snapshotText: String?,
    /** Paths relative to the image store root. */
    val snapshotFiles: List<String>,
    val createdAt: Long,
)

/** What to keep of the original source when a draft is saved. [files] maps a file name to its bytes. */
data class ImportSnapshot(
    val kind: SourceKind,
    val sourceUrl: String?,
    val text: String?,
    val files: Map<String, ByteArray> = emptyMap(),
)
