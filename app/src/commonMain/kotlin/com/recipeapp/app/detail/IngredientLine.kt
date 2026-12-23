package com.recipeapp.app.detail

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import com.recipeapp.core.model.Ingredient

/** Anything longer is more likely a sentence than an amount. */
private const val LONGEST_AMOUNT = 30

/**
 * How many leading characters of [Ingredient.raw] are the amount, or 0 when that isn't known: the line has to
 * start with a number, and the amount ends where the ingredient's name first appears.
 */
internal fun amountLength(ingredient: Ingredient): Int {
    val name = ingredient.name?.takeIf { it.isNotBlank() } ?: return 0
    if (ingredient.quantityMin == null) return 0
    val first = ingredient.raw.firstOrNull() ?: return 0
    // OTHER_NUMBER is the category of ½ and its kind.
    if (!first.isDigit() && first.category != CharCategory.OTHER_NUMBER) return 0
    val nameAt = ingredient.raw.indexOf(name, ignoreCase = true)
    if (nameAt < 0) return 0
    val length = ingredient.raw.substring(0, nameAt).trimEnd().length
    return if (length <= LONGEST_AMOUNT) length else 0
}

/** The original line, whole and unchanged, with the amount in bold. */
internal fun ingredientText(ingredient: Ingredient): AnnotatedString = buildAnnotatedString {
    append(ingredient.raw)
    val amount = amountLength(ingredient)
    if (amount > 0) addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), 0, amount)
}
