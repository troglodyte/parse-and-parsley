package com.recipeapp.core.data

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import com.recipeapp.core.db.RecipeDatabase
import com.recipeapp.core.model.Recipe
import com.recipeapp.core.shopping.ShoppingLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** A shopping line with everything stored about it, for backup and restore. */
internal data class StoredShoppingLine(val line: ShoppingLine, val sortKey: Long, val updatedAt: Long)

internal data class CategoryCorrection(val ingredientKey: String, val category: String, val updatedAt: Long)

/** Stores the one running shopping list and the user's category corrections. */
class ShoppingRepository(
    private val db: RecipeDatabase,
    private val clock: Clock = SystemClock,
    private val ids: IdGenerator = UuidGenerator,
) {
    private val shopping = db.shoppingQueries

    /** Every line, ticked or not, in the order added. */
    fun observeLines(): Flow<List<ShoppingLine>> =
        shopping.items { id, additionId, recipeId, recipeTitle, raw, checked, _, _ ->
            ShoppingLine(id, additionId, recipeId, recipeTitle, raw, checked != 0L)
        }.asFlow().mapToList(Dispatchers.Default)

    /** Corrected category name by ingredient key. */
    fun observeCategories(): Flow<Map<String, String>> =
        shopping.overrides().asFlow().mapToList(Dispatchers.Default)
            .map { rows -> rows.associate { it.ingredientKey to it.category } }

    /** Copies the recipe's ingredient lines onto the list and returns how many were added. Blank lines are skipped. */
    fun addRecipe(recipe: Recipe): Int {
        val lines = recipe.ingredientGroups.flatMap { it.ingredients }.map { it.raw }.filter { it.isNotBlank() }
        append(lines, ids.newId(), recipe.id, recipe.title)
        return lines.size
    }

    /** Whether any line of the recipe is on the list, ticked ones included. */
    fun isOnList(recipeId: String): Boolean = shopping.countForRecipe(recipeId).executeAsOne() > 0

    /** Adds a typed line; false when it is blank. */
    fun addManual(text: String): Boolean {
        val line = text.trim()
        if (line.isEmpty()) return false
        append(listOf(line), additionId = null, recipeId = null, recipeTitle = null)
        return true
    }

    fun setChecked(ids: Collection<String>, checked: Boolean) {
        val now = clock.nowMillis()
        db.transaction { ids.forEach { shopping.setChecked(if (checked) 1L else 0L, now, it) } }
    }

    fun delete(ids: Collection<String>) {
        db.transaction { ids.forEach { shopping.deleteItem(it) } }
    }

    fun removeAddition(additionId: String) {
        shopping.deleteAddition(additionId)
    }

    fun clearDone() {
        shopping.deleteChecked()
    }

    /** Empties the list; category corrections stay. */
    fun clearAll() {
        shopping.deleteAllItems()
    }

    fun setCategory(ingredientKey: String, category: String) {
        val now = clock.nowMillis()
        // Not an upsert: Android 8's SQLite doesn't have it.
        db.transaction {
            val existing = shopping.overrideFor(ingredientKey).executeAsOneOrNull()
            if (existing == null) {
                shopping.insertOverride(ids.newId(), ingredientKey, category, now)
            } else {
                shopping.updateOverride(category, now, existing)
            }
        }
    }

    // ---- backup and restore ----

    internal fun storedLines(): List<StoredShoppingLine> =
        shopping.items { id, additionId, recipeId, recipeTitle, raw, checked, sortKey, updatedAt ->
            StoredShoppingLine(
                ShoppingLine(id, additionId, recipeId, recipeTitle, raw, checked != 0L), sortKey, updatedAt,
            )
        }.executeAsList()

    internal fun corrections(): List<CategoryCorrection> =
        shopping.overrides().executeAsList().map { CategoryCorrection(it.ingredientKey, it.category, it.updatedAt) }

    internal fun restoreLine(stored: StoredShoppingLine) = with(stored.line) {
        shopping.insertStoredItem(
            id, additionId, recipeId, recipeTitle, raw, if (checked) 1L else 0L, stored.sortKey, stored.updatedAt,
        )
    }

    /**
     * Keeps whichever of this and the stored correction for the ingredient is newer; a tie keeps the stored one.
     * True when it was written.
     */
    internal fun restoreCorrection(correction: CategoryCorrection): Boolean =
        db.transactionWithResult {
            val existing = shopping.overrideByKey(correction.ingredientKey).executeAsOneOrNull()
            if (existing == null) {
                shopping.insertOverride(ids.newId(), correction.ingredientKey, correction.category, correction.updatedAt)
                true
            } else if (correction.updatedAt > existing.updatedAt) {
                shopping.updateOverride(correction.category, correction.updatedAt, existing.id)
                true
            } else {
                false
            }
        }

    private fun append(lines: List<String>, additionId: String?, recipeId: String?, recipeTitle: String?) {
        val now = clock.nowMillis()
        db.transaction {
            var sortKey = shopping.lastSortKey().executeAsOne()
            lines.forEach {
                shopping.insertItem(ids.newId(), additionId, recipeId, recipeTitle, it, ++sortKey, now)
            }
        }
    }
}
