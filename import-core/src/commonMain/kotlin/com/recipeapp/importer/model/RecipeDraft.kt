package com.recipeapp.importer.model

import kotlinx.serialization.Serializable

@Serializable
data class RecipeDraft(
    val title: String,
    val yield: String?,
    val totalTime: String?,
    val description: String?,
    val ingredientGroups: List<IngredientGroup>,
    val steps: List<String>,
    val notes: List<String>,
    val sourceUrl: String?,
    val heroImage: ImageRef?,
    val provenance: Provenance,
)

@Serializable
data class IngredientGroup(
    val name: String?,
    val items: List<Ingredient>,
)

/** [raw] is always the original source text; the parsed fields are optional additions. */
@Serializable
data class Ingredient(
    val raw: String,
    val quantity: Quantity?,
    val unit: String?,
    val name: String?,
    val preparation: String?,
)

/** [max] is non-null only for ranges (e.g. "3 to 4"). */
@Serializable
data class Quantity(
    val min: Double,
    val max: Double?,
)

@Serializable
enum class Provenance { STRUCTURED_DATA, LAYOUT_RULES, TEXT_RULES, ON_DEVICE_AI, CLOUD_AI, MARKDOWN }
