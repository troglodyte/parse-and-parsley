package com.recipeapp.importer.extract

import com.recipeapp.importer.ingredient.IngredientLineParser
import com.recipeapp.importer.model.ImageRef
import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.model.IngredientGroup
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.RecipeDraft
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Extracts a draft from schema.org `Recipe` JSON-LD blocks; null when none is present. */
class StructuredDataExtractor : Extractor {
    override fun extract(doc: ImportDocument): RecipeDraft? {
        val recipe = doc.structuredData.asSequence()
            .mapNotNull { runCatching { Json.parseToJsonElement(it) }.getOrNull() }
            .mapNotNull { findRecipe(it) }
            .firstOrNull() ?: return null

        val ingredients = (recipe["recipeIngredient"] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.contentOrNull() }
            .map { IngredientLineParser.parse(stripHtml(it)) }
        val imageUrl = firstImageUrl(recipe["image"])

        return RecipeDraft(
            title = recipe["name"].text()?.let(::stripHtml) ?: doc.title.orEmpty(),
            yield = yieldText(recipe["recipeYield"]),
            totalTime = recipe["totalTime"].text(),
            description = recipe["description"].text()?.let(::stripHtml),
            ingredientGroups = if (ingredients.isEmpty()) emptyList() else listOf(IngredientGroup(null, ingredients)),
            steps = steps(recipe["recipeInstructions"]),
            notes = emptyList(),
            sourceUrl = doc.sourceUrl,
            heroImage = imageUrl?.let { ImageRef("hero", "image/*", null, it) },
            provenance = Provenance.STRUCTURED_DATA,
        )
    }

    private fun findRecipe(el: JsonElement): JsonObject? = when (el) {
        is JsonArray -> el.firstNotNullOfOrNull { findRecipe(it) }
        is JsonObject -> if (isRecipe(el)) el else (el["@graph"] as? JsonArray)?.firstNotNullOfOrNull { findRecipe(it) }
        else -> null
    }

    private fun isRecipe(o: JsonObject): Boolean = when (val t = o["@type"]) {
        is JsonPrimitive -> t.contentOrNull() == "Recipe"
        is JsonArray -> t.any { (it as? JsonPrimitive)?.contentOrNull() == "Recipe" }
        else -> false
    }

    private fun steps(el: JsonElement?): List<String> = when (el) {
        null -> emptyList()
        is JsonPrimitive -> el.contentOrNull().orEmpty().lines().map(::stripHtml).filter { it.isNotEmpty() }
        is JsonArray -> el.flatMap { steps(it) }
        is JsonObject -> when {
            el["itemListElement"] != null -> steps(el["itemListElement"])
            else -> steps(el["text"] ?: el["name"])
        }
    }

    private fun firstImageUrl(el: JsonElement?): String? = when (el) {
        is JsonPrimitive -> el.contentOrNull()?.takeIf { it.isNotBlank() }
        is JsonObject -> firstImageUrl(el["url"])
        is JsonArray -> el.firstNotNullOfOrNull { firstImageUrl(it) }
        null -> null
    }

    private fun yieldText(el: JsonElement?): String? = when (el) {
        is JsonPrimitive -> el.contentOrNull()
        is JsonArray -> el.firstNotNullOfOrNull { yieldText(it) }
        else -> null
    }

    private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.contentOrNull()

    private fun JsonPrimitive.contentOrNull(): String? = if (isString || content != "null") content else null

    private fun stripHtml(s: String): String =
        s.replace(Regex("(?i)<\\s*br\\s*/?>|</?(p|div|li|ul|ol|h[1-6])\\b[^>]*>"), " ")
            .replace(Regex("<[^>]*>"), "")
            .replace(Regex("&#x([0-9a-fA-F]+);")) { codePoint(it.groupValues[1].toIntOrNull(16), it.value) }
            .replace(Regex("&#([0-9]+);")) { codePoint(it.groupValues[1].toIntOrNull(), it.value) }
            .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")
            .replace(Regex("[ \\t]{2,}"), " ")
            .trim()

    private fun codePoint(cp: Int?, fallback: String): String =
        if (cp != null && cp in 0..0xFFFF && cp !in 0xD800..0xDFFF) cp.toChar().toString() else fallback
}
