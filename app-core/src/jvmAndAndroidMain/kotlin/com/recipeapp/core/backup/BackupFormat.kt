package com.recipeapp.core.backup

import com.recipeapp.core.data.CategoryCorrection
import com.recipeapp.core.data.StoredShoppingLine
import com.recipeapp.core.model.CookedEvent
import com.recipeapp.core.model.ImportRecord
import com.recipeapp.core.model.Ingredient
import com.recipeapp.core.model.IngredientGroup
import com.recipeapp.core.model.Recipe
import com.recipeapp.core.shopping.ShoppingLine
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.SourceKind
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Format version 1. Changing what any of these mean needs a new version. Adding an optional field does not: an app
// from before it was added restores everything else.

internal const val FORMAT = "parse-and-parsley-backup"
internal const val VERSION = 1
internal const val MANIFEST_ENTRY = "manifest.json"
internal const val SHOPPING_ENTRY = "shopping.json"
internal const val RECIPE_DIR = "recipes/"
internal const val FILE_DIR = "files/"

internal val backupJson = Json {
    ignoreUnknownKeys = true
    // An odd quantity must not make the whole library impossible to back up.
    allowSpecialFloatingPointValues = true
}

/** Size caps. A backup over any of them is neither written nor read. */
internal data class BackupLimits(
    val manifestBytes: Long = MAX_MANIFEST_BYTES,
    val jsonBytes: Long = MAX_JSON_BYTES,
    val fileBytes: Long = MAX_FILE_BYTES,
    val totalBytes: Long = MAX_TOTAL_BYTES,
    val entries: Int = MAX_ENTRIES,
)

private const val MB = 1024L * 1024
internal const val MAX_MANIFEST_BYTES = MB
internal const val MAX_JSON_BYTES = 16 * MB
internal const val MAX_FILE_BYTES = 200 * MB
internal const val MAX_TOTAL_BYTES = 4096 * MB
internal const val MAX_ENTRIES = 200_000

private val UUID = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")

internal fun isRecipeId(id: String) = UUID.matches(id)

/** Whether [path] names a file inside the folder of recipe [id], with nothing that could lead out of it. No line breaks: the
 * database keeps an import's paths one per line. */
internal fun isRecipePath(path: String, id: String): Boolean {
    val segments = path.split('/')
    return segments.size >= 2 && segments[0] == id &&
        segments.none { it.isEmpty() || it == "." || it == ".." || '\\' in it || it.any(Char::isISOControl) }
}

@Serializable
internal data class ManifestDto(val format: String, val version: Int, val createdAt: Long, val recipes: Int)

@Serializable
internal data class IngredientDto(
    val raw: String,
    val quantityMin: Double? = null,
    val quantityMax: Double? = null,
    val unit: String? = null,
    val name: String? = null,
    val preparation: String? = null,
    val category: String? = null,
)

@Serializable
internal data class GroupDto(val name: String? = null, val ingredients: List<IngredientDto>)

@Serializable
internal data class CookedDto(val id: String, val cookedAt: Long, val note: String? = null)

@Serializable
internal data class ImportDto(
    val id: String,
    val kind: String,
    val sourceUrl: String? = null,
    val snapshotText: String? = null,
    val snapshotFiles: List<String>,
    val createdAt: Long,
)

@Serializable
internal data class RecipeDto(
    val id: String,
    val title: String,
    val sourceUrl: String? = null,
    val sourceKind: String,
    val provenance: String,
    val attribution: String? = null,
    val yield: String? = null,
    val prepTime: String? = null,
    val cookTime: String? = null,
    val totalTime: String? = null,
    val description: String? = null,
    val heroImage: String? = null,
    val rating: Int,
    val notes: String,
    val archived: Boolean,
    val tags: List<String>,
    val ingredientGroups: List<GroupDto>,
    val steps: List<String>,
    val cooked: List<CookedDto>,
    val createdAt: Long,
    val updatedAt: Long,
    val importRecord: ImportDto? = null,
    val photos: List<String> = emptyList(),
) {
    /** Throws [IllegalArgumentException] for a value this version of the app doesn't know. */
    fun toModel(): Pair<Recipe, ImportRecord?> {
        require(rating in 0..5) { "rating $rating" }
        val recipe = Recipe(
            id, title, sourceUrl, SourceKind.valueOf(sourceKind), Provenance.valueOf(provenance), attribution,
            yield, prepTime, cookTime, totalTime, description, heroImage, rating, notes, archived, tags,
            ingredientGroups.map { g ->
                IngredientGroup(
                    g.name,
                    g.ingredients.map {
                        Ingredient(it.raw, it.quantityMin, it.quantityMax, it.unit, it.name, it.preparation, it.category)
                    },
                )
            },
            steps, cooked.map { CookedEvent(it.id, it.cookedAt, it.note) }, createdAt, updatedAt, photos,
        )
        val record = importRecord?.let {
            ImportRecord(it.id, id, SourceKind.valueOf(it.kind), it.sourceUrl, it.snapshotText, it.snapshotFiles, it.createdAt)
        }
        return recipe to record
    }
}

internal fun Recipe.toDto(record: ImportRecord?) = RecipeDto(
    id, title, sourceUrl, sourceKind.name, provenance.name, attribution, yield, prepTime, cookTime, totalTime,
    description, heroImage, rating, notes, archived, tags,
    ingredientGroups.map { g ->
        GroupDto(
            g.name,
            g.ingredients.map {
                IngredientDto(it.raw, it.quantityMin, it.quantityMax, it.unit, it.name, it.preparation, it.category)
            },
        )
    },
    steps, cooked.map { CookedDto(it.id, it.cookedAt, it.note) }, createdAt, updatedAt,
    record?.let { ImportDto(it.id, it.kind.name, it.sourceUrl, it.snapshotText, it.snapshotFiles, it.createdAt) },
    photos,
)

/** Every file the recipe or its import record refers to. */
internal fun referencedFiles(recipe: Recipe, record: ImportRecord?): Set<String> =
    (recipe.pictures + record?.snapshotFiles.orEmpty()).toSet()

@Serializable
internal data class LineDto(
    val id: String,
    val additionId: String? = null,
    val recipeId: String? = null,
    val recipeTitle: String? = null,
    val raw: String,
    val checked: Boolean,
    val sortKey: Long,
    val updatedAt: Long,
) {
    fun toModel() =
        StoredShoppingLine(ShoppingLine(id, additionId, recipeId, recipeTitle, raw, checked), sortKey, updatedAt)
}

/** [category] is not checked: the app ignores one it doesn't know. */
@Serializable
internal data class CorrectionDto(val ingredientKey: String, val category: String, val updatedAt: Long) {
    fun toModel() = CategoryCorrection(ingredientKey, category, updatedAt)
}

@Serializable
internal data class ShoppingDto(val lines: List<LineDto>, val corrections: List<CorrectionDto>)

internal fun StoredShoppingLine.toDto() = with(line) {
    LineDto(id, additionId, recipeId, recipeTitle, raw, checked, sortKey, updatedAt)
}

internal fun CategoryCorrection.toDto() = CorrectionDto(ingredientKey, category, updatedAt)
