package com.recipeapp.core.markdown

import com.recipeapp.core.model.Ingredient
import com.recipeapp.core.model.IngredientGroup
import com.recipeapp.core.model.Recipe
import com.recipeapp.core.model.toRecipe
import com.recipeapp.importer.ingredient.IngredientLineParser
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.RecipeDraft
import com.recipeapp.importer.model.SourceKind

/**
 * Round-trip equality: everything must match exactly, except that each ingredient's parsed fields are
 * replaced by a fresh parse of its raw text (the codec only stores raw), and ids, timestamps, provenance,
 * source kind, hero path and ingredient category (not stored in Markdown) are neutralised.
 */
fun canonical(r: Recipe): Recipe = r.copy(
    id = "", provenance = Provenance.MARKDOWN, sourceKind = SourceKind.MARKDOWN, heroImage = null, createdAt = 0, updatedAt = 0,
    cooked = r.cooked.map { it.copy(id = "") },
    ingredientGroups = r.ingredientGroups.filter { it.name != null || it.ingredients.isNotEmpty() }.map { g ->
        IngredientGroup(
            g.name,
            g.ingredients.map {
                val p = IngredientLineParser.parse(it.raw)
                Ingredient(p.raw, p.quantity?.min, p.quantity?.max, p.unit, p.name, p.preparation)
            },
        )
    },
)

fun recipeOf(draft: RecipeDraft, id: String = "r1"): Recipe = draft.toRecipe(id, SourceKind.WEB, 1_000)

fun reimport(recipe: Recipe, images: Map<String, ByteArray> = emptyMap()): Recipe {
    var n = 0
    return MarkdownCodec.import(MarkdownCodec.export(recipe, withImage = false), images).toRecipe("r1", SourceKind.WEB, 1_000) { "c${n++}" }
}

/** Smallest PNG header that declares the given size: enough for [com.recipeapp.core.files.ImageHeader]. */
fun pngHeader(w: Int, h: Int): ByteArray =
    byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13, 0x49, 0x48, 0x44, 0x52) +
        java.nio.ByteBuffer.allocate(8).putInt(w).putInt(h).array() + byteArrayOf(8, 6, 0, 0, 0)
