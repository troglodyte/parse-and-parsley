package com.recipeapp.core.shopping

/**
 * One stored line of the shopping list: a copy of an ingredient line, so the recipe can change or go without
 * touching the list. [additionId] groups the lines of one "add recipe"; it is null for a line added by hand.
 */
data class ShoppingLine(
    val id: String,
    val additionId: String?,
    val recipeId: String?,
    val recipeTitle: String?,
    val raw: String,
    val checked: Boolean,
)
